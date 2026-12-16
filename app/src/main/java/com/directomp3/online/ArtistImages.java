package com.directomp3.online;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.WorkerThread;

import com.directomp3.metadata.providers.MusicBrainzProvider;
import com.directomp3.settings.AppSettings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Fotos del artista para la "Portada dinámica", desde Wikimedia Commons (sin clave ni registro).
 *
 * 1) Wikidata: el primer elemento que coincide con el nombre y tiene ID de artista de
 *    MusicBrainz (P434), para no confundirlo con otra cosa del mismo nombre.
 * 2) Su imagen principal (P18) y los archivos de su categoría de Commons (P373).
 * 3) Solo fotos JPEG/PNG de al menos 1000 px: apaisadas en horizontal (TV); en vertical
 *    (teléfono) también verticales. Se piden escaladas a 1920 px de ancho en pantallas de más
 *    de 1280 px (TV Full HD) y a 1280 en el resto. Commons solo sirve anchos estándar
 *    (comprobado el 15-12-2026: 1280 y 1920 → 200; 1500 → 400).
 *
 * Cada imagen lleva autor y licencia: las licencias CC exigen atribución y se muestra en pantalla.
 * Comprobado el 01-12-2026 contra la API pública (Daft Punk → Q185828, categoría "Daft Punk").
 */
public final class ArtistImages {

    private ArtistImages() {}

    public static final class Image {
        @NonNull public final String url;
        @NonNull public final String author;
        @NonNull public final String license;
        /** Nombre del archivo en Commons (sin "File:"), para el crédito. */
        @NonNull public final String file;

        Image(@NonNull String url, @NonNull String author, @NonNull String license, @NonNull String file) {
            this.url = url;
            this.author = author;
            this.license = license;
            this.file = file;
        }
    }

    private static boolean isArtworkEnabled(@NonNull Context context) {
        return new AppSettings(context).isArtworkEnabled();
    }

    /**
     * Fotos mostradas en esta sesión (la más reciente primero, sin repetir). El reproductor no
     * lleva texto encima: el crédito de cada foto (autor · licencia · archivo) va en
     * Configuración › Acerca de › Créditos.
     */
    private static final java.util.LinkedList<Image> SHOWN = new java.util.LinkedList<>();
    private static final int SHOWN_MAX = 12;

    public static synchronized void markShown(@NonNull Image img) {
        for (java.util.Iterator<Image> it = SHOWN.iterator(); it.hasNext(); ) {
            if (it.next().url.equals(img.url)) it.remove();
        }
        SHOWN.addFirst(img);
        while (SHOWN.size() > SHOWN_MAX) SHOWN.removeLast();
    }

    @NonNull
    public static synchronized List<Image> shown() {
        return new ArrayList<>(SHOWN);
    }

    public interface Callback {
        /** En el hilo principal; lista vacía si no hay fotos (o falló la red). */
        void onImages(@NonNull String artist, @NonNull List<Image> images);
    }

