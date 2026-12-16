package com.directomp3;

import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.directomp3.data.FavoritesManager;
import com.directomp3.data.PlaylistManager;
import com.directomp3.model.Song;
import com.directomp3.ui.Notice;
import java.util.ArrayList;
import java.util.List;

/**
 * Extraído de {@link MainActivity} (refactorización 15-12-2026): Selección múltiple.
 * Accede a la actividad mediante {@code host}.
 */
final class SelectionMode {

    final MainActivity host;

    SelectionMode(MainActivity host) {
        this.host = host;
    }


    /**
     * Acciones de reproducción comunes a toda selección múltiple: reproducir ahora (sustituye lo
     * que suena), a continuación, a la cola, a una playlist (elegir o crear) y descargar (online).
     */
    void addCommonMultiActions(@NonNull List<MainActivity.MultiAction> actions, @NonNull List<Song> songs) {
        actions.add(new MainActivity.MultiAction(host.getString(R.string.menu_play_now), picked -> {
            if (host.playerController == null || picked.isEmpty()) return;
            Song first = picked.get(0);
            host.historyPlayback.playSequence(picked, 0);
            final String key = first.favoriteKey();
            host.playerScreen.showPlayerDialog();
            host.playerScreen.setPlayerPending(s -> key.equals(s.favoriteKey()), first);
        }));
        actions.add(new MainActivity.MultiAction(host.getString(R.string.menu_play_next), picked -> {
            if (host.playerController == null) return;
            // Al revés: cada una entra justo después de la actual, así quedan en su orden.
            for (int i = picked.size() - 1; i >= 0; i--) {
                Song s = picked.get(i);
                if (s.isOnline()) host.menus.playNextTrack(host.sectionNav.trackOf(s));
                else host.playerController.playNext(s);
            }
            Notice.makeText(host, R.string.toast_play_next, Toast.LENGTH_SHORT).show();
        }));
        actions.add(new MainActivity.MultiAction(host.getString(R.string.menu_add_queue), picked -> {
            if (host.playerController == null) return;
            for (Song s : picked) {
                if (s.isOnline()) host.menus.queueTrack(host.sectionNav.trackOf(s));
                else host.playerController.addToQueue(s);
            }
            Notice.makeText(host, R.string.toast_added_queue, Toast.LENGTH_SHORT).show();
        }));
        actions.add(new MainActivity.MultiAction(host.getString(R.string.menu_add_playlist), picked -> {
            List<FavoritesManager.Entry> entries = new ArrayList<>();
            for (Song s : picked) entries.add(SectionNav.entryOf(s));
            host.sectionNav.addEntriesToPlaylist(entries);
        }));
        boolean anyOnline = false;
        for (Song s : songs) if (s.isOnline()) { anyOnline = true; break; }
        if (anyOnline && host.downloadsAvailable()) {
            actions.add(new MainActivity.MultiAction(host.getString(R.string.menu_download), picked -> {
                for (Song s : picked) {
                    if (s.isOnline() && !DownloadsController.isDownloaded(s.title, s.artist)) host.downloads.downloadOnlineTrack(host.sectionNav.trackOf(s));
                }
            }));
        }
    }

    /** Canciones de "Directo MP3" (dentro de la carpeta): reproducir, playlist, favoritos, borrar. */
    void showAppFolderSelect(@NonNull List<Song> songs, @NonNull String name, @Nullable Song first) {
        List<MainActivity.MultiAction> actions = new ArrayList<>();
        addCommonMultiActions(actions, songs);
        actions.add(new MainActivity.MultiAction(host.getString(R.string.menu_add_favorites), picked -> {
            int n = 0;
            for (Song s : picked) if (host.favoritesManager.add(s)) n++;
            host.sectionNav.updateNavCounts();
            Notice.makeText(host, host.getString(R.string.select_favorited, n), Toast.LENGTH_SHORT).show();
        }));
        actions.add(new MainActivity.MultiAction(host.getString(R.string.menu_delete), this::deleteSongs));
        showMultiSelect(name, songs, first, actions);
    }

    /** Canciones de una playlist: quitarlas o añadirlas a la cola. */
    void showPlaylistSelect(@NonNull String playlistId, @Nullable Song first) {
        PlaylistManager.Playlist p = host.playlistManager.get(playlistId);
        if (p == null) return;
        List<Song> songs = new ArrayList<>(host.shownSongs);
        List<MainActivity.MultiAction> actions = new ArrayList<>();
        addCommonMultiActions(actions, songs);
        actions.add(new MainActivity.MultiAction(host.getString(R.string.menu_remove_playlist), picked -> {
            for (Song s : picked) host.playlistManager.remove(playlistId, s.favoriteKey());
            Notice.makeText(host, host.getString(R.string.select_removed, picked.size()), Toast.LENGTH_SHORT).show();
            if (host.mode == MainActivity.MODE_PLAYLISTS && playlistId.equals(host.openPlaylistId)) host.openPlaylist(playlistId, false);
        }));
        showMultiSelect(p.name, songs, first, actions);
    }

