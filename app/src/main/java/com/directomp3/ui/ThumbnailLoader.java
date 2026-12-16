package com.directomp3.ui;

import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.util.Size;
import android.widget.ImageView;
import android.app.ActivityManager;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.directomp3.R;
import com.directomp3.online.NewPipeInit;

import java.io.InputStream;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Cargador ligero de miniaturas y carátulas con caché LRU acotada para TVs de 2 GB RAM.
 */
public final class ThumbnailLoader {

    private static final int TARGET_SIZE_PX = 160;

    private static volatile ThumbnailLoader instance;

    private final LruCache<String, Bitmap> cache;
    private final Set<String> failedKeys = Collections.newSetFromMap(new ConcurrentHashMap<>());
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ConcurrentHashMap<String, InFlight> inFlight = new ConcurrentHashMap<>();
    private final Object inFlightLock = new Object();
    private final ThreadPoolExecutor executor;
    private volatile int configuredWorkers;
    private final AtomicLong taskSequence = new AtomicLong();
    private final AtomicLong generation = new AtomicLong();
    private static final int PRIORITY_CURRENT = 10;
    private static final int PRIORITY_NEARBY = 20;
    private static final int PRIORITY_NORMAL = 30;
    private volatile String currentSource;
    private static final int MAX_PENDING_TASKS = 64;
    private static final Object DISK_CACHE_LOCK = new Object();

    private ThumbnailLoader() {
        int maxMemBytes = (int) Math.min(8L * 1024L * 1024L, Runtime.getRuntime().maxMemory() / 16L);
        int cacheSize = Math.max(2 * 1024 * 1024, maxMemBytes);
        this.cache = new LruCache<String, Bitmap>(cacheSize) {
            @Override
            protected int sizeOf(String key, Bitmap value) {
                return value.getByteCount();
            }
        };
        configuredWorkers = 1;
        executor = new ThreadPoolExecutor(
                configuredWorkers, configuredWorkers, 30L, TimeUnit.SECONDS,
                new BoundedPriorityQueue(MAX_PENDING_TASKS),
                r -> {
                    Thread t = new Thread(r, "directo-mp3-thumbs");
                    t.setDaemon(true);
                    return t;
                },
                (r, e) -> {
                    if (r instanceof ThumbnailTask) ((ThumbnailTask) r).complete(null);
                });
        executor.allowCoreThreadTimeOut(true);
    }

    @NonNull
    public static ThumbnailLoader getInstance() {
        if (instance == null) {
            synchronized (ThumbnailLoader.class) {
                if (instance == null) {
                    instance = new ThumbnailLoader();
                }
            }
        }
        return instance;
    }

    public void load(@NonNull Context context,
                     @NonNull ImageView target,
                     @Nullable String urlOrUri,
                     @DrawableRes int placeholderRes) {
        load(context, target, urlOrUri, placeholderRes, TARGET_SIZE_PX);
    }

    /** Igual que {@link #load}, pero decodificando al tamaño indicado (carátula grande del reproductor). */
    public void load(@NonNull Context context,
                     @NonNull ImageView target,
                     @Nullable String urlOrUri,
                     @DrawableRes int placeholderRes,
                     int sizePx) {
        load(context, target, urlOrUri, placeholderRes, sizePx, null, null);
    }

    /**
     * Carga con distinto {@link ImageView.ScaleType} para el marcador y para la imagen cargada
     * (p. ej. icono de carpeta centrado y carátula recortada al llenarse).
     */
    public void load(@NonNull Context context,
                     @NonNull ImageView target,
                     @Nullable String urlOrUri,
                     @DrawableRes int placeholderRes,
                     @Nullable ImageView.ScaleType placeholderScale,
                     @Nullable ImageView.ScaleType loadedScale) {
        load(context, target, urlOrUri, placeholderRes, TARGET_SIZE_PX, placeholderScale, loadedScale);
    }

    private void load(@NonNull Context context,
                      @NonNull ImageView target,
                      @Nullable String urlOrUri,
                      @DrawableRes int placeholderRes,
                      int sizePx,
                      @Nullable ImageView.ScaleType placeholderScale,
                      @Nullable ImageView.ScaleType loadedScale) {
        configureWorkers(context);
        String tag = urlOrUri == null ? null : urlOrUri.trim() + "@" + sizePx;
        target.setTag(R.id.tag_thumb_url, tag);

        if (!isEnabled(context)) {
            if (placeholderScale != null) target.setScaleType(placeholderScale);
            target.setImageResource(placeholderRes);
            return;
        }

        if (urlOrUri == null || urlOrUri.trim().isEmpty()) {
            if (placeholderScale != null) target.setScaleType(placeholderScale);
            target.setImageResource(placeholderRes);
            return;
        }

        String source = urlOrUri.trim();
        String key = tag;
        Bitmap cached = cache.get(key);
        if (cached != null && !cached.isRecycled()) {
            if (loadedScale != null) target.setScaleType(loadedScale);
            target.setImageBitmap(cached);
            return;
        }

        if (placeholderScale != null) target.setScaleType(placeholderScale);
        target.setImageResource(placeholderRes);
        if (failedKeys.contains(key)) {
            return;
        }

        Context appContext = context.getApplicationContext();
        long requestGeneration = generation.get();
        submit(appContext, key, source, sizePx,
                PRIORITY_NORMAL, requestGeneration, true, bitmap -> {
            if (requestGeneration != generation.get()) return;
            if (bitmap == null) return;
            mainHandler.post(() -> {
                Object currentTag = target.getTag(R.id.tag_thumb_url);
                if (requestGeneration == generation.get()
                        && key.equals(currentTag) && isEnabled(appContext)) {
                    if (loadedScale != null) target.setScaleType(loadedScale);
                    target.setImageBitmap(bitmap);
                }
            });
        });
    }