    private static final int MAX_IMAGES = 10;
    /** Ancho pedido a Commons según la pantalla (anchos estándar de Wikimedia). */
    private static int thumbWidth(@NonNull Context context) {
        android.util.DisplayMetrics dm = context.getResources().getDisplayMetrics();
        return Math.max(dm.widthPixels, dm.heightPixels) > 1280 ? 1920 : 1280;
    }
    private static final LruCache<String, List<Image>> CACHE = new LruCache<>(40);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "directo-mp3-artist-images");
        t.setDaemon(true);
        return t;
    });

    /** Busca (o toma de la caché) las fotos de {@code rawArtist}. */
    public static void fetch(@NonNull Context context, @Nullable String rawArtist, @NonNull Callback cb) {
        String artist = cleanArtist(rawArtist);
        if (artist.isEmpty()) {
            MAIN.post(() -> cb.onImages("", Collections.emptyList()));
            return;
        }
        Context appContext = context.getApplicationContext();
        if (!new AppSettings(appContext).isArtworkEnabled()) {
            MAIN.post(() -> cb.onImages(artist, Collections.emptyList()));
            return;
        }
        // Pantalla en vertical (teléfono): también sirven fotos verticales. Caché por orientación.
        final boolean portrait = appContext.getResources().getConfiguration().orientation
                == android.content.res.Configuration.ORIENTATION_PORTRAIT;
        String key = artist.toLowerCase(Locale.ROOT) + (portrait ? "|p" : "|l");
        List<Image> cached = CACHE.get(key);
        if (cached != null) {
            MAIN.post(() -> cb.onImages(artist, isArtworkEnabled(appContext)
                    ? cached : Collections.emptyList()));
            return;
        }
        try {
            EXEC.execute(() -> {
                List<Image> found;
                boolean failed = false;
                // Guardadas para verlas sin conexión: se usan sin red mientras sean recientes;
                // si son viejas se intenta renovar y, si falla la red, sirven las guardadas.
                boolean offline = new AppSettings(appContext).isDynamicCoverOffline();
                java.io.File listFile = offline ? savedList(appContext, key) : null;
                List<Image> saved = listFile == null ? null : readList(listFile);
                boolean fresh = saved != null
                        && System.currentTimeMillis() - listFile.lastModified() < SAVED_MAX_AGE_MS;
                try {
                    if (fresh) {
                        found = saved;
                    } else {
                        found = isArtworkEnabled(appContext)
                                ? load(appContext, artist, portrait) : Collections.emptyList();
                        if (listFile != null && !found.isEmpty()) writeList(listFile, found);
                    }
                } catch (Exception e) {
                    if (saved != null) {
                        found = saved;
                    } else {
                        // Error de red: no se guarda, para reintentar con la próxima canción.
                        found = Collections.emptyList();
                        failed = true;
                    }
                }
                if (!failed && isArtworkEnabled(appContext)) CACHE.put(key, found);
                final List<Image> out = found;
                MAIN.post(() -> cb.onImages(artist, isArtworkEnabled(appContext)
                        ? out : Collections.emptyList()));
            });
        } catch (Exception e) {
            MAIN.post(() -> cb.onImages(artist, Collections.emptyList()));
        }
    }

    // ---- Guardadas para ver sin conexión (Configuración › Reproductor) ----

    private static final long SAVED_MAX_AGE_MS = 30L * 24L * 60L * 60L * 1000L;
    private static final long SAVED_MAX_BYTES = 150L * 1024L * 1024L;
    private static final Object SAVED_LOCK = new Object();

    @NonNull
    private static java.io.File savedDir(@NonNull Context context) {
        return new java.io.File(context.getFilesDir(), "artist_photos");
    }

    @NonNull
    private static java.io.File savedList(@NonNull Context context, @NonNull String key) {
        java.io.File dir = savedDir(context);
        dir.mkdirs();
        return new java.io.File(dir, sha1(key) + ".json");
    }

    /**
     * Archivo donde se guarda la foto {@code url} para verla sin conexión, o null si no aplica
     * (opción apagada o no es de Wikimedia).
     */
    @Nullable
    public static java.io.File savedImageFile(@NonNull Context context, @NonNull String url) {
        okhttp3.HttpUrl parsed = okhttp3.HttpUrl.parse(url);
        if (parsed == null || !parsed.host().endsWith("wikimedia.org")) return null;
        if (!new AppSettings(context).isDynamicCoverOffline()) return null;
        java.io.File dir = new java.io.File(savedDir(context), "img");
        dir.mkdirs();
        return new java.io.File(dir, sha1(url));
    }

    /**
     * Guarda la foto reducida al ancho de la calidad elegida (Configuración › Almacenamiento)
     * y, si se pasa del tope, borra las menos usadas.
     */
    public static void saveImage(@NonNull Context context, @NonNull java.io.File f, @NonNull byte[] data) {
        data = scaledJpeg(data, new AppSettings(context).savedPhotoWidth());
        synchronized (SAVED_LOCK) {
            try (java.io.FileOutputStream out = new java.io.FileOutputStream(f)) {
                out.write(data);
            } catch (Exception e) {
                f.delete();
                return;
            }
            java.io.File[] files = f.getParentFile() == null ? null : f.getParentFile().listFiles();
            if (files == null) return;
            long total = 0;
            for (java.io.File x : files) total += x.length();
            if (total <= SAVED_MAX_BYTES) return;
            java.util.Arrays.sort(files, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
            for (java.io.File x : files) {
                if (total <= SAVED_MAX_BYTES * 3 / 4) break;
                if (x.equals(f)) continue;
                total -= x.length();
                x.delete();
            }
        }
    }

    /** JPEG con ancho máximo {@code maxWidth}; los mismos bytes si ya cabe o si falla. */
    @NonNull
    private static byte[] scaledJpeg(@NonNull byte[] data, int maxWidth) {
        try {
            android.graphics.BitmapFactory.Options b = new android.graphics.BitmapFactory.Options();
            b.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeByteArray(data, 0, data.length, b);
            if (b.outWidth <= maxWidth || b.outWidth <= 0) return data;
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            int sample = 1;
            while (b.outWidth / (sample * 2) >= maxWidth) sample *= 2;
            o.inSampleSize = sample;
            android.graphics.Bitmap src = android.graphics.BitmapFactory.decodeByteArray(data, 0, data.length, o);
            if (src == null) return data;
            int h = Math.max(1, Math.round(src.getHeight() * (maxWidth / (float) src.getWidth())));
            android.graphics.Bitmap dst = src.getWidth() > maxWidth
                    ? android.graphics.Bitmap.createScaledBitmap(src, maxWidth, h, true) : src;
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            dst.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, out);
            if (dst != src) dst.recycle();
            src.recycle();
            return out.toByteArray();
        } catch (Throwable t) {
            return data;
        }
    }

    /** Borra todas las fotos y listas guardadas. */
    public static void clearSaved(@NonNull Context context) {
        synchronized (SAVED_LOCK) {
            deleteTree(savedDir(context));
        }
        CACHE.evictAll();
    }

    /** Bytes ocupados por las fotos guardadas. */
    public static long savedSize(@NonNull Context context) {
        return treeSize(savedDir(context));
    }

    private static long treeSize(@NonNull java.io.File f) {
        if (f.isFile()) return f.length();
        long t = 0;
        java.io.File[] kids = f.listFiles();
        if (kids != null) for (java.io.File k : kids) t += treeSize(k);
        return t;
    }

    private static void deleteTree(@NonNull java.io.File f) {
        java.io.File[] kids = f.listFiles();
        if (kids != null) for (java.io.File k : kids) deleteTree(k);
        f.delete();
    }

    @Nullable
    private static List<Image> readList(@NonNull java.io.File f) {
        if (!f.isFile()) return null;
        try {
            byte[] b;
            try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                b = bo.toByteArray();
            }
            JSONArray arr = new JSONArray(new String(b, StandardCharsets.UTF_8));
            List<Image> out = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                String url = o.optString("url", "");
                if (url.isEmpty()) continue;
                out.add(new Image(url, o.optString("author", ""), o.optString("license", ""),
                        o.optString("file", "")));
            }
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    private static void writeList(@NonNull java.io.File f, @NonNull List<Image> list) {
        try {
            JSONArray arr = new JSONArray();
            for (Image img : list) {
                arr.put(new JSONObject().put("url", img.url).put("author", img.author)
                        .put("license", img.license).put("file", img.file));
            }
            synchronized (SAVED_LOCK) {
                try (java.io.FileOutputStream out = new java.io.FileOutputStream(f)) {
                    out.write(arr.toString().getBytes(StandardCharsets.UTF_8));
                }
            }
        } catch (Exception ignored) { }
    }

    @NonNull
    private static String sha1(@NonNull String s) {
        try {
            byte[] h = java.security.MessageDigest.getInstance("SHA-1")
                    .digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte x : h) sb.append(String.format(Locale.ROOT, "%02x", x));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(s.hashCode());
        }
    }

    /** Nombre utilizable: sin "- Topic", "VEVO" ni "Official". */
    @NonNull
    public static String cleanArtist(@Nullable String raw) {
        if (raw == null) return "";
        String a = raw.trim();
        a = a.replaceAll("(?i)\\s*-\\s*topic$", "");
        a = a.replaceAll("(?i)vevo$", "");
        a = a.replaceAll("(?i)\\s*\\(?official\\)?$", "");
        a = a.trim();
        if (a.equalsIgnoreCase("unknown") || a.equalsIgnoreCase("desconocido")
                || a.equalsIgnoreCase("<unknown>") || a.equalsIgnoreCase("various artists")) return "";
        return a;
    }

    /** Solo el primer artista de "A feat. B", "A & B", "A, B", "A x B" (si el nombre completo no da nada). */
    @NonNull
    static String firstArtist(@NonNull String artist) {
        return artist.split("(?i)\\s+(feat\\.?|ft\\.?|featuring|x|vs\\.?|with)\\s+|\\s*[,&/;+]\\s*")[0].trim();
    }

    @WorkerThread
    @Nullable
    private static String findArtistItem(@NonNull Context context, @NonNull String name) throws Exception {
        JSONObject search = getJson(context, "https://www.wikidata.org/w/api.php?action=query&list=search"
                + "&srlimit=1&format=json&srsearch=" + enc(name + " haswbstatement:P434"));
        JSONObject query = search.optJSONObject("query");
        JSONArray hits = query == null ? null : query.optJSONArray("search");
        if (hits == null || hits.length() == 0) return null;
        String qid = hits.getJSONObject(0).optString("title", "");
        return qid.startsWith("Q") ? qid : null;
    }

    @WorkerThread
    @NonNull
    private static List<Image> load(@NonNull Context context, @NonNull String artist,
                                    boolean portrait) throws Exception {
        // 1) Elemento de Wikidata con ID de artista de MusicBrainz ("Simon & Garfunkel" entero;
        //    si no aparece, el primer artista de una colaboración).
        String qid = findArtistItem(context, artist);
        String first = firstArtist(artist);
        String usedName = artist;
        if (qid == null && !first.isEmpty() && !first.equalsIgnoreCase(artist)) {
            qid = findArtistItem(context, first);
            usedName = first;
        }
        if (qid == null) return Collections.emptyList();

        // 2) Imagen principal (P18) y categoría de Commons (P373).
        JSONObject claims = getJson(context, "https://www.wikidata.org/w/api.php?action=wbgetclaims"
                + "&format=json&entity=" + enc(qid)).optJSONObject("claims");
        String mainFile = claims == null ? null : firstString(claims, "P18");
        String category = claims == null ? null : firstString(claims, "P373");

        // Palabras del nombre que deben aparecer en el nombre del archivo (la categoría y hasta
        // "representa a" traen fotos de otros: teloneros, protestas, discos, "Martin Jackson"…).
        List<String> tokens = nameTokens(usedName);

        List<Image> out = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        String props = "&prop=imageinfo&iiprop=url|size|mime|extmetadata&iiurlwidth=" + thumbWidth(context)
                + "&iiextmetadatafilter=LicenseShortName|Artist&format=json";
        // La imagen principal la eligen los editores de Wikidata: se acepta sin filtro de nombre.
        if (mainFile != null) {
            collect(getJson(context, "https://commons.wikimedia.org/w/api.php?action=query&titles="
                    + enc("File:" + mainFile) + props), out, seen, null, portrait);
        }
        // 3) Fotos marcadas en Commons como "representa a" (P180) ese elemento: la fuente más
        //    fiable. Comprobado el 01-12-2026: Michael Jackson (Q2831) → 14 fotos suyas tras el
        //    filtro (sin vinilos, el musical ni protestas); Metallica → 8; Daft Punk → 4.
        List<Image> more = new ArrayList<>();
        collect(getJson(context, "https://commons.wikimedia.org/w/api.php?action=query"
                + "&generator=search&gsrnamespace=6&gsrlimit=50&gsrsearch="
                + enc("haswbstatement:P180=" + qid + " filetype:bitmap") + props), more, seen, tokens, portrait);
        // 4) Pocas: la categoría, con el mismo filtro.
        if (more.size() < 4 && category != null) {
            collect(getJson(context, "https://commons.wikimedia.org/w/api.php?action=query"
                    + "&generator=categorymembers&gcmtype=file&gcmlimit=50&gcmtitle="
                    + enc("Category:" + category) + props), more, seen, tokens, portrait);
        }
        Collections.shuffle(more);
        out.addAll(more);
        return out.size() > MAX_IMAGES ? new ArrayList<>(out.subList(0, MAX_IMAGES)) : out;
    }

    /** Archivos que no son fotos del artista: discos, carteles, homenajes, protestas… */
    private static final java.util.regex.Pattern NOT_A_PHOTO = java.util.regex.Pattern.compile(
            "\\b(vinyl|vinilo|single|side a|cover|portada|album|poster|cartel|logo|signature|firma"
                    + "|autograph|grave|tomb|tumba|statue|estatua|plaque|placa|mural|graffiti|wax|cera|tribute"
                    + "|homenaje|impersonat\\w*|imitador|protest\\w*|marcha|memorial|ticket|stamp"
                    + "|sello|musical|billboard|sticker|flyer|setlist|book|libro|magazine|revista"
                    + "|record|disco|cd|lp|7 inch|12 inch|cassette|merch\\w*|t shirt|shirt)\\b");

    /** Minúsculas, sin acentos y solo letras/números separados por espacios. */
    @NonNull
    static String normalize(@NonNull String s) {
        String n = java.text.Normalizer.normalize(s.toLowerCase(Locale.ROOT), java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "");
        return n.replaceAll("[^a-z0-9]+", " ").trim();
    }

    /** Palabras significativas del nombre ("Michael Jackson" → michael, jackson). */
    @NonNull
    static List<String> nameTokens(@NonNull String name) {
        List<String> out = new ArrayList<>();
        for (String t : normalize(name).split(" ")) {
            if (t.length() < 2) continue;
            if (t.equals("the") || t.equals("and") || t.equals("los") || t.equals("las")
                    || t.equals("el") || t.equals("la") || t.equals("de") || t.equals("y")) continue;
            out.add(t);
        }
        return out;
    }

    /** ¿El nombre del archivo (sin "File:") es de una foto de ese artista? */
    static boolean titleMatches(@NonNull String fileTitle, @Nullable List<String> tokens) {
        if (tokens == null) return true;
        String t = normalize(fileTitle.replaceFirst("^(?i)file:", "").replaceAll("\\.[A-Za-z0-9]+$", ""));
        if (NOT_A_PHOTO.matcher(t).find()) return false;
        // Todas las palabras del nombre (así "Martin Jackson" no pasa por "Michael Jackson").
        // Se admiten pegadas ("MetallicaO2221017") con contains.
        for (String tok : tokens) if (!t.contains(tok)) return false;
        return true;
    }

    private static void collect(@NonNull JSONObject json, @NonNull List<Image> out,
                                @NonNull List<String> seen, @Nullable List<String> tokens,
                                boolean portrait) {
        JSONObject query = json.optJSONObject("query");
        JSONObject pages = query == null ? null : query.optJSONObject("pages");
        if (pages == null) return;
        JSONArray names = pages.names();
        if (names == null) return;
        for (int i = 0; i < names.length(); i++) {
            JSONObject page = pages.optJSONObject(names.optString(i));
            JSONArray infos = page == null ? null : page.optJSONArray("imageinfo");
            JSONObject ii = infos == null || infos.length() == 0 ? null : infos.optJSONObject(0);
            if (ii == null) continue;
            String fileTitle = page.optString("title", "");
            if (!titleMatches(fileTitle, tokens)) continue;
            String mime = ii.optString("mime", "");
            int w = ii.optInt("width", 0);
            int h = ii.optInt("height", 0);
            if (!("image/jpeg".equals(mime) || "image/png".equals(mime))) continue;
            // TV / horizontal: apaisadas de al menos 1000 px. Vertical: cualquier orientación,
            // con el lado mayor de al menos 1000 px (centerCrop llena la pantalla).
            if (h <= 0 || w <= 0) continue;
            if (portrait ? Math.max(w, h) < 1000 : (w < 1000 || w < h * 1.15f)) continue;
            String url = ii.optString("thumburl", ii.optString("url", ""));
            if (url.isEmpty() || seen.contains(url)) continue;
            JSONObject em = ii.optJSONObject("extmetadata");
            String author = stripHtml(meta(em, "Artist"));
            String license = stripHtml(meta(em, "LicenseShortName"));
            seen.add(url);
            out.add(new Image(url, author, license,
                    fileTitle.replaceFirst("^(?i)file:", "")));
        }
    }

    @NonNull
    private static String meta(@Nullable JSONObject em, @NonNull String name) {
        JSONObject o = em == null ? null : em.optJSONObject(name);
        return o == null ? "" : o.optString("value", "");
    }

    @NonNull
    private static String stripHtml(@NonNull String s) {
        String t = s.replaceAll("<[^>]*>", " ").replace("&amp;", "&").replace("&nbsp;", " ")
                .replace("&quot;", "\"").replace("&#39;", "'").replaceAll("\\s+", " ").trim();
        return t.length() > 60 ? t.substring(0, 57) + "…" : t;
    }

    @Nullable
    private static String firstString(@NonNull JSONObject claims, @NonNull String prop) {
        JSONArray arr = claims.optJSONArray(prop);
        if (arr == null || arr.length() == 0) return null;
        JSONObject snak = arr.optJSONObject(0) == null ? null : arr.optJSONObject(0).optJSONObject("mainsnak");
        JSONObject dv = snak == null ? null : snak.optJSONObject("datavalue");
        String v = dv == null ? null : dv.optString("value", null);
        return v == null || v.isEmpty() ? null : v;
    }

    @NonNull
    private static String enc(@NonNull String s) throws Exception {
        return URLEncoder.encode(s, StandardCharsets.UTF_8.name());
    }

    @NonNull
    private static JSONObject getJson(@NonNull Context context, @NonNull String url) throws Exception {
        if (!isArtworkEnabled(context)) throw new java.util.concurrent.CancellationException();
        // Wikimedia pide un User-Agent identificable: el mismo que ya usa la app con MusicBrainz.
        Request req = new Request.Builder().url(url)
                .header("User-Agent", MusicBrainzProvider.USER_AGENT)
                .header("Accept", "application/json")
                .build();
        try (Response resp = NewPipeInit.getSharedClient().newCall(req).execute()) {
            if (!isArtworkEnabled(context)) throw new java.util.concurrent.CancellationException();
            ResponseBody body = resp.body();
            if (!resp.isSuccessful() || body == null) throw new java.io.IOException("HTTP " + resp.code());
            return new JSONObject(body.string());
        }
    }
}
