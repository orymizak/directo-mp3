package com.directomp3;

import android.net.Uri;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.directomp3.library.LibraryScanner;
import com.directomp3.model.LibraryFolder;
import com.directomp3.model.Song;
import com.directomp3.online.OnlineTrack;
import com.directomp3.ui.Notice;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.RejectedExecutionException;

/**
 * Extraído de {@link MainActivity} (refactorización 15-12-2026): Menús contextuales, Eliminación.
 * Accede a la actividad mediante {@code host}.
 */
final class ContextMenus {

    final MainActivity host;

    ContextMenus(MainActivity host) {
        this.host = host;
    }


    // ---- Menús contextuales (OK mantenido o botón ⋮) ----

    void playNextSong(@NonNull Song song) {
        if (song.isOnline()) { playNextTrack(host.sectionNav.trackOf(song)); return; }
        host.playerController.playNext(song);
        Notice.makeText(host, R.string.toast_play_next, Toast.LENGTH_SHORT).show();
    }

    void playNextTrack(@NonNull OnlineTrack track) {
        host.onlineSearch.extractThen(track, s -> {
            host.playerController.playNext(s);
            Notice.makeText(host, R.string.toast_play_next, Toast.LENGTH_SHORT).show();
        });
    }

    void queueTrack(@NonNull OnlineTrack track) {
        host.onlineSearch.extractThen(track, s -> {
            host.playerController.addToQueue(s);
            Notice.makeText(host, R.string.toast_added_queue, Toast.LENGTH_SHORT).show();
        });
    }

    void showSongMenu(@NonNull Song song) {
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        labels.add(host.getString(R.string.menu_play_next));
        actions.add(() -> playNextSong(song));
        labels.add(host.getString(R.string.menu_add_queue));
        actions.add(() -> host.playerScreen.queueSong(song));
        host.reorder.addLastPlaylistOption(labels, actions, SectionNav.entryOf(song));
        labels.add(host.getString(R.string.menu_add_playlist));
        actions.add(() -> host.reorder.addToPlaylist(SectionNav.entryOf(song)));
        if (!song.isOnline()) {
            host.reorder.addCustomCoverOptions(labels, actions, com.directomp3.data.CustomCovers.songKey(song));
        }
        if (host.mode == MainActivity.MODE_PLAYLISTS && host.openPlaylistId != null) {
            final String pid = host.openPlaylistId;
            labels.add(host.getString(R.string.menu_remove_playlist));
            actions.add(() -> {
                host.playlistManager.remove(pid, song.favoriteKey());
                host.openPlaylist(pid, false);
            });
            labels.add(host.getString(R.string.menu_select_many));
            actions.add(() -> host.selection.showPlaylistSelect(pid, song));
            labels.add(host.getString(R.string.menu_reorder));
            actions.add(() -> host.reorder.showPlaylistReorder(pid, song.favoriteKey()));
        }
        if (host.mode == MainActivity.MODE_FAVORITES && host.favoritesManager.isFavorite(song)) {
            labels.add(host.getString(R.string.menu_remove_favorite));
            actions.add(() -> {
                host.favoritesManager.remove(song.favoriteKey());
                host.sectionNav.updateNavCounts();
                host.sectionSearch.rerenderSection();
            });
            labels.add(host.getString(R.string.menu_reorder));
            actions.add(() -> host.reorder.showFavoritesReorder(song.favoriteKey()));
        }
        if (host.mode == MainActivity.MODE_SONGS && LibraryFolder.ID_APP.equals(host.openFolderId)) {
            labels.add(host.getString(R.string.menu_select_many));
            actions.add(() -> host.selection.showAppFolderSelect(new ArrayList<>(host.shownSongs), host.getString(R.string.app_name), song));
        }
        if (song.isOnline()) {
            if (host.appSettings.isOnlineSearchEnabled()) {
                labels.add(host.getString(R.string.menu_other_provider));
                actions.add(() -> chooseOtherProvider(host.sectionNav.trackOf(song)));
            }
            if (host.downloadsAvailable()) {
                labels.add(host.getString(R.string.menu_download));
                actions.add(() -> host.downloads.downloadOnlineTrack(host.sectionNav.trackOf(song)));
            }
        } else if (isAppDownloadSong(song)) {
            labels.add(host.getString(R.string.menu_delete));
            actions.add(() -> deleteSong(song));
        }
        showMenu(song.displayTitle(), labels, actions);
    }

    void showOnlineMenu(@NonNull OnlineTrack track) {
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        labels.add(host.getString(R.string.menu_play_next));
        actions.add(() -> playNextTrack(track));
        labels.add(host.getString(R.string.menu_add_queue));
        actions.add(() -> queueTrack(track));
        host.reorder.addLastPlaylistOption(labels, actions, SectionNav.entryOf(track));
        labels.add(host.getString(R.string.menu_add_playlist));
        actions.add(() -> host.reorder.addToPlaylist(SectionNav.entryOf(track)));
        labels.add(host.getString(R.string.menu_other_provider));
        actions.add(() -> chooseOtherProvider(track));
        if (host.downloadsAvailable()) {
            labels.add(host.getString(R.string.menu_download));
            actions.add(() -> host.downloads.downloadOnlineTrack(track));
        }
        showMenu(track.title, labels, actions);
    }