    /**
     * Descarga/decodifica una imagen y la entrega por callback en el hilo principal (null si
     * falla). Usa las cachés de memoria y disco. Para la portada dinámica (fundidos propios).
     */
    public void fetch(@NonNull Context context, @NonNull String url, int sizePx,
                      @NonNull java.util.function.Consumer<Bitmap> cb) {
        configureWorkers(context);
        String key = url.trim() + "@" + sizePx;
        if (!isEnabled(context)) {
            mainHandler.post(() -> cb.accept(null));
            return;
        }
        long requestGeneration = generation.get();
        Bitmap cached = cache.get(key);
        if (cached != null && !cached.isRecycled()) {
            mainHandler.post(() -> cb.accept(requestGeneration == generation.get()
                    && isEnabled(context) ? cached : null));
            return;
        }
        Context appContext = context.getApplicationContext();
        submit(appContext, key, url.trim(), sizePx,
                PRIORITY_NORMAL, requestGeneration, false, b -> {
            cb.accept(requestGeneration == generation.get() && isEnabled(appContext) ? b : null);
        });
    }

    /**
     * Fondo del reproductor: la misma imagen muy reducida y ampliada con filtrado
     * (desenfoque barato, sin RenderScript), como el relleno de YouTube en videos 4:3.
     */
    public void loadBlurred(@NonNull Context context, @NonNull ImageView target, @Nullable String urlOrUri) {
        configureWorkers(context);
        String tag = urlOrUri == null ? null : urlOrUri.trim() + "@blur";
        target.setTag(R.id.tag_thumb_url, tag);
        if (!isEnabled(context)) {
            target.setImageDrawable(null);
            return;
        }
        if (tag == null || urlOrUri.trim().isEmpty()) {
            target.setImageDrawable(null);
            return;
        }
        Bitmap cached = cache.get(tag);
        if (cached != null && !cached.isRecycled()) {
            target.setImageBitmap(cached);
            return;
        }
        target.setImageDrawable(null);
        Context appContext = context.getApplicationContext();
        String source = urlOrUri.trim();
        long requestGeneration = generation.get();
        submit(appContext, tag, source, BLUR_SOURCE_PX,
                PRIORITY_NORMAL, requestGeneration, false, src -> {
            if (requestGeneration != generation.get() || !isEnabled(appContext) || src == null) return;
            Bitmap blurred = blur(src);
            synchronized (inFlightLock) {
                if (requestGeneration != generation.get() || !isEnabled(appContext)) return;
                cache.put(tag, blurred);
            }
            mainHandler.post(() -> {
                if (requestGeneration == generation.get()
                        && tag.equals(target.getTag(R.id.tag_thumb_url)) && isEnabled(appContext)) {
                    target.setImageBitmap(blurred);
                }
            });
        });
    }

    /** Lado de la copia que se desenfoca para el fondo (luego se amplía con filtrado). */
    private static final int BLUR_SOURCE_PX = 256;

    /**
     * Fondo desenfocado de la misma imagen: desenfoque gaussiano aproximado con tres pasadas de
     * caja (horizontal y vertical) sobre una copia de 256 px. Antes se reducía a 12 px y se
     * volvía a ampliar, y a pantalla completa se notaban bloques.
     */
    @NonNull
    private static Bitmap blur(@NonNull Bitmap src) {
        int w = Math.max(1, src.getWidth()), h = Math.max(1, src.getHeight());
        float scale = Math.min(1f, BLUR_SOURCE_PX / (float) Math.max(w, h));
        int tw = Math.max(1, Math.round(w * scale)), th = Math.max(1, Math.round(h * scale));
        Bitmap small = Bitmap.createScaledBitmap(src, tw, th, true);
        int[] px = new int[tw * th];
        small.getPixels(px, 0, tw, 0, 0, tw, th);
        if (small != src) small.recycle();
        int[] tmp = new int[px.length];
        int radius = Math.max(2, Math.round(Math.max(tw, th) / 24f));
        for (int pass = 0; pass < 3; pass++) {
            boxBlur(px, tmp, tw, th, radius, true);
            boxBlur(tmp, px, tw, th, radius, false);
        }
        return Bitmap.createBitmap(px, tw, th, Bitmap.Config.ARGB_8888);
    }

