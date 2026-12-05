package com.directomp3.model;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.directomp3.library.LibraryScanner;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Carpeta de música en la biblioteca local/USB.
 * Orden fijo de niveles: carpeta de la app (inmutable) &gt; USB (oculto si vacío) &gt;
 * añadidos (si aplica) &gt; carpetas del usuario en orden alfabético.
 */
public final class LibraryFolder {

    public static final int KIND_APP = 0;
    public static final int KIND_USB = 1;
    public static final int KIND_ADDED = 2;
    public static final int KIND_USER = 3;

    public static final String ID_APP = "app:directo-mp3";

    @NonNull public final String id;
    @NonNull public final String name;
    public final int kind;
    @NonNull public final List<Song> songs;

    public LibraryFolder(@NonNull String id, @NonNull String name, int kind,
                         @NonNull List<Song> songs) {
        this.id = id;
        this.name = name;
        this.kind = kind;
        this.songs = songs;
    }

    @Nullable
    public String firstArtwork() {
        for (Song s : songs) {
            if (s.artworkUrl != null && !s.artworkUrl.isEmpty()) return s.artworkUrl;
        }
        return null;
    }

    /**
     * Agrupa las canciones de la biblioteca en carpetas siguiendo el orden:
     * {@code folder-app > usb > añadidos > contenido del usuario visible}.
     * La carpeta de la app siempre aparece primera (aunque esté vacía) con su nombre inmutable;
     * las carpetas USB solo aparecen si contienen canciones.
     */
    @NonNull
    public static List<LibraryFolder> group(@NonNull List<Song> allSongs,
                                            @NonNull String appFolderName,
                                            @NonNull String usbLabel,
                                            @NonNull String fallbackFolderName) {
        List<Song> appSongs = new ArrayList<>();
        Map<String, List<Song>> usbGroups = new LinkedHashMap<>();
        Map<String, String> usbNames = new LinkedHashMap<>();
        Map<String, List<Song>> userGroups = new LinkedHashMap<>();
        Map<String, String> userNames = new LinkedHashMap<>();

        for (Song s : allSongs) {
            if ("usb".equals(s.source)) {
                String key = s.folderPath != null ? "usb:" + s.folderPath : "usb:root";
                List<Song> bucket = usbGroups.get(key);
                if (bucket == null) {
                    bucket = new ArrayList<>();
                    usbGroups.put(key, bucket);
                    usbNames.put(key, s.folderName != null && !s.folderName.isEmpty()
                            ? s.folderName : usbLabel);
                }
                bucket.add(s);
            } else if (LibraryScanner.isAppDownloadFolder(s.folderPath)
                    || (s.folderPath == null && "directo-mp3".equalsIgnoreCase(s.album))) {
                appSongs.add(s);
            } else {
                String key = s.folderPath != null ? "local:" + s.folderPath : "local:other";
                List<Song> bucket = userGroups.get(key);
                if (bucket == null) {
                    bucket = new ArrayList<>();
                    userGroups.put(key, bucket);
                    String label = s.folderName != null && !s.folderName.isEmpty()
                            ? s.folderName : fallbackFolderName;
                    userNames.put(key, label);
                }
                bucket.add(s);
            }
        }

        Collator collator = Collator.getInstance(Locale.getDefault());
        collator.setStrength(Collator.PRIMARY);

        List<LibraryFolder> usbFolders = new ArrayList<>();
        boolean multipleUsb = usbGroups.size() > 1;
        for (Map.Entry<String, List<Song>> e : usbGroups.entrySet()) {
            String rawName = usbNames.get(e.getKey());
            String displayName;
            if (!multipleUsb) {
                displayName = usbLabel;
            } else if (rawName == null || rawName.isEmpty() || usbLabel.equalsIgnoreCase(rawName)) {
                displayName = usbLabel;
            } else {
                displayName = usbLabel + " · " + rawName;
            }
            usbFolders.add(new LibraryFolder(e.getKey(), displayName, KIND_USB, e.getValue()));
        }
        Collections.sort(usbFolders, (a, b) -> {
            int cmp = collator.compare(a.name, b.name);
            return cmp != 0 ? cmp : a.id.compareToIgnoreCase(b.id);
        });

        List<LibraryFolder> userFolders = new ArrayList<>();
        for (Map.Entry<String, List<Song>> e : userGroups.entrySet()) {
            String label = userNames.get(e.getKey());
            userFolders.add(new LibraryFolder(e.getKey(),
                    label != null ? label : fallbackFolderName, KIND_USER, e.getValue()));
        }
        Collections.sort(userFolders, (a, b) -> {
            int cmp = collator.compare(a.name, b.name);
            return cmp != 0 ? cmp : a.id.compareToIgnoreCase(b.id);
        });

        List<LibraryFolder> result = new ArrayList<>(1 + usbFolders.size() + userFolders.size());
        result.add(new LibraryFolder(ID_APP, appFolderName, KIND_APP, appSongs));
        result.addAll(usbFolders);
        result.addAll(userFolders);
        return result;
    }
}
