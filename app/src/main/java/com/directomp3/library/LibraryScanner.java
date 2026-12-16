package com.directomp3.library;

import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.provider.MediaStore;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.documentfile.provider.DocumentFile;

import com.directomp3.model.Song;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Escaneo de música local (MediaStore) y de carpetas USB (SAF).
 */
public class LibraryScanner {

    private static final String[] AUDIO_EXTENSIONS = {
        ".mp3", ".flac", ".m4a", ".aac", ".ogg", ".oga", ".wav", ".opus"
    };

    private static final Uri ALBUM_ART_URI =
            Uri.parse("content://media/external/audio/albumart");

    /** Música indexada por MediaStore. Lanza excepción si la consulta falla. */
    public static List<Song> scanMediaStore(Context context) {
        List<Song> songs = new ArrayList<>();
        String[] projection = {
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.ALBUM_ID,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.DATA
        };
        java.util.Map<String, java.util.Set<String>> dirListing = new java.util.HashMap<>();
        java.util.Map<Long, Boolean> albumArtExists = new java.util.HashMap<>();
        java.io.File coverDir = com.directomp3.data.DownloadHelper.getCoverDir(context);
        String selection = MediaStore.Audio.Media.IS_MUSIC + " != 0 AND "
                + MediaStore.Audio.Media.DURATION + " > 0";
        String sortOrder = MediaStore.Audio.Media.TITLE + " ASC";

        Cursor cursor = context.getContentResolver().query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection, selection, null, sortOrder);
        if (cursor == null) {
            throw new IllegalStateException("MediaStore devolvió un cursor nulo");
        }
        try {
            int idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID);
            int titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE);
            int artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST);
            int albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM);
            int albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID);
            int durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION);
            int dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA);
            while (cursor.moveToNext()) {
                long id = cursor.getLong(idCol);
                long albumId = cursor.getLong(albumIdCol);
                Uri uri = ContentUris.withAppendedId(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id);
                String path = dataCol >= 0 ? cursor.getString(dataCol) : null;
                java.io.File parent = path != null ? new java.io.File(path).getParentFile() : null;
                String folderPath = parent != null ? parent.getAbsolutePath() : null;
                String folderName = parent != null ? parent.getName() : null;
                String artworkUri = path != null
                        ? findSidecarCover(path, coverDir, dirListing) : null;
                if (artworkUri == null && albumId > 0L && !isAppDownloadFolder(folderPath)) {
                    Uri candidate = ContentUris.withAppendedId(ALBUM_ART_URI, albumId);
                    if (hasAlbumArt(context, albumId, candidate, albumArtExists)) {
                        artworkUri = candidate.toString();
                    }
                }
                if (artworkUri == null && isAppDownloadFolder(folderPath)) {
                    // Descargas sin covers/<nombre>.jpg: la carátula va incrustada en el archivo
                    // (el álbum de MediaStore se comparte entre descargas y no sirve).
                    artworkUri = uri.toString();
                }
                String title = cursor.getString(titleCol);
                String artist = cursor.getString(artistCol);
                if (Song.isUnknownArtist(artist) && title != null && title.contains(" - ")) {
                    // Sin etiquetas: el título es el nombre del archivo. Mostrar solo la pista.
                    // Descargas de la app: "Vídeo - Canal"; el resto, la regla local (quita el
                    // n.º de pista y no parte dentro de paréntesis).
                    String[] ta = path != null && path.contains("/Music/directo-mp3/")
                            ? com.directomp3.data.DownloadHelper.parseDownloadName(title)
                            : Song.splitLocal(title, "");
                    title = ta[0];
                    if (!ta[1].isEmpty()) artist = ta[1];
                }
                songs.add(new Song(
                        id,
                        title,
                        artist,
                        cursor.getString(albumCol),
                        cursor.getLong(durationCol),
                        uri,
                        "local",
                        artworkUri).withFolder(folderPath, folderName));
            }
        } finally {
            cursor.close();
        }
        return songs;
    }

    /** Archivos de audio de una carpeta SAF (USB). Recursivo, con límite de profundidad y control de errores. */
    public static List<Song> scanDocumentTree(Context context, Uri treeUri) {
        List<Song> songs = new ArrayList<>();
        if (treeUri == null) {
            throw new IllegalArgumentException("URI de carpeta USB nula");
        }
        DocumentFile root;
        try {
            root = DocumentFile.fromTreeUri(context, treeUri);
        } catch (RuntimeException e) {
            throw new IllegalStateException("URI USB no válida o inaccesible", e);
        }
        if (root == null || !root.exists() || !root.canRead()) {
            throw new IllegalStateException("La carpeta elegida ya no existe o no es accesible");
        }
        scanDocumentFile(root, songs, 0);
        return songs;
    }

    private static void scanDocumentFile(DocumentFile dir, List<Song> out, int depth) {
        if (depth > 6 || Thread.currentThread().isInterrupted()) return;
        DocumentFile[] files;
        try {
            files = dir.listFiles();
        } catch (RuntimeException ignored) {
            return;
        }
        if (files == null) return;
        for (DocumentFile file : files) {
            if (Thread.currentThread().isInterrupted()) return;
            if (file == null) continue;
            try {
                if (file.isDirectory()) {
                    scanDocumentFile(file, out, depth + 1);
                } else if (file.isFile() && isAudioFile(file.getName())) {
                    String name = file.getName();
                    String baseName = name == null ? Song.DEFAULT_TITLE
                            : name.replaceAll("\\.[^.]+$", "");
                    String parsedTitle = baseName;
                    String parsedArtist = Song.DEFAULT_ARTIST;
                    int sep = baseName.indexOf(" - ");
                    if (sep > 0 && sep + 3 < baseName.length()) {
                        parsedArtist = baseName.substring(0, sep).trim();
                        parsedTitle = baseName.substring(sep + 3).trim();
                    }
                    String folderPath = dir.getUri().toString();
                    String folderName = dir.getName();
                    out.add(new Song(
                            file.getUri().toString().hashCode(),
                            parsedTitle,
                            parsedArtist,
                            Song.DEFAULT_ALBUM,
                            0,
                            file.getUri(),
                            "usb",
                            null).withFolder(folderPath, folderName));
                }
            } catch (RuntimeException ignored) {
                // Ignorar entradas corruptas o desconectadas durante el recorrido SAF.
            }
        }
    }

    /**
     * Lee metadatos locales embebidos (ID3/Vorbis/MP4) de un archivo SAF/USB sin red.
     * Devuelve la canción original si el archivo no es accesible o no aporta nuevos datos.
     */
    @NonNull
    public static Song extractLocalTags(@NonNull Context context, @NonNull Song song) {
        if ((!"usb".equals(song.source) && !"local".equals(song.source)) || song.uri == null) {
            return song;
        }
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(context, song.uri);
            String title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);
            String artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST);
            if (artist == null || artist.trim().isEmpty()) {
                artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST);
            }
            String album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM);
            String durationStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            long durationMs = song.durationMs;
            if (durationStr != null) {
                try {
                    durationMs = Math.max(durationMs, Long.parseLong(durationStr.trim()));
                } catch (NumberFormatException ignored) {
                    // Mantener duración previa.
                }
            }

            String resolvedTitle = !Song.isUnknownTitle(title) ? title.trim() : song.title;
            String resolvedArtist = !Song.isUnknownArtist(artist) ? artist.trim() : song.artist;
            String resolvedAlbum = !Song.isUnknownAlbum(album) ? album.trim() : song.album;
            String resolvedArtwork = song.artworkUrl;
            if (resolvedArtwork == null) {
                byte[] embedded = retriever.getEmbeddedPicture();
                if (embedded != null && embedded.length > 0) {
                    resolvedArtwork = song.uri.toString();
                }
            }
            return new Song(
                    song.id,
                    resolvedTitle,
                    resolvedArtist,
                    resolvedAlbum,
                    durationMs,
                    song.uri,
                    song.source,
                    resolvedArtwork).withFolder(song.folderPath, song.folderName);
        } catch (Exception ignored) {
            return song;
        } finally {
            try {
                retriever.release();
            } catch (Exception ignored) {
                // Ignorar errores al liberar retriever.
            }
        }
    }

    /**
     * Carátula externa: la que guardan las descargas en covers/<nombre>.jpg, o junto al
     * audio "<nombre>.jpg/.png", "cover.jpg" o "folder.jpg". Devuelve una URI file:// o null.
     */
    @Nullable
    static String findSidecarCover(@Nullable String audioPath, @Nullable java.io.File coverDir,
                                   @NonNull java.util.Map<String, java.util.Set<String>> cache) {
        if (audioPath == null || audioPath.isEmpty()) return null;
        java.io.File audio = new java.io.File(audioPath);
        if (coverDir != null) {
            java.io.File own = new java.io.File(coverDir,
                    audio.getName().replaceAll("\\.[^.]+$", "") + ".jpg");
            if (own.exists() && own.length() > 0) return Uri.fromFile(own).toString();
        }
        java.io.File dir = audio.getParentFile();
        if (dir == null) return null;
        String dirPath = dir.getAbsolutePath();
        java.util.Set<String> names = cache.get(dirPath);
        if (names == null) {
            names = new java.util.HashSet<>();
            String[] list = dir.list();
            if (list != null) {
                for (String n : list) names.add(n.toLowerCase(Locale.ROOT));
            }
            cache.put(dirPath, names);
        }
        String base = audio.getName().replaceAll("\\.[^.]+$", "");
        String[] candidates = {base + ".jpg", base + ".jpeg", base + ".png", base + ".webp",
                "cover.jpg", "cover.png", "folder.jpg", "folder.png"};
        for (String c : candidates) {
            if (names.contains(c.toLowerCase(Locale.ROOT))) {
                java.io.File f = new java.io.File(dir, c);
                if (!f.exists()) {
                    // Mayúsculas distintas en disco: buscar el nombre real.
                    String[] list = dir.list();
                    if (list == null) continue;
                    for (String n : list) {
                        if (n.equalsIgnoreCase(c)) { f = new java.io.File(dir, n); break; }
                    }
                }
                return Uri.fromFile(f).toString();
            }
        }
        return null;
    }

    /** Comprueba (con caché por albumId) si MediaStore tiene realmente carátula para el álbum. */
    private static boolean hasAlbumArt(@NonNull Context context, long albumId, @NonNull Uri artUri,
                                       @NonNull java.util.Map<Long, Boolean> cache) {
        Boolean cached = cache.get(albumId);
        if (cached != null) return cached;
        boolean exists = false;
        try (android.content.res.AssetFileDescriptor afd =
                     context.getContentResolver().openAssetFileDescriptor(artUri, "r")) {
            exists = afd != null;
        } catch (Exception ignored) {
            exists = false;
        }
        cache.put(albumId, exists);
        return exists;
    }

    /** Indica si la ruta corresponde a la carpeta propia de descargas de la app (Music/directo-mp3). */
    @Nullable private static volatile String cachedAppDir;

    /**
     * Ruta de la carpeta de la app, calculada una vez: se consulta por cada canción al agrupar
     * la biblioteca y getDownloadDir() toca el disco (exists/mkdirs). Antes costaba ~180 ms en
     * el hilo principal cada vez que se entraba a Canciones (tirón al deslizar entre secciones).
     */
    @NonNull
    private static String appDirPath() {
        String dir = cachedAppDir;
        if (dir == null) {
            dir = com.directomp3.data.DownloadHelper.getDownloadDir().getAbsolutePath().replace('\\', '/');
            while (dir.endsWith("/")) dir = dir.substring(0, dir.length() - 1);
            cachedAppDir = dir;
        }
        return dir;
    }

    public static boolean isAppDownloadFolder(@Nullable String folderPath) {
        if (folderPath == null || folderPath.trim().isEmpty()) return false;
        String norm = folderPath.replace('\\', '/');
        while (norm.endsWith("/")) norm = norm.substring(0, norm.length() - 1);
        if (norm.equalsIgnoreCase(appDirPath())) return true;
        return norm.toLowerCase(Locale.ROOT).endsWith("/music/directo-mp3");
    }

    private static boolean isAudioFile(@Nullable String name) {
        if (name == null) return false;
        String lower = name.toLowerCase(Locale.US);
        for (String ext : AUDIO_EXTENSIONS) {
            if (lower.endsWith(ext)) return true;
        }
        return false;
    }
}