    /** Media móvil de {@code 2r+1} píxeles en una dirección (bordes repetidos). */
    private static void boxBlur(@NonNull int[] in, @NonNull int[] out, int w, int h, int r, boolean horizontal) {
        int lines = horizontal ? h : w, len = horizontal ? w : h;
        int step = horizontal ? 1 : w;
        int div = 2 * r + 1;
        for (int line = 0; line < lines; line++) {
            int base = horizontal ? line * w : line;
            int sr = 0, sg = 0, sb = 0;
            for (int i = -r; i <= r; i++) {
                int c = in[base + Math.min(len - 1, Math.max(0, i)) * step];
                sr += (c >> 16) & 0xFF; sg += (c >> 8) & 0xFF; sb += c & 0xFF;
            }
            for (int i = 0; i < len; i++) {
                out[base + i * step] = 0xFF000000 | ((sr / div) << 16) | ((sg / div) << 8) | (sb / div);
                int add = in[base + Math.min(len - 1, i + r + 1) * step];
                int rem = in[base + Math.max(0, i - r) * step];
                sr += ((add >> 16) & 0xFF) - ((rem >> 16) & 0xFF);
                sg += ((add >> 8) & 0xFF) - ((rem >> 8) & 0xFF);
                sb += (add & 0xFF) - (rem & 0xFF);
            }
        }
    }

    public void clear() {
        java.util.List<InFlight> cancelled;
        synchronized (inFlightLock) {
            generation.incrementAndGet();
            cache.evictAll();
            failedKeys.clear();
            cancelled = new java.util.ArrayList<>(inFlight.values());
            inFlight.clear();
            executor.getQueue().clear();
        }
        for (InFlight flight : cancelled) flight.complete(null);
    }

    public void setEnabled(@NonNull Context context, boolean enabled) {
        if (!enabled) {
            clear();
            clearDiskCache(context);
        }
    }

    public void clearArtworkStorage(@NonNull Context context) {
        clear();
        clearDiskCache(context);
        java.io.File covers = com.directomp3.data.DownloadHelper.getCoverDir(context);
        if (covers != null) deleteTree(covers);
        com.directomp3.online.ArtistImages.clearSaved(context);
    }

    private static void deleteTree(@Nullable java.io.File f) {
        if (f == null || !f.exists()) return;
        java.io.File[] kids = f.listFiles();
        if (kids != null) for (java.io.File kid : kids) deleteTree(kid);
        f.delete();
    }

    public int getConfiguredWorkers() {
        return configuredWorkers;
    }

    public int getActiveWorkers() {
        return executor.getActiveCount();
    }

    public int getPendingTasks() {
        return executor.getQueue().size();
    }

    /** Prioriza la carátula activa y degrada el resto de solicitudes pendientes. */
    public void prioritize(@Nullable String source) {
        setCurrentSource(null, source);
    }

    public void setCurrentSource(@Nullable Context context, @Nullable String source) {
        String normalized = source == null || source.trim().isEmpty() ? null : source.trim();
        currentSource = normalized;
        synchronized (inFlightLock) {
            for (InFlight flight : inFlight.values()) {
                ThumbnailTask task = flight.task;
                if (task == null) continue;
                task.priority = task.source.equals(normalized)
                        ? PRIORITY_CURRENT : task.basePriority;
                if (executor.getQueue().remove(task)) executor.getQueue().offer(task);
            }
        }
    }

    /** Precarga acotada de las canciones próximas, según la dirección de la cola. */
    public void preloadSources(@NonNull Context context, @NonNull java.util.List<String> sources) {
        if (!isEnabled(context) || sources.isEmpty()) return;
        configureWorkers(context);
        long requestGeneration = generation.get();
        java.util.LinkedHashSet<String> unique = new java.util.LinkedHashSet<>();
        for (String source : sources) {
            if (source == null || source.trim().isEmpty()) continue;
            unique.add(source.trim());
        }
        int index = 0;
        for (String source : unique) {
            if (index >= 6) break;
            String key = source + "@" + TARGET_SIZE_PX;
            if (cache.get(key) == null) {
                submit(context.getApplicationContext(), key, source, TARGET_SIZE_PX,
                        index < 4 ? PRIORITY_NEARBY : PRIORITY_NORMAL, requestGeneration, false, null);
            }
            index++;
        }
    }

    private boolean isEnabled(@NonNull Context context) {
        return new com.directomp3.settings.AppSettings(context).isArtworkEnabled();
    }

    private void configureWorkers(@NonNull Context context) {
        ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo memoryInfo = new ActivityManager.MemoryInfo();
        if (am != null) am.getMemoryInfo(memoryInfo);
        long deviceRamMb = memoryInfo.totalMem > 0 ? memoryInfo.totalMem / (1024L * 1024L) : 1024L;
        int cpu = Runtime.getRuntime().availableProcessors();
        int workers;
        if (deviceRamMb >= 6144 && cpu >= 8) workers = 4;
        else if (deviceRamMb >= 4096 && cpu >= 4) workers = 3;
        else if (deviceRamMb >= 2048 && cpu >= 2) workers = 2;
        else workers = 1;
        if (workers != configuredWorkers) {
            synchronized (executor) {
                if (workers > configuredWorkers) {
                    executor.setMaximumPoolSize(workers);
                    executor.setCorePoolSize(workers);
                } else {
                    executor.setCorePoolSize(workers);
                    executor.setMaximumPoolSize(workers);
                }
                configuredWorkers = workers;
            }
        }
    }

    private interface CompleteCallback {
        void complete(@Nullable Bitmap bitmap);
    }

    private final class InFlight {
        private final java.util.List<CompleteCallback> callbacks = new java.util.ArrayList<>();
        private boolean completed;
        ThumbnailTask task;

