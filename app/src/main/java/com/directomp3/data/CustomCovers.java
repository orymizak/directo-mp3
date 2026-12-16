package com.directomp3.data;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.directomp3.model.Song;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * Carátulas elegidas por el usuario (playlists y canciones locales). La imagen se copia,
 * reducida, a {@code files/custom_covers/}; cada clave apunta a su archivo. El nombre lleva la hora:
 * al cambiarla, la URI cambia y las cachés de miniaturas no muestran la anterior.
 */
public final class CustomCovers {
    private static final String PREFS = "custom_covers";
    private static final int MAX_SIDE = 640;

    private CustomCovers() { }

    @NonNull
    public static String playlistKey(@NonNull String playlistId) {
        return "playlist:" + playlistId;
    }

    @NonNull
    public static String songKey(@NonNull Song song) {
        return "song:" + song.favoriteKey();
    }

    private static SharedPreferences prefs(@NonNull Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** URI file:// de la carátula propia, o null si no hay (o si el archivo ya no existe). */
    @Nullable
    public static String get(@NonNull Context c, @NonNull String key) {
        String path = prefs(c).getString(key, null);
        if (path == null) return null;
        File f = new File(path);
        return f.isFile() ? Uri.fromFile(f).toString() : null;
    }

    public static boolean has(@NonNull Context c, @NonNull String key) {
        return get(c, key) != null;
    }

    /** Carátula de una canción: la propia, si hay; si no, la conocida o la del archivo local. */
    @Nullable
    public static String songArt(@NonNull Context c, @NonNull Song song) {
        String custom = get(c, songKey(song));
        if (custom != null) return custom;
        String art = song.artworkUrl;
        if (art == null && !song.isOnline() && "content".equals(song.uri.getScheme())) {
            art = song.uri.toString();
        }
        return art;
    }

    /** Copia y reduce la imagen. Bloqueante: llamar fuera del hilo principal. */
    public static boolean set(@NonNull Context c, @NonNull String key, @NonNull Uri source) {
        Context app = c.getApplicationContext();
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream in = app.getContentResolver().openInputStream(source)) {
                if (in == null) return false;
                BitmapFactory.decodeStream(in, null, bounds);
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false;
            int sample = 1;
            while (Math.max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2;
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            Bitmap bmp;
            try (InputStream in = app.getContentResolver().openInputStream(source)) {
                if (in == null) return false;
                bmp = BitmapFactory.decodeStream(in, null, opts);
            }
            if (bmp == null) return false;
            int side = Math.max(bmp.getWidth(), bmp.getHeight());
            if (side > MAX_SIDE) {
                float k = MAX_SIDE / (float) side;
                Bitmap scaled = Bitmap.createScaledBitmap(bmp,
                        Math.max(1, Math.round(bmp.getWidth() * k)),
                        Math.max(1, Math.round(bmp.getHeight() * k)), true);
                if (scaled != bmp) bmp.recycle();
                bmp = scaled;
            }
            File dir = new File(app.getFilesDir(), "custom_covers");
            if (!dir.isDirectory() && !dir.mkdirs()) return false;
            File out = new File(dir, Integer.toHexString(key.hashCode()) + "-"
                    + System.currentTimeMillis() + ".jpg");
            try (FileOutputStream fos = new FileOutputStream(out)) {
                bmp.compress(Bitmap.CompressFormat.JPEG, 88, fos);
            } finally {
                bmp.recycle();
            }
            deleteFile(app, key);
            prefs(app).edit().putString(key, out.getAbsolutePath()).apply();
            return true;
        } catch (Exception | OutOfMemoryError e) {
            return false;
        }
    }

    public static void remove(@NonNull Context c, @NonNull String key) {
        deleteFile(c, key);
        prefs(c).edit().remove(key).apply();
    }

    private static void deleteFile(@NonNull Context c, @NonNull String key) {
        String old = prefs(c).getString(key, null);
        if (old != null) {
            //noinspection ResultOfMethodCallIgnored
            new File(old).delete();
        }
    }
}
