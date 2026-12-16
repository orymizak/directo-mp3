package com.directomp3.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.util.AttributeSet;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.directomp3.online.ArtistImages;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * "Portada dinámica": fotos del artista a pantalla completa que se suceden con un fundido lento
 * y un movimiento continuo (al estilo de Xbox Music en Windows Phone): desplazamiento lateral,
 * acercamiento o alejamiento, alternados.
 *
 * Sin texto encima (decisión de David, 01-12-2026): el crédito de cada foto se muestra en
 * Configuración › Acerca de › Créditos ({@link ArtistImages#shown()}).
 */
public class DynamicCoverView extends FrameLayout {

    /**
     * Tiempos (01-12-2026, el doble que antes): cada foto se mueve durante {@link #MOTION_MS}
     * desde que empieza a entrar; al terminar el movimiento se queda fija {@link #HOLD_MS} y
     * entonces empieza el fundido a la siguiente ({@link #FADE_MS}, antes 4,5 s). Una foto nueva
     * cada 20 s (antes 10 s).
     */
    private static final long MOTION_MS = 15000L;
    private static final long HOLD_MS = 5000L;
    private static final long FADE_MS = 9000L;
    /** Tiempo entre el inicio de una foto y el del fundido a la siguiente. */
    private static final long SHOW_MS = MOTION_MS + HOLD_MS;
    private static final int SIZE_PX = 1280;

    private final ImageView[] layers = new ImageView[2];
    private final Random random = new Random();
    private final List<ArtistImages.Image> images = new ArrayList<>();
    private int front = 0;
    private int index = -1;
    /** Movimiento de la última foto (para no repetir el mismo dos veces seguidas). */
    private int lastMotion = -1;
    private boolean running = false;
    /** Detenida en una foto (la música terminó): no avanza ni se mueve hasta {@link #resume()}. */
    private boolean frozen = false;
    /** Cambia con cada lista nueva: descarta descargas que llegan tarde. */
    private int generation = 0;
    @Nullable private Runnable onFirstImage;
    /** Destino del movimiento actual, para reanudarlo si se pausó. */
    private float targetScale = 1.08f, targetX = 0f, targetY = 0f;
    private long shownAtMs = 0L;
    private long remainingShowMs = 0L;
    @Nullable private Runnable pendingMotion;

    private final Runnable advance = this::showNext;

    public DynamicCoverView(@NonNull Context context) {
        this(context, null);
    }

    public DynamicCoverView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        setClipChildren(true);
        for (int i = 0; i < 2; i++) {
            ImageView iv = new ImageView(context);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setAlpha(0f);
            addView(iv, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            layers[i] = iv;
        }
    }

    /** Se llama una vez, al mostrarse la primera foto (p. ej. para aclarar el oscurecido). */
    public void setOnFirstImage(@Nullable Runnable r) {
        onFirstImage = r;
    }

    /**
     * Antes de la primera foto de cada lista se deja ver la carátula de la canción este tiempo
     * (al abrir el reproductor o cambiar de canción): primero la carátula, luego el fundido.
     */
    public static final long COVER_FIRST_MS = 4000L;

    /** Nuevas fotos (otro artista). Lista vacía = se apaga y deja ver lo de debajo. */
    public void setImages(@NonNull List<ArtistImages.Image> list) {
        setImages(list, COVER_FIRST_MS);
    }

    public void setImages(@NonNull List<ArtistImages.Image> list, long startDelayMs) {
        generation++;
        frozen = false;
        removeCallbacks(advance);
        if (pendingMotion != null) {
            removeCallbacks(pendingMotion);
            pendingMotion = null;
        }
        shownAtMs = 0L;
        remainingShowMs = 0L;
        images.clear();
        images.addAll(list);
        // Orden distinto cada vez (antes siempre el mismo orden de Wikimedia).
        java.util.Collections.shuffle(images, random);
        index = -1;
        if (images.isEmpty()) {
            // Se vacía del todo (con un fundido corto): si no, al volver a mostrarse reaparecía
            // un instante la foto anterior.
            running = false;
            fadeOutLayers(() -> setVisibility(GONE));
            return;
        }
        running = true;
        if (startDelayMs > 0L) {
            fadeOutLayers(null);
            postDelayed(advance, startDelayMs);
        } else {
            showNext();
        }
    }

    private static final long CLEAR_FADE_MS = 450L;

    /** Funde las dos capas y las vacía; {@code then} al terminar (si nada más cambió entretanto). */
    private void fadeOutLayers(@Nullable Runnable then) {
        final int gen = generation;
        boolean any = false;
        for (ImageView iv : layers) {
            iv.animate().cancel();
            if (getVisibility() == VISIBLE && iv.getDrawable() != null && iv.getAlpha() > 0f) {
                any = true;
                iv.animate().alpha(0f).setDuration(CLEAR_FADE_MS)
                        .setInterpolator(new AccelerateDecelerateInterpolator())
                        .withEndAction(() -> {
                            if (gen != generation) return;
                            iv.setImageDrawable(null);
                        }).start();
            } else {
                iv.setAlpha(0f);
                iv.setImageDrawable(null);
            }
        }
        if (then == null) return;
        if (!any) {
            then.run();
            return;
        }
        postDelayed(() -> {
            if (gen == generation) then.run();
        }, CLEAR_FADE_MS);
    }

    /** Vacía y oculta al instante, sin fundido (p. ej. tras salir de la pantalla con el arrastre). */
    public void clearNow() {
        generation++;
        running = false;
        frozen = false;
        removeCallbacks(advance);
        if (pendingMotion != null) {
            removeCallbacks(pendingMotion);
            pendingMotion = null;
        }
        images.clear();
        for (ImageView iv : layers) {
            iv.animate().cancel();
            iv.setAlpha(0f);
            iv.setImageDrawable(null);
        }
        setVisibility(GONE);
    }

    /**
     * Otra canción del mismo artista: las fotos se funden, se ve la carátula
     * {@link #COVER_FIRST_MS} y la presentación vuelve a empezar (otro orden).
     */
    public void restartWithCover() {
        if (images.isEmpty()) return;
        setImages(new ArrayList<>(images));
    }

    private int blurLevel = 0;

    /** Intensidad de cada nivel del desenfoque (0 · 0,3 · 0,6 · 1). */
    public static final float[] BLUR_STRENGTH = {0f, 0.3f, 0.6f, 1f};

    /** Desenfoque de las fotos (índice de {@link #BLUR_STRENGTH}); se aplica desde la foto siguiente. */
    public void setBlurLevel(int level) {
        blurLevel = Math.max(0, Math.min(BLUR_STRENGTH.length - 1, level));
    }

    private static final java.util.concurrent.ExecutorService BLUR_EXEC =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "directo-mp3-photo-blur");
                t.setDaemon(true);
                return t;
            });

    /** Ancho de trabajo del desenfoque: suficiente para un fondo y rápido en ARMv7. */
    private static final int BLUR_WIDTH = 480;

    /**
     * Desenfoque casi gaussiano (sirve en Android 11, sin RenderEffect): la foto se reduce
     * suavemente a {@link #BLUR_WIDTH} px y se le aplican tres pasadas de desenfoque de caja
     * (horizontal + vertical). El radio sale de la intensidad: 0,3 → 3 px, 0,6 → 6 px, 1 → 10 px
     * (a 480 px de ancho; la imagen se amplía al mostrarla, ya sin bordes duros).
     */
    @NonNull
    static android.graphics.Bitmap soften(@NonNull android.graphics.Bitmap src, int level) {
        float strength = BLUR_STRENGTH[Math.max(0, Math.min(BLUR_STRENGTH.length - 1, level))];
        if (strength <= 0f) return src;
        int w = Math.max(1, src.getWidth()), h = Math.max(1, src.getHeight());
        float ratio = h / (float) w;
        android.graphics.Bitmap b = src;
        int cw = w;
        // Reducción por mitades (bilineal sin dientes) y el último paso al ancho exacto.
        while (cw / 2 >= BLUR_WIDTH) {
            cw /= 2;
            b = android.graphics.Bitmap.createScaledBitmap(b, cw, Math.max(1, Math.round(cw * ratio)), true);
        }
        int tw = Math.min(cw, BLUR_WIDTH), th = Math.max(1, Math.round(tw * ratio));
        b = android.graphics.Bitmap.createScaledBitmap(b, tw, th, true);
        if (b == src) b = src.copy(android.graphics.Bitmap.Config.ARGB_8888, true);
        int radius = Math.max(1, Math.round(strength * 10f));
        int[] px = new int[tw * th];
        b.getPixels(px, 0, tw, 0, 0, tw, th);
        int[] tmp = new int[px.length];
        for (int pass = 0; pass < 3; pass++) {
            boxBlur(px, tmp, tw, th, radius, true);
            boxBlur(tmp, px, tw, th, radius, false);
        }
        android.graphics.Bitmap out = android.graphics.Bitmap.createBitmap(tw, th,
                android.graphics.Bitmap.Config.ARGB_8888);
        out.setPixels(px, 0, tw, 0, 0, tw, th);
        return out;
    }

    /** Una pasada de caja (media móvil) en horizontal o vertical, con bordes repetidos. */
    private static void boxBlur(int[] in, int[] out, int w, int h, int r, boolean horizontal) {
        int len = horizontal ? w : h, lines = horizontal ? h : w;
        int div = 2 * r + 1;
        for (int line = 0; line < lines; line++) {
            int base = horizontal ? line * w : line;
            int step = horizontal ? 1 : w;
            int sa = 0, sr = 0, sg = 0, sb = 0;
            for (int i = -r; i <= r; i++) {
                int c = in[base + Math.max(0, Math.min(len - 1, i)) * step];
                sa += c >>> 24; sr += (c >> 16) & 0xFF; sg += (c >> 8) & 0xFF; sb += c & 0xFF;
            }
            for (int i = 0; i < len; i++) {
                out[base + i * step] = ((sa / div) << 24) | ((sr / div) << 16) | ((sg / div) << 8) | (sb / div);
                int cOut = in[base + Math.max(0, i - r) * step];
                int cIn = in[base + Math.min(len - 1, i + r + 1) * step];
                sa += (cIn >>> 24) - (cOut >>> 24);
                sr += ((cIn >> 16) & 0xFF) - ((cOut >> 16) & 0xFF);
                sg += ((cIn >> 8) & 0xFF) - ((cOut >> 8) & 0xFF);
                sb += (cIn & 0xFF) - (cOut & 0xFF);
            }
        }
    }

    /** ¿Se está viendo una foto (o entrando con su fundido)? */
    public boolean isShowingPhoto() {
        if (getVisibility() != VISIBLE) return false;
        for (ImageView iv : layers) {
            if (iv.getDrawable() != null && iv.getAlpha() > 0.05f) return true;
        }
        return false;
    }

    public boolean hasImages() {
        return !images.isEmpty();
    }

    /**
     * Se detiene en la foto actual (la música terminó o está en pausa): sin fundidos ni movimiento.
     * Si estaba a mitad de un fundido, se pausa en su punto actual.
     */
    public void freeze() {
        if (frozen || images.isEmpty()) return;
        frozen = true;
        running = false;
        generation++;
        removeCallbacks(advance);
        if (pendingMotion != null) {
            removeCallbacks(pendingMotion);
            pendingMotion = null;
        }
        long elapsed = shownAtMs > 0L
                ? Math.max(0L, android.os.SystemClock.uptimeMillis() - shownAtMs) : 0L;
        remainingShowMs = Math.max(1500L, remainingShowMs - elapsed);
        for (ImageView iv : layers) iv.animate().cancel();
    }

    public boolean isFrozen() {
        return frozen;
    }

    /** Vuelve a avanzar (la música siguió): reactiva el movimiento y la transición. */
    public void resume() {
        if (!frozen) return;
        frozen = false;
        if (images.isEmpty()) return;
        running = true;
        shownAtMs = android.os.SystemClock.uptimeMillis();
        ImageView shown = layers[front];
        ImageView other = layers[1 - front];
        if (shown.getDrawable() != null) {
            float alpha = shown.getAlpha();
            if (alpha < 0.999f) {
                long fadeLeft = Math.max(300L, Math.round(FADE_MS * (1f - alpha)));
                final boolean holdOut = other.getDrawable() != null
                        && other.getAlpha() > 0f;
                shown.animate().alpha(1f).setDuration(fadeLeft)
                        .setInterpolator(new AccelerateDecelerateInterpolator())
                        .withEndAction(() -> {
                            if (holdOut && layers[1 - front] == other) other.setAlpha(0f);
                        })
                        .start();
                if (!holdOut && other.getAlpha() > 0f) {
                    long outLeft = Math.max(300L, Math.round(FADE_MS * other.getAlpha()));
                    other.animate().alpha(0f).setDuration(outLeft)
                            .setInterpolator(new AccelerateDecelerateInterpolator()).start();
                }
            }
            // Si ya había alcanzado (o casi) el destino, elegir otro suave para que siga en movimiento.
            boolean nearTarget = Math.abs(shown.getScaleX() - targetScale) < 0.01f
                    && Math.abs(shown.getTranslationX() - targetX) < 2f
                    && Math.abs(shown.getTranslationY() - targetY) < 2f;
            if (nearTarget) {
                float w = Math.max(1, getWidth()), h = Math.max(1, getHeight());
                targetScale = shown.getScaleX() > 1.12f ? 1.05f : 1.18f;
                targetX = (random.nextFloat() - 0.5f) * w * 0.06f;
                targetY = (random.nextFloat() - 0.5f) * h * 0.04f;
            }
            final float fs = targetScale, fx = targetX, fy = targetY;
            pendingMotion = () -> {
                pendingMotion = null;
                if (!running || frozen) return;
                shown.animate().scaleX(fs).scaleY(fs)
                        .translationX(fx).translationY(fy)
                        .setDuration(MOTION_MS / 2).setInterpolator(new LinearInterpolator())
                        .start();
            };
            shown.postOnAnimation(pendingMotion);
        }
        if (images.size() > 1) {
            postDelayed(advance, remainingShowMs > 0L ? remainingShowMs : 1500L);
        }
    }

    /** Detiene la animación (al cerrar el reproductor). */
    public void stop() {
        running = false;
        frozen = false;
        generation++;
        removeCallbacks(advance);
        if (pendingMotion != null) {
            removeCallbacks(pendingMotion);
            pendingMotion = null;
        }
        shownAtMs = 0L;
        remainingShowMs = 0L;
        for (ImageView iv : layers) {
            iv.animate().cancel();
            iv.setImageDrawable(null);
        }
    }

    private void showNext() {
        if (!running || images.isEmpty()) return;
        index++;
        if (index >= images.size()) {
            // Vuelta completa: se baraja otra vez, sin repetir la última foto al empezar.
            ArtistImages.Image last = images.get(images.size() - 1);
            java.util.Collections.shuffle(images, random);
            if (images.size() > 1 && images.get(0) == last) {
                java.util.Collections.swap(images, 0, 1 + random.nextInt(images.size() - 1));
            }
            index = 0;
        }
        final ArtistImages.Image img = images.get(index);
        final int gen = generation;
        ThumbnailLoader.getInstance().fetch(getContext(), img.url, SIZE_PX, bitmap -> {
            if (gen != generation || !running) return;
            if (bitmap == null) {
                // Esta no cargó: probar la siguiente en un momento (si hay otra).
                if (images.size() > 1) postDelayed(advance, 400L);
                return;
            }
            if (blurLevel <= 0) {
                crossfadeTo(bitmap);
                ArtistImages.markShown(img);
                if (images.size() > 1) postDelayed(advance, SHOW_MS);
                return;
            }
            // El desenfoque se calcula fuera del hilo principal.
            final int level = blurLevel;
            BLUR_EXEC.execute(() -> {
                android.graphics.Bitmap soft;
                try {
                    soft = soften(bitmap, level);
                } catch (Throwable t) {
                    soft = bitmap;
                }
                final android.graphics.Bitmap shown = soft;
                post(() -> {
                    if (gen != generation || !running) return;
                    crossfadeTo(shown);
                    ArtistImages.markShown(img);
                    if (images.size() > 1) postDelayed(advance, SHOW_MS);
                });
            });
        });
    }

    private static final int MOTIONS = 8;
    private final List<Integer> motionBag = new ArrayList<>();

    /** Siguiente movimiento de la bolsa barajada (sin repetir el anterior). */
    private int nextMotion() {
        if (motionBag.isEmpty()) {
            for (int m = 0; m < MOTIONS; m++) motionBag.add(m);
            java.util.Collections.shuffle(motionBag, random);
            if (motionBag.get(0) == lastMotion) java.util.Collections.swap(motionBag, 0, MOTIONS - 1);
        }
        int m = motionBag.remove(0);
        lastMotion = m;
        return m;
    }

    private void crossfadeTo(@NonNull Bitmap bitmap) {
        boolean first = getVisibility() != VISIBLE || layers[front].getDrawable() == null;
        setVisibility(VISIBLE);
        ImageView out = layers[front];
        ImageView in = layers[1 - front];
        front = 1 - front;
        in.animate().cancel();
        in.setImageBitmap(bitmap);

        // Movimientos (8): paneo a la derecha / izquierda / arriba / abajo, dos diagonales,
        // acercamiento y alejamiento. Salen de una "bolsa" barajada: todos aparecen antes de
        // repetirse y nunca el mismo dos veces seguidas. Amplitud y punto de partida también
        // varían un poco en cada foto.
        int motion = nextMotion();
        float w = Math.max(1, getWidth()), h = Math.max(1, getHeight());
        float s0, s1, x0, x1, y0, y1;
        float jitter = (random.nextFloat() - 0.5f) * h * 0.03f;
        if (motion <= 5) {
            float scale = 1.14f + random.nextFloat() * 0.08f;
            float spanX = w * (scale - 1f) / 2f * (0.75f + random.nextFloat() * 0.2f);
            float spanY = h * (scale - 1f) / 2f * (0.75f + random.nextFloat() * 0.2f);
            s0 = scale;
            s1 = scale + (random.nextFloat() - 0.5f) * 0.04f;
            float dx, dy;
            switch (motion) {
                case 0: dx = 1; dy = 0; break;   // derecha
                case 1: dx = -1; dy = 0; break;  // izquierda
                case 2: dx = 0; dy = -1; break;  // arriba
                case 3: dx = 0; dy = 1; break;   // abajo
                case 4: dx = 1; dy = random.nextBoolean() ? 1 : -1; break;
                default: dx = -1; dy = random.nextBoolean() ? 1 : -1; break;
            }
            x0 = dx == 0 ? jitter : -dx * spanX;
            x1 = dx == 0 ? -jitter : dx * spanX;
            y0 = dy == 0 ? jitter : -dy * spanY;
            y1 = dy == 0 ? -jitter : dy * spanY;
        } else {
            float lo = 1.02f + random.nextFloat() * 0.04f;
            float hi = 1.18f + random.nextFloat() * 0.08f;
            float fx = (random.nextFloat() - 0.5f) * w * 0.08f;
            float fy = (random.nextFloat() - 0.5f) * h * 0.08f;
            if (motion == 6) { // acercamiento hacia un punto al azar
                s0 = lo; s1 = hi; x0 = 0f; y0 = 0f; x1 = fx; y1 = fy;
            } else {           // alejamiento desde un punto al azar
                s0 = hi; s1 = lo; x0 = fx; y0 = fy; x1 = 0f; y1 = 0f;
            }
        }
        targetScale = s1;
        targetX = x1;
        targetY = y1;
        in.setScaleX(s0);
        in.setScaleY(s0);
        in.setTranslationX(x0);
        in.setTranslationY(y0);
        in.setAlpha(0f);
        in.bringToFront();
        shownAtMs = android.os.SystemClock.uptimeMillis();
        remainingShowMs = SHOW_MS;
        final boolean holdOut = !first;
        in.animate().alpha(1f).setDuration(FADE_MS)
                .setInterpolator(new AccelerateDecelerateInterpolator())
                .withEndAction(() -> {
                    // La que salió (opaca durante el fundido, sin dejar ver la carátula) se oculta cuando la nueva ya cubre todo.
                    if (holdOut && layers[1 - front] == out) out.setAlpha(0f);
                })
                .start();
        // Segunda animación (independiente del fundido): movimiento continuo de MOTION_MS desde
        // que la foto empieza a entrar, sin aceleraciones; después queda fija HOLD_MS (y durante
        // su fundido de salida).
        final float fs = s1, fx = x1, fy = y1;
        if (pendingMotion != null) removeCallbacks(pendingMotion);
        pendingMotion = () -> {
            pendingMotion = null;
            if (!running || frozen) return;
            in.animate().scaleX(fs).scaleY(fs)
                    .translationX(fx).translationY(fy)
                    .setDuration(MOTION_MS).setInterpolator(new LinearInterpolator())
                    .start();
        };
        in.postOnAnimation(pendingMotion);
        if (!holdOut) {
            out.animate().alpha(0f).setDuration(FADE_MS)
                    .setInterpolator(new AccelerateDecelerateInterpolator()).start();
        } else {
            // La nueva entra por encima; la que sale sigue opaca y se oculta al terminar el
            // fundido, así nunca se ve la carátula entre dos fotos.
            out.animate().cancel();
            out.setAlpha(1f);
        }
        if (first && onFirstImage != null) onFirstImage.run();
    }
}