        synchronized boolean addCallback(@Nullable CompleteCallback callback) {
            if (completed) return false;
            if (callback != null) callbacks.add(callback);
            return true;
        }

        void complete(@Nullable Bitmap bitmap) {
            java.util.List<CompleteCallback> snapshot;
            synchronized (this) {
                if (completed) return;
                completed = true;
                snapshot = new java.util.ArrayList<>(callbacks);
                callbacks.clear();
            }
            for (CompleteCallback cb : snapshot) {
                mainHandler.post(() -> cb.complete(bitmap));
            }
        }
    }

    private final class BoundedPriorityQueue extends PriorityBlockingQueue<Runnable> {
        private final int capacity;

        BoundedPriorityQueue(int capacity) {
            super(11, (a, b) -> ((ThumbnailTask) a).compareTo((ThumbnailTask) b));
            this.capacity = capacity;
        }

        @Override
        public synchronized boolean offer(Runnable task) {
            return size() < capacity && super.offer(task);
        }

        @Override
        public Runnable take() throws InterruptedException {
            Runnable task = super.take();
            synchronized (this) {
                notifyAll();
            }
            return task;
        }

        @Override
        public Runnable poll(long timeout, TimeUnit unit) throws InterruptedException {
            Runnable task = super.poll(timeout, unit);
            if (task != null) {
                synchronized (this) {
                    notifyAll();
                }
            }
            return task;
        }

        @Override
        public synchronized Runnable poll() {
            Runnable task = super.poll();
            if (task != null) notifyAll();
            return task;
        }

        @Override
        public synchronized boolean remove(Object task) {
            boolean removed = super.remove(task);
            if (removed) notifyAll();
            return removed;
        }

        @Override
        public synchronized void clear() {
            super.clear();
            notifyAll();
        }
    }

    private final class ThumbnailTask implements Runnable, Comparable<ThumbnailTask> {
        final Context context;
        final String key;
        final String source;
        final int size;
        volatile int priority;
        final int basePriority;
        final long sequence;
        final InFlight flight;
        final long taskGeneration;
        volatile boolean rememberFailure;

        ThumbnailTask(Context context, String key, String source, int size, int priority,
                      boolean rememberFailure,
                      InFlight flight) {
            this.context = context;
            this.key = key;
            this.source = source;
            this.size = size;
            this.priority = source.equals(currentSource) ? PRIORITY_CURRENT : priority;
            this.basePriority = priority;
            this.sequence = taskSequence.incrementAndGet();
            this.flight = flight;
            this.rememberFailure = rememberFailure;
            this.taskGeneration = generation.get();
            flight.task = this;
        }

        @Override
        public void run() {
            if (!isEnabled(context) || taskGeneration != generation.get()) {
                complete(null);
                return;
            }
            Bitmap bitmap = null;
            try {
                bitmap = decodeBitmap(ThumbnailLoader.this, context, source, size, taskGeneration);
                synchronized (inFlightLock) {
                    if (!isEnabled(context) || taskGeneration != generation.get()) {
                        if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
                        bitmap = null;
                        return;
                    }
                    if (bitmap != null) cache.put(key, bitmap);
                    else if (rememberFailure) failedKeys.add(key);
                }
            } finally {
                complete(bitmap);
            }
        }

        void complete(@Nullable Bitmap bitmap) {
            boolean ownsFlight;
            synchronized (inFlightLock) {
                ownsFlight = inFlight.remove(key, flight);
            }
            if (ownsFlight) flight.complete(bitmap);
        }

        @Override
        public int compareTo(@NonNull ThumbnailTask other) {
            int c = Integer.compare(priority, other.priority);
            return c != 0 ? c : Long.compare(sequence, other.sequence);
        }
    }

    private void submit(@NonNull Context context, @NonNull String key, @NonNull String source,
                        int size, int priority, long requestGeneration,
                        boolean rememberFailure,
                        @Nullable CompleteCallback callback) {
        if (!isEnabled(context)) {
            if (callback != null) mainHandler.post(() -> callback.complete(null));
            return;
        }
        synchronized (inFlightLock) {
            if (requestGeneration != generation.get() || !isEnabled(context)) {
                if (callback != null) mainHandler.post(() -> callback.complete(null));
                return;
            }
            InFlight existing = inFlight.get(key);
            if (existing != null) {
                if (rememberFailure && existing.task != null) existing.task.rememberFailure = true;
                if (!existing.addCallback(callback) && callback != null) {
                    mainHandler.post(() -> callback.complete(null));
                }
                return;
            }
            InFlight created = new InFlight();
            created.addCallback(callback);
            ThumbnailTask task = new ThumbnailTask(context, key, source, size, priority,
                    rememberFailure, created);
            ThumbnailTask evicted = makeRoom(task);
            if (evicted == task) {
                created.complete(null);
                return;
            }
            if (evicted != null) evicted.complete(null);
            inFlight.put(key, created);
            executor.execute(task);
        }
    }