    /** Menú ⋮ abierto (se cierra cuando "Buscar en otro proveedor" abre su propio modal). */
    @Nullable com.directomp3.ui.Modals.Frame openMenu;

    void showMenu(@NonNull String title, @NonNull List<String> labels, @NonNull List<Runnable> actions) {
        List<String> hints = new ArrayList<>();
        for (String l : labels) hints.add(menuHint(l));
        String other = host.getString(R.string.menu_other_provider);
        openMenu = com.directomp3.ui.Modals.list(host, title)
                .items(labels)
                .hints(hints)
                .keepOpen(i -> other.equals(labels.get(i)))
                .onPick(which -> actions.get(which).run())
                .show();
    }

    /** Explicación de cada opción del menú ⋮ (panel lateral). */
    @NonNull
    String menuHint(@NonNull String label) {
        int[][] map = {
                {R.string.menu_play_next, R.string.hint_menu_play_next},
                {R.string.menu_add_queue, R.string.hint_menu_add_queue},
                {R.string.menu_add_playlist, R.string.hint_menu_add_playlist},
                {R.string.menu_remove_playlist, R.string.hint_menu_remove_playlist},
                {R.string.menu_other_provider, R.string.hint_menu_other_provider},
                {R.string.menu_download, R.string.hint_menu_download},
                {R.string.menu_delete, R.string.hint_menu_delete},
                {R.string.menu_remove_favorite, R.string.hint_menu_remove_favorite},
                {R.string.menu_select_many, R.string.hint_menu_select_many},
                {R.string.menu_reorder, R.string.hint_menu_reorder}};
        for (int[] m : map) if (host.getString(m[0]).equals(label)) return host.getString(m[1]);
        return host.getString(R.string.hint_menu_add_last);
    }

    /** Busca la misma canción en los otros proveedores y deja elegir cuál reproducir. */
    void chooseOtherProvider(@NonNull OnlineTrack track) {
        Notice.makeText(host, R.string.other_provider_searching, Toast.LENGTH_SHORT).show();
        String query = new Song(0, track.title, track.artistOrChannel, null, 0, Uri.EMPTY, "online")
                .displayTitle();
        try {
            host.onlineExecutor.execute(() -> {
                List<OnlineTrack> found = host.onlineSearchCoordinator.searchOtherProviders(query, track.providerId, 4);
                host.runOnUiThread(() -> {
                    if (host.isFinishing() || host.isDestroyed()) return;
                    if (found.isEmpty()) {
                        Notice.makeText(host, R.string.other_provider_none, Toast.LENGTH_LONG).show();
                        return;
                    }
                    com.directomp3.ui.Modals.Frame previous = openMenu;
                    List<String> labels = new ArrayList<>();
                    for (int i = 0; i < found.size(); i++) {
                        OnlineTrack t = found.get(i);
                        labels.add(t.providerName + "  ·  " + t.title + " — " + t.artistOrChannel
                                + (t.durationMs > 0 ? "  (" + t.formatDuration() + ")" : ""));
                    }
                    com.directomp3.ui.Modals.options(host, host.getString(R.string.other_provider_title), labels,
                            which -> host.onlineSearch.onOnlineTrackClicked(-1, found.get(which)));
                    if (previous != null) previous.dismiss();
                });
            });
        } catch (RejectedExecutionException ignored) { }
    }

    // ---- Eliminación ----

    void deleteSong(@NonNull Song song) {
        com.directomp3.ui.Modals.confirm(host, host.getString(R.string.delete_song_title),
                host.getString(R.string.delete_song_message, song.displayTitle()), host.getString(R.string.delete_confirm),
                () -> {
                    if (!deleteSongFile(song)) {
                        Notice.makeText(host, R.string.delete_failed, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    Song playing = host.playerController == null ? null : host.playerController.getCurrentSong();
                    if (playing != null && !playing.isOnline() && playing.uri.equals(song.uri)) {
                        host.autoplayList = null;
                        host.historyPlayback.cancelSequence();
                        host.playerController.stopAndClear();
                        host.sessionStore.clear();
                    }
                    host.allSongs.remove(song);
                    host.sectionSearch.rerenderSection();
                    host.startScan();
                });
    }

    /** Solo se permite borrar del dispositivo archivos de la carpeta propia de la app. */
    boolean isAppDownloadSong(@NonNull Song song) {
        if (song.isOnline() || "usb".equals(song.source) || "missing".equals(song.source)) return false;
        if (LibraryScanner.isAppDownloadFolder(song.folderPath)) return true;
        if (song.uri != null && "file".equals(song.uri.getScheme()) && song.uri.getPath() != null) {
            File parent = new File(song.uri.getPath()).getParentFile();
            if (parent != null && LibraryScanner.isAppDownloadFolder(parent.getAbsolutePath())) return true;
        }
        if (song.folderPath == null && song.uri != null) {
            for (Song s : host.allSongs) {
                if (song.uri.equals(s.uri) && LibraryScanner.isAppDownloadFolder(s.folderPath)) return true;
            }
        }
        return false;
    }

    boolean deleteSongFile(@NonNull Song song) {
        if (!isAppDownloadSong(song)) return false;
        try {
            if ("local".equals(song.source) || "history".equals(song.source)) {
                return host.getContentResolver().delete(song.uri, null, null) >= 0;
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }
}