    /** Borra varias canciones de la carpeta de la app (una confirmación para todas). */
    void deleteSongs(@NonNull List<Song> picked) {
        com.directomp3.ui.Modals.confirm(host, host.getString(R.string.delete_song_title),
                host.getString(R.string.select_delete_message, picked.size()), host.getString(R.string.delete_confirm),
                () -> {
                    int deleted = 0;
                    Song playing = host.playerController == null ? null : host.playerController.getCurrentSong();
                    for (Song song : picked) {
                        if (!host.menus.deleteSongFile(song)) continue;
                        deleted++;
                        if (playing != null && !playing.isOnline() && playing.uri.equals(song.uri)) {
                            host.autoplayList = null;
                            host.historyPlayback.cancelSequence();
                            host.playerController.stopAndClear();
                            host.sessionStore.clear();
                            playing = null;
                        }
                        host.allSongs.remove(song);
                    }
                    Notice.makeText(host, deleted == picked.size()
                            ? host.getString(R.string.select_deleted, deleted)
                            : host.getString(R.string.delete_failed), Toast.LENGTH_SHORT).show();
                    host.sectionSearch.rerenderSection();
                    host.startScan();
                });
    }

    /**
     * Modal con casillas (mismas filas que "Añadir canciones"): arriba el total y Todas/Ninguna;
     * abajo, una acción por botón. {@code first} llega ya marcada (la fila del menú ⋮).
     */
    void showMultiSelect(@NonNull String name, @NonNull List<Song> songs, @Nullable Song first,
                                 @NonNull List<MainActivity.MultiAction> actions) {
        if (songs.isEmpty()) return;
        final List<FavoritesManager.Entry> items = new ArrayList<>(songs.size());
        final java.util.Map<String, Song> byKey = new java.util.HashMap<>();
        for (Song s : songs) {
            FavoritesManager.Entry e = SectionNav.entryOf(s);
            if (byKey.containsKey(e.key)) continue;
            items.add(e);
            byKey.put(e.key, s);
        }
        final java.util.LinkedHashMap<String, FavoritesManager.Entry> checked = new java.util.LinkedHashMap<>();
        if (first != null && byKey.containsKey(first.favoriteKey())) {
            checked.put(first.favoriteKey(), SectionNav.entryOf(first));
        }
        float d = host.getResources().getDisplayMetrics().density;
        com.directomp3.ui.Modals.Frame frame = com.directomp3.ui.Modals.custom(host,
                host.getString(R.string.select_title, name));
        LinearLayout root = frame.body();
        LinearLayout head = new LinearLayout(host);
        head.setGravity(android.view.Gravity.CENTER_VERTICAL);
        TextView total = frame.text("", 15, R.color.accent);
        head.addView(total, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button all = new Button(new androidx.appcompat.view.ContextThemeWrapper(host, R.style.Widget_Directo_Button), null, 0);
        all.setAllCaps(false);
        head.addView(all);
        root.addView(head);

        ListView list = new ListView(host);
        list.setDivider(null);
        list.setDividerHeight((int) (3 * d));
        list.setItemsCanFocus(true);
        int listH = Math.min((int) (360 * d), Math.round(host.getResources().getDisplayMetrics().heightPixels * 0.55f));
        LinearLayout.LayoutParams listLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, listH);
        listLp.topMargin = (int) (8 * d);
        root.addView(list, listLp);

        Runnable updateCount = () -> {
            total.setText(host.getString(R.string.select_count, checked.size(), items.size()));
            all.setText(checked.size() == items.size() ? R.string.select_none : R.string.select_all);
        };
        MainActivity.PickerRows adapter = host.new PickerRows(list, items, checked, null, 0);
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, v, position, id) -> {
            if (position < 0 || position >= items.size()) return;
            FavoritesManager.Entry e = items.get(position);
            if (checked.remove(e.key) == null) checked.put(e.key, e);
            v.setActivated(checked.containsKey(e.key));
            updateCount.run();
        });
        all.setOnClickListener(v -> {
            if (checked.size() == items.size()) checked.clear();
            else for (FavoritesManager.Entry e : items) checked.put(e.key, e);
            adapter.notifyDataSetChanged();
            updateCount.run();
        });
        updateCount.run();

        // Una sola entrada a las acciones (no caben varios botones en la barra del modal).
        Button act = frame.addStart(host.getString(R.string.select_actions));
        act.setOnClickListener(v -> {
            if (checked.isEmpty()) {
                Notice.makeText(host, R.string.select_need_one, Toast.LENGTH_SHORT).show();
                return;
            }
            List<Song> picked = new ArrayList<>();
            for (FavoritesManager.Entry e : items) {
                if (checked.containsKey(e.key)) picked.add(byKey.get(e.key));
            }
            List<String> labels = new ArrayList<>();
            for (MainActivity.MultiAction a : actions) labels.add(a.label);
            com.directomp3.ui.Modals.list(host, host.getString(R.string.select_count, picked.size(), items.size()))
                    .items(labels)
                    .onPick(which -> {
                        frame.dismiss();
                        actions.get(which).run.accept(picked);
                    })
                    .show();
        });
        Button cancel = frame.addEnd(host.getString(R.string.cancel));
        cancel.setOnClickListener(v -> frame.dismiss());
        frame.show(620);
        int start = 0;
        if (first != null) {
            for (int i = 0; i < items.size(); i++) if (items.get(i).key.equals(first.favoriteKey())) { start = i; break; }
        }
        final int focusAt = start;
        list.setSelection(focusAt);
        list.post(() -> {
            View row = list.getChildAt(focusAt - list.getFirstVisiblePosition());
            if (row != null) row.requestFocus();
        });
    }
}