    /**
     * Frees one queue slot only when the new request outranks the least important pending work.
     * Returns the evicted task, the new task when admission was denied, or null when no eviction
     * was needed.
     */
    @Nullable
    private ThumbnailTask makeRoom(@NonNull ThumbnailTask incoming) {
        BoundedPriorityQueue queue = (BoundedPriorityQueue) executor.getQueue();
        synchronized (queue) {
            if (queue.size() < MAX_PENDING_TASKS) return null;
            ThumbnailTask worst = null;
            for (Runnable runnable : queue) {
                if (runnable instanceof ThumbnailTask) {
                    ThumbnailTask candidate = (ThumbnailTask) runnable;
                    if (worst == null || candidate.compareTo(worst) > 0) worst = candidate;
                }
            }
            if (worst == null || incoming.compareTo(worst) >= 0 || !queue.remove(worst)) return incoming;
            return worst;
        }
    }

    @Nullable
    private static Bitmap decodeBitmap(@NonNull ThumbnailLoader loader, @NonNull Context context,
                                       @NonNull String source, int size, long taskGeneration) {
        if (taskGeneration != loader.generation.get() || !loader.isEnabled(context)) return null;
        if (source.startsWith("http://") || source.startsWith("https://")) {
            return decodeFromHttp(loader, context, source, size, taskGeneration);
        }
        if (source.startsWith("content://") || source.startsWith("file://")) {
            return decodeFromContentUri(context, Uri.parse(source), size);
        }
        return null;
    }

    @Nullable
    private static Bitmap decodeFromContentUri(@NonNull Context context, @NonNull Uri uri, int size) {
        ContentResolver resolver = context.getContentResolver();
        // Carátula grande de un audio local: la imagen incrustada a resolución completa
        // (la miniatura de MediaStore es pequeña y se ve pixelada en pantalla grande).
        if ("content".equals(uri.getScheme())
                && uri.toString().startsWith("content://media/external/audio/media/")) {
            Bitmap embedded = decodeEmbedded(context, uri, size);
            if (embedded != null) return embedded;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && "content".equals(uri.getScheme())) {
            try {
                return resolver.loadThumbnail(uri, new Size(size, size), null);
            } catch (Exception ignored) {
                // Fallback a InputStream estándar (por ejemplo para content://media/external/audio/albumart/...).
            }
        }
        try (InputStream boundsStream = resolver.openInputStream(uri)) {
            if (boundsStream == null) return null;
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeStream(boundsStream, null, bounds);
            int sampleSize = calculateInSampleSize(bounds, size, size);

            try (InputStream decodeStream = resolver.openInputStream(uri)) {
                if (decodeStream == null) return null;
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inSampleSize = sampleSize;
                opts.inPreferredConfig = Bitmap.Config.RGB_565;
                return BitmapFactory.decodeStream(decodeStream, null, opts);
            }
        } catch (Exception ignored) {
            return null;
        }
    }

    @Nullable
    private static Bitmap decodeEmbedded(@NonNull Context context, @NonNull Uri uri, int size) {
        android.media.MediaMetadataRetriever r = new android.media.MediaMetadataRetriever();
        try {
            r.setDataSource(context, uri);
            byte[] pic = r.getEmbeddedPicture();
            if (pic == null || pic.length == 0) return null;
            return decodeBytes(pic, size);
        } catch (Exception ignored) {
            return null;
        } finally {
            try { r.release(); } catch (Exception ignored) { }
        }
    }

    // ---- Caché en disco de imágenes descargadas: ahorra datos al volver a verlas ----
    // thumbs/    miniaturas de las listas (40 MB, se conserva).
    // thumbs_hq/ carátulas y fotos grandes del reproductor en alta calidad. Se borra al salir o
    //            se conserva hasta 100/300 MB o sin límite (Configuración › Reproductor).

    private static final long DISK_CACHE_MAX_BYTES = 40L * 1024L * 1024L;
    /** "Sin límite": se liberan las menos usadas si el equipo baja de este espacio libre. */
    private static final long HQ_MIN_FREE_BYTES = 500L * 1024L * 1024L;
    /** Desde este tamaño de decodificación se pide la variante en alta calidad. */
    private static final int HQ_MIN_SIZE = 400;
    /** Tamaño máximo de una imagen descargada: miniaturas 3 MB; alta calidad 6 MB (originales de
     *  Wikimedia de menos de 1920 px de ancho, que se sirven sin escalar). */
    private static final int MAX_IMAGE_BYTES = 3 * 1024 * 1024;
    private static final int HQ_MAX_IMAGE_BYTES = 6 * 1024 * 1024;
    private static int writesSinceTrim = 0;
    private static int hqWritesSinceTrim = 0;
    /** Variantes HQ que no existen (404…): no se reintentan en esta sesión. */
    private static final Set<String> HQ_MISSING = Collections.newSetFromMap(new ConcurrentHashMap<>());

    private static void clearDiskCache(@NonNull Context context) {
        synchronized (DISK_CACHE_LOCK) {
            for (java.io.File dir : new java.io.File[]{diskCacheDir(context), hqCacheDir(context)}) {
                java.io.File[] files = dir.listFiles();
                if (files != null) {
                    for (java.io.File file : files) file.delete();
                }
            }
            writesSinceTrim = 0;
            hqWritesSinceTrim = 0;
        }
    }

    @NonNull
    public static java.io.File diskCacheDir(@NonNull Context context) {
        java.io.File dir = new java.io.File(context.getCacheDir(), "thumbs");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    @NonNull
    private static java.io.File hqCacheDir(@NonNull Context context) {
        java.io.File dir = new java.io.File(context.getCacheDir(), "thumbs_hq");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    /** Tamaño ocupado por la caché de imágenes en disco. */
    public static long diskCacheSize(@NonNull Context context) {
        long total = 0;
        for (java.io.File dir : new java.io.File[]{diskCacheDir(context), hqCacheDir(context)}) {
            java.io.File[] files = dir.listFiles();
            if (files != null) for (java.io.File f : files) total += f.length();
        }
        return total;
    }

    /**
     * Purga la caché de alta calidad según Configuración: en modo "sesión" la borra entera
     * (al abrir la app y al salir: si el sistema mata el proceso, se borra al volver a abrir);
     * en los demás, recorta al tope elegido. Llamar fuera del hilo principal.
     */
    public static void purgeHqCache(@NonNull Context context) {
        Context app = context.getApplicationContext();
        com.directomp3.settings.AppSettings settings = new com.directomp3.settings.AppSettings(app);
        synchronized (DISK_CACHE_LOCK) {
            if (settings.getHqCacheMode(app) == com.directomp3.settings.AppSettings.HQ_CACHE_SESSION) {
                java.io.File[] files = hqCacheDir(app).listFiles();
                if (files != null) for (java.io.File f : files) f.delete();
            } else {
                trimHq(app, settings.hqCacheMaxBytes(app));
            }
            hqWritesSinceTrim = 0;
        }
    }

    /** Borra las menos usadas hasta caber en {@code max} y dejar espacio libre al equipo. */
    private static void trimHq(@NonNull Context context, long max) {
        java.io.File dir = hqCacheDir(context);
        java.io.File[] files = dir.listFiles();
        if (files == null || files.length == 0) return;
        long total = 0;
        for (java.io.File x : files) total += x.length();
        long free = dir.getUsableSpace();
        long target = total <= max ? total : max - max / 4;
        if (free < HQ_MIN_FREE_BYTES) target = Math.min(target, Math.max(0L, total - (HQ_MIN_FREE_BYTES - free)));
        if (total <= target) return;
        java.util.Arrays.sort(files, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
        for (java.io.File x : files) {
            if (total <= target) break;
            total -= x.length();
            x.delete();
        }
    }

    /** {@link #purgeHqCache} en un hilo aparte (no bloquea el arranque ni el cierre). */
    public static void purgeHqCacheAsync(@NonNull Context context) {
        Context app = context.getApplicationContext();
        Thread t = new Thread(() -> purgeHqCache(app), "directo-mp3-hq-purge");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Variante en alta calidad de una URL de carátula conocida, o null si no hay.
     * Comprobadas el 15-12-2026: Apple (mzstatic) 600→1200 px, Cover Art Archive -500→-1200,
     * Deezer 500→1000. YouTube ya se pide a su máximo (hq720 = maxresdefault, 1280×720);
     * SoundCloud no se pudo verificar y no se toca.
     */
    @Nullable
    public static String hiResVariant(@Nullable String url) {
        if (url == null) return null;
        String out = url;
        if (url.contains(".mzstatic.com/")) {
            out = url.replaceFirst("/\\d{2,4}x\\d{2,4}bb\\.(jpg|png|webp)$", "/1200x1200bb.$1");
        } else if (url.contains("coverartarchive.org/")) {
            out = url.replaceFirst("-(250|500)\\.jpg$", "-1200.jpg");
        } else if (url.contains("dzcdn.net/images/")) {
            out = url.replaceFirst("/(\\d{2,3})x(\\d{2,3})-", "/1000x1000-");
        }
        return out.equals(url) ? null : out;
    }

    @NonNull
    private static java.io.File diskFile(@NonNull java.io.File dir, @NonNull String url) {
        return new java.io.File(dir, sha1Hex(url));
    }

    @NonNull
    private static String sha1Hex(@NonNull String url) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-1");
            byte[] h = md.digest(url.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : h) sb.append(String.format(java.util.Locale.ROOT, "%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(url.hashCode());
        }
    }

    @Nullable
    private static byte[] readDisk(@NonNull java.io.File f) {
        if (!f.exists() || f.length() == 0 || f.length() > HQ_MAX_IMAGE_BYTES) return null;
        try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
            byte[] data = new byte[(int) f.length()];
            int off = 0;
            while (off < data.length) {
                int r = in.read(data, off, data.length - off);
                if (r < 0) return null;
                off += r;
            }
            f.setLastModified(System.currentTimeMillis());
            return data;
        } catch (Exception e) {
            return null;
        }
    }

    private static void writeDisk(@NonNull ThumbnailLoader loader, @NonNull Context context,
                                  @NonNull java.io.File f, @NonNull byte[] data, long taskGeneration,
                                  boolean hq) {
        synchronized (DISK_CACHE_LOCK) {
            if (taskGeneration != loader.generation.get() || !loader.isEnabled(context)) return;
            java.io.File parent = f.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            try (java.io.FileOutputStream out = new java.io.FileOutputStream(f)) {
                out.write(data);
            } catch (Exception ignored) {
                f.delete();
                return;
            }
            if (hq) {
                if (++hqWritesSinceTrim < 10) return;
                hqWritesSinceTrim = 0;
                trimHq(context, new com.directomp3.settings.AppSettings(context).hqCacheMaxBytes(context));
                return;
            } else {
                if (++writesSinceTrim < 20) return;
                writesSinceTrim = 0;
            }
            long max = DISK_CACHE_MAX_BYTES;
            java.io.File[] files = parent == null ? null : parent.listFiles();
            if (files == null) return;
            long total = 0;
            for (java.io.File x : files) total += x.length();
            if (total <= max) return;
            java.util.Arrays.sort(files, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
            for (java.io.File x : files) {
                if (total <= max * 3 / 4) break;
                total -= x.length();
                x.delete();
            }
        }
    }

    @Nullable
    private static Bitmap decodeBytes(@NonNull byte[] bytes, int size) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = calculateInSampleSize(bounds, size, size);
        opts.inPreferredConfig = size >= 400 ? Bitmap.Config.ARGB_8888 : Bitmap.Config.RGB_565;
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
    }

    private static boolean alive(@NonNull ThumbnailLoader loader, @NonNull Context context,
                                 long taskGeneration) {
        return taskGeneration == loader.generation.get() && loader.isEnabled(context);
    }

    private static boolean isYouTubeThumb(@NonNull String url) {
        okhttp3.HttpUrl u = okhttp3.HttpUrl.parse(url);
        return u != null && (u.host().endsWith("ytimg.com") || u.host().endsWith("ggpht.com"));
    }

    /** Luz máxima de una fila o columna (muestreada); por debajo de esto es franja negra. */
    private static final int BAR_MAX_LUMA = 28;

    /**
     * Quita las franjas negras que YouTube pone alrededor de las portadas cuadradas en sus
     * miniaturas 16:9. Solo recorta si cada lado es casi negro de punta a punta, y nunca
     * deja menos de la mitad de la imagen (una portada oscura no se toca).
     */
    @NonNull
    static Bitmap trimBars(@NonNull Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        if (w < 32 || h < 32) return b;
        // Caso típico: portada cuadrada centrada en un 16:9. Si las dos franjas laterales que
        // dejaría ese cuadrado son negras, se recorta al cuadrado (sirve con portadas oscuras).
        if (w > h * 1.2f) {
            int side = (w - h) / 2;
            int inset = Math.max(2, side / 20);
            boolean barsLR = true;
            for (int x = 0; x < side - inset && barsLR; x += Math.max(1, side / 12)) {
                barsLR = dark(b, x, false, w, h) && dark(b, w - 1 - x, false, w, h);
            }
            if (barsLR && dark(b, side - inset, false, w, h) && dark(b, w - side + inset - 1, false, w, h)) {
                try {
                    Bitmap out = Bitmap.createBitmap(b, side, 0, h, h);
                    if (out != b && !b.isRecycled()) b.recycle();
                    return out;
                } catch (RuntimeException e) {
                    return b;
                }
            }
        }
        int top = 0, bottom = h - 1, left = 0, right = w - 1;
        while (top < h / 4 && dark(b, top, true, w, h)) top++;
        while (bottom > h - 1 - h / 4 && dark(b, bottom, true, w, h)) bottom--;
        while (left < w / 3 && dark(b, left, false, w, h)) left++;
        while (right > w - 1 - w / 3 && dark(b, right, false, w, h)) right--;
        int cw = right - left + 1, ch = bottom - top + 1;
        // Solo si de verdad hay franjas (≥ 3 % de un lado) y queda una imagen razonable.
        boolean bars = (w - cw) >= w * 0.03f || (h - ch) >= h * 0.03f;
        if (!bars || cw < w / 2 || ch < h / 2) return b;
        // Un par de píxeles más para no dejar un borde gris de compresión.
        int m = Math.max(1, Math.min(cw, ch) / 200);
        left = Math.min(left + (left > 0 ? m : 0), w - 1);
        top = Math.min(top + (top > 0 ? m : 0), h - 1);
        right = Math.max(right - (right < w - 1 ? m : 0), left);
        bottom = Math.max(bottom - (bottom < h - 1 ? m : 0), top);
        try {
            Bitmap out = Bitmap.createBitmap(b, left, top, right - left + 1, bottom - top + 1);
            if (out != b && !b.isRecycled()) b.recycle();
            return out;
        } catch (RuntimeException e) {
            return b;
        }
    }

    private static boolean dark(@NonNull Bitmap b, int at, boolean row, int w, int h) {
        int len = row ? w : h;
        int step = Math.max(1, len / 48);
        for (int i = 0; i < len; i += step) {
            int c = row ? b.getPixel(i, at) : b.getPixel(at, i);
            int luma = (((c >> 16) & 0xFF) * 3 + ((c >> 8) & 0xFF) * 6 + (c & 0xFF)) / 10;
            if (luma > BAR_MAX_LUMA) return false;
        }
        return true;
    }

    @Nullable
    private static Bitmap decodeFromHttp(@NonNull ThumbnailLoader loader, @NonNull Context context,
                                         @NonNull String url, int size, long taskGeneration) {
        boolean large = size >= HQ_MIN_SIZE;
        // Fotos del artista guardadas para verlas sin conexión (opción de Configuración).
        java.io.File saved = com.directomp3.online.ArtistImages.savedImageFile(context, url);
        // Guardadas en calidad alta: valen igual que las de la red. En calidad baja/media solo
        // se usan sin conexión, para que online la pantalla grande se vea en alta calidad.
        boolean savedIsBest = saved != null && (!large
                || new com.directomp3.settings.AppSettings(context).getSavedImageQuality()
                == com.directomp3.settings.AppSettings.SAVED_QUALITY_HIGH);
        if (savedIsBest) {
            Bitmap b = decodeFile(loader, context, saved, size, taskGeneration);
            if (b != null) return b;
        }
        byte[][] got = new byte[1][];
        Bitmap b = null;
        if (large) {
            String hq = hiResVariant(url);
            if (hq != null && !HQ_MISSING.contains(hq)) {
                b = fetchCached(loader, context, hq, size, taskGeneration, true, got);
            }
        }
        if (b == null && alive(loader, context, taskGeneration)) {
            b = fetchCached(loader, context, url, size, taskGeneration, large, got);
        }
        if (b != null) {
            if (saved != null && !saved.exists() && got[0] != null) {
                com.directomp3.online.ArtistImages.saveImage(context, saved, got[0]);
            }
            return isYouTubeThumb(url) ? trimBars(b) : b;
        }
        // Sin red: la guardada (aunque sea de menor calidad).
        if (saved != null && !savedIsBest) return decodeFile(loader, context, saved, size, taskGeneration);
        return null;
    }

    @Nullable
    private static Bitmap decodeFile(@NonNull ThumbnailLoader loader, @NonNull Context context,
                                     @NonNull java.io.File f, int size, long taskGeneration) {
        byte[] data = readDisk(f);
        if (data == null || !alive(loader, context, taskGeneration)) return null;
        Bitmap b = decodeBytes(data, size);
        if (b == null) f.delete();
        return b;
    }

    /**
     * Desde la caché en disco (alta calidad o miniaturas) o la red. Deja en {@code got[0]} los
     * bytes de la imagen si se decodificó.
     */
    @Nullable
    private static Bitmap fetchCached(@NonNull ThumbnailLoader loader, @NonNull Context context,
                                      @NonNull String url, int size, long taskGeneration,
                                      boolean hq, @NonNull byte[][] got) {
        got[0] = null;
        java.io.File own = diskFile(hq ? hqCacheDir(context) : diskCacheDir(context), url);
        java.io.File other = diskFile(hq ? diskCacheDir(context) : hqCacheDir(context), url);
        for (java.io.File cached : new java.io.File[]{own, other}) {
            byte[] fromDisk = readDisk(cached);
            if (fromDisk == null) continue;
            if (!alive(loader, context, taskGeneration)) return null;
            Bitmap b = decodeBytes(fromDisk, size);
            if (b != null && alive(loader, context, taskGeneration)) {
                got[0] = fromDisk;
                return b;
            }
            if (b != null && !b.isRecycled()) b.recycle();
            if (alive(loader, context, taskGeneration)) {
                synchronized (DISK_CACHE_LOCK) {
                    if (taskGeneration == loader.generation.get()) cached.delete();
                }
            }
        }
        if (!alive(loader, context, taskGeneration)) return null;
        Request.Builder rb = new Request.Builder().url(url);
        // Wikimedia rechaza (403) el User-Agent genérico de OkHttp: pide uno identificable.
        // Comprobado el 01-12-2026: "okhttp/4.12.0" → 403; el de la app → 200.
        okhttp3.HttpUrl parsed = okhttp3.HttpUrl.parse(url);
        if (parsed != null && parsed.host().endsWith("wikimedia.org")) {
            rb.header("User-Agent", com.directomp3.metadata.providers.MusicBrainzProvider.USER_AGENT);
        }
        Request req = rb.build();
        try (Response resp = NewPipeInit.getSharedClient().newCall(req).execute()) {
            if (!alive(loader, context, taskGeneration)) return null;
            if (!resp.isSuccessful()) {
                // La variante HQ no existe para esta imagen: no volver a pedirla en la sesión.
                if (hq && resp.code() >= 400 && resp.code() < 500) HQ_MISSING.add(url);
                return null;
            }
            ResponseBody body = resp.body();
            if (body == null) return null;
            byte[] bytes = body.bytes();
            if (bytes.length == 0 || bytes.length > (hq ? HQ_MAX_IMAGE_BYTES : MAX_IMAGE_BYTES)) {
                return null;
            }
            Bitmap decoded = decodeBytes(bytes, size);
            if (decoded != null) {
                got[0] = bytes;
                writeDisk(loader, context, own, bytes, taskGeneration, hq);
            }
            return decoded;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static int calculateInSampleSize(@NonNull BitmapFactory.Options options,
                                             int reqWidth,
                                             int reqHeight) {
        int height = options.outHeight;
        int width = options.outWidth;
        int inSampleSize = 1;
        if (height > reqHeight || width > reqWidth) {
            int halfHeight = height / 2;
            int halfWidth = width / 2;
            while ((halfHeight / inSampleSize) >= reqHeight
                    && (halfWidth / inSampleSize) >= reqWidth) {
                inSampleSize *= 2;
            }
        }
        return Math.max(1, inSampleSize);
    }
}
