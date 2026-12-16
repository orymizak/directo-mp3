package com.directomp3;

import android.content.ActivityNotFoundException;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.directomp3.data.FavoritesManager;
import com.directomp3.data.PlaylistManager;
import com.directomp3.model.Song;
import com.directomp3.ui.Notice;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Extraído de {@link MainActivity} (refactorización 15-12-2026): Reordenar.
 * Accede a la actividad mediante {@code host}.
 */
final class ReorderMode {

    final MainActivity host;

    ReorderMode(MainActivity host) {
        this.host = host;
    }


    // ---- Reordenar ----

    void showFavoritesReorder(@Nullable String focusKey) {
        List<FavoritesManager.Entry> entries = host.favoritesManager.getEntries();
        List<String> keys = new ArrayList<>();
        List<String[]> rows = new ArrayList<>();
        for (FavoritesManager.Entry e : entries) {
            keys.add(e.key);
            rows.add(Song.splitLocal(e.title, e.artist));
        }
        showReorder(host.getString(R.string.favorites), keys, rows, focusKey, order -> {
            host.favoritesManager.setOrder(order);
            if (host.mode == MainActivity.MODE_FAVORITES) host.sectionSearch.rerenderSection();
        });
    }

    void showPlaylistReorder(@NonNull String playlistId, @Nullable String focusKey) {
        PlaylistManager.Playlist p = host.playlistManager.get(playlistId);
        if (p == null) return;
        List<String> keys = new ArrayList<>();
        List<String[]> rows = new ArrayList<>();
        final java.util.Map<String, FavoritesManager.Entry> byKey = new java.util.HashMap<>();
        for (FavoritesManager.Entry e : p.entries) {
            if (byKey.containsKey(e.key)) continue;
            byKey.put(e.key, e);
            keys.add(e.key);
            rows.add(Song.splitLocal(e.title, e.artist));
        }
        showReorder(p.name, keys, rows, focusKey, order -> {
            List<FavoritesManager.Entry> out = new ArrayList<>();
            for (String k : order) out.add(byKey.get(k));
            host.playlistManager.setEntries(playlistId, out);
            if (host.mode == MainActivity.MODE_PLAYLISTS && playlistId.equals(host.openPlaylistId)) host.openPlaylist(playlistId, false);
        });
    }

    void showPlaylistsReorder(@Nullable String focusId) {
        List<String> ids = new ArrayList<>();
        List<String[]> rows = new ArrayList<>();
        for (PlaylistManager.Playlist p : host.playlistManager.getAll()) {
            ids.add(p.id);
            rows.add(new String[]{p.name, host.sectionNav.countLabel(p.entries.size(), R.string.count_one_song, R.string.playlist_songs_count)});
        }
        showReorder(host.getString(R.string.playlists), ids, rows, focusId, order -> {
            host.playlistManager.setOrder(order);
            if (host.mode == MainActivity.MODE_PLAYLISTS && host.openPlaylistId == null) host.showPlaylists();
        });
    }

    /**
     * Modal para reordenar: con el mando, OK toma la fila y ▲ ▼ la mueven (OK la suelta); en
     * pantalla táctil, mantener pulsado y arrastrar. Guardar entrega las claves en el orden nuevo.
     */
    void showReorder(@NonNull String name, @NonNull List<String> keys, @NonNull List<String[]> rows,
                             @Nullable String focusKey, @NonNull Consumer<List<String>> onSave) {
        if (keys.size() < 2) return;
        final List<String> order = new ArrayList<>(keys);
        final java.util.Map<String, String[]> text = new java.util.HashMap<>();
        for (int i = 0; i < keys.size(); i++) text.put(keys.get(i), rows.get(i));
        final String[] lifted = {null};
        float d = host.getResources().getDisplayMetrics().density;
        com.directomp3.ui.Modals.Frame frame = com.directomp3.ui.Modals.custom(host,
                host.getString(R.string.reorder_title, name));
        LinearLayout root = frame.body();
        boolean tv = com.directomp3.ui.DeviceMode.isTv(host);
        TextView help = frame.text(host.getString(tv ? R.string.reorder_help_tv : R.string.reorder_help_touch), 13, R.color.text2);
        root.addView(help);
        RecyclerView list = new RecyclerView(host);
        list.setLayoutManager(new androidx.recyclerview.widget.LinearLayoutManager(host));
        list.setItemAnimator(new androidx.recyclerview.widget.DefaultItemAnimator());
        int listH = Math.min((int) (380 * d), Math.round(host.getResources().getDisplayMetrics().heightPixels * 0.55f));
        LinearLayout.LayoutParams listLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, listH);
        listLp.topMargin = (int) (8 * d);
        root.addView(list, listLp);
        final int gap = (int) (3 * d);

        final RecyclerView.Adapter<RecyclerView.ViewHolder>[] holder = new RecyclerView.Adapter[1];
        RecyclerView.Adapter<RecyclerView.ViewHolder> adapter = new RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            @NonNull
            @Override
            public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
                View v = LayoutInflater.from(host).inflate(R.layout.item_picker_row, parent, false);
                RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.bottomMargin = gap;
                v.setLayoutParams(lp);
                ImageView handle = v.findViewById(R.id.row_check);
                handle.setImageResource(R.drawable.ic_reorder_handle);
                handle.setBackground(null);
                return new RecyclerView.ViewHolder(v) { };
            }

            @Override
            public void onBindViewHolder(@NonNull RecyclerView.ViewHolder h, int position) {
                View v = h.itemView;
                String key = order.get(position);
                String[] t = text.get(key);
                // Número de su posición original: sirve de referencia mientras se mueve.
                ((TextView) v.findViewById(R.id.row_index)).setText(String.valueOf(keys.indexOf(key) + 1));
                TextView title = v.findViewById(R.id.row_text);
                TextView sub = v.findViewById(R.id.row_subtext);
                title.setText(t != null ? t[0] : key);
                boolean hasSub = t != null && t.length > 1 && t[1] != null && !t[1].isEmpty();
                sub.setText(hasSub ? t[1] : "");
                sub.setVisibility(hasSub ? View.VISIBLE : View.GONE);
                v.setActivated(key.equals(lifted[0]));
                v.setOnClickListener(x -> {
                    if (x.isInTouchMode()) return; // táctil: se arrastra
                    int pos = h.getBindingAdapterPosition();
                    if (pos < 0) return;
                    String k = order.get(pos);
                    lifted[0] = k.equals(lifted[0]) ? null : k;
                    x.setActivated(k.equals(lifted[0]));
                });
                v.setOnKeyListener((x, code, ev) -> {
                    if (lifted[0] == null || !lifted[0].equals(order.get(Math.max(0, h.getBindingAdapterPosition())))) return false;
                    if (code != KeyEvent.KEYCODE_DPAD_UP && code != KeyEvent.KEYCODE_DPAD_DOWN) return false;
                    if (ev.getAction() != KeyEvent.ACTION_DOWN) return true;
                    int from = h.getBindingAdapterPosition();
                    int to = from + (code == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1);
                    if (from < 0 || to < 0 || to >= order.size()) return true;
                    Collections.swap(order, from, to);
                    holder[0].notifyItemMoved(from, to);
                    list.scrollToPosition(to);
                    return true;
                });
            }

            @Override
            public int getItemCount() { return order.size(); }
        };
        holder[0] = adapter;
        list.setAdapter(adapter);
        new androidx.recyclerview.widget.ItemTouchHelper(
                new androidx.recyclerview.widget.ItemTouchHelper.SimpleCallback(
                        androidx.recyclerview.widget.ItemTouchHelper.UP | androidx.recyclerview.widget.ItemTouchHelper.DOWN, 0) {
                    @Override
                    public boolean onMove(@NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder a,
                                          @NonNull RecyclerView.ViewHolder b) {
                        int from = a.getBindingAdapterPosition();
                        int to = b.getBindingAdapterPosition();
                        if (from < 0 || to < 0) return false;
                        order.add(to, order.remove(from));
                        adapter.notifyItemMoved(from, to);
                        return true;
                    }

                    @Override
                    public void onSwiped(@NonNull RecyclerView.ViewHolder vh, int direction) { }

                    @Override
                    public void onSelectedChanged(@Nullable RecyclerView.ViewHolder vh, int state) {
                        super.onSelectedChanged(vh, state);
                        if (vh != null) vh.itemView.setActivated(true);
                    }

                    @Override
                    public void clearView(@NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder vh) {
                        super.clearView(rv, vh);
                        vh.itemView.setActivated(false);
                    }
                }).attachToRecyclerView(list);

        Button save = frame.addStart(host.getString(R.string.picker_save));
        Button cancel = frame.addEnd(host.getString(R.string.cancel));
        save.setOnClickListener(v -> {
            frame.dismiss();
            onSave.accept(new ArrayList<>(order));
            Notice.makeText(host, R.string.reorder_saved, Toast.LENGTH_SHORT).show();
        });
        cancel.setOnClickListener(v -> frame.dismiss());
        frame.cancelOnTouchOutside(false);
        frame.show(560);
        int start = focusKey == null ? 0 : Math.max(0, order.indexOf(focusKey));
        list.scrollToPosition(start);
        list.post(() -> {
            RecyclerView.ViewHolder vh = list.findViewHolderForAdapterPosition(start);
            if (vh != null) vh.itemView.requestFocus();
        });
    }

    void promptPlaylistName(@Nullable String current, @NonNull MainActivity.NameCallback cb) {
        com.directomp3.ui.Modals.input(host,
                host.getString(current == null ? R.string.playlist_new : R.string.playlist_rename),
                current, host.getString(R.string.playlist_name_hint),
                host.getString(current == null ? R.string.playlist_create : R.string.playlist_rename),
                current == null ? nextPlaylistName() : null,
                cb::onName);
    }

    /** "Playlist N": el primer número libre a partir del total de playlists + 1. */
    @NonNull
    String nextPlaylistName() {
        java.util.Set<String> names = new java.util.HashSet<>();
        for (PlaylistManager.Playlist p : host.playlistManager.getAll()) names.add(p.name.trim().toLowerCase(Locale.ROOT));
        int n = names.size() + 1;
        while (names.contains(host.getString(R.string.playlist_default_name, n).toLowerCase(Locale.ROOT))) n++;
        return host.getString(R.string.playlist_default_name, n);
    }

    void showPlaylistMenu(@NonNull PlaylistManager.Playlist p) {
        List<String> items = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        items.add(host.getString(R.string.playlist_rename));
        actions.add(() -> promptPlaylistName(p.name, name -> {
            host.playlistManager.rename(p.id, name);
            host.showPlaylists();
        }));
        addCustomCoverOptions(items, actions, com.directomp3.data.CustomCovers.playlistKey(p.id));
        if (host.playlistManager.getAll().size() > 1) {
            items.add(host.getString(R.string.menu_reorder_playlists));
            actions.add(() -> showPlaylistsReorder(p.id));
        }
        items.add(host.getString(R.string.playlist_delete));
        actions.add(() -> com.directomp3.ui.Modals.confirm(host, host.getString(R.string.playlist_delete),
                host.getString(R.string.playlist_delete_confirm, p.name), host.getString(R.string.delete_confirm),
                () -> {
                    host.playlistManager.delete(p.id);
                    com.directomp3.data.CustomCovers.remove(host,
                            com.directomp3.data.CustomCovers.playlistKey(p.id));
                    host.showPlaylists();
                    if (host.playlistsButton != null) host.playlistsButton.requestFocus();
                }));
        com.directomp3.ui.Modals.options(host, p.name, items, which -> actions.get(which).run());
    }

    /** "Añadir/Quitar carátula personalizada" (playlists y canciones locales). */
    void addCustomCoverOptions(@NonNull List<String> labels, @NonNull List<Runnable> actions,
                                       @NonNull String key) {
        labels.add(host.getString(R.string.cover_custom_add));
        actions.add(() -> {
            host.pendingCoverKey = key;
            try {
                host.coverPickerLauncher.launch("image/*");
            } catch (android.content.ActivityNotFoundException e) {
                host.pendingCoverKey = null;
                host.showError(host.getString(R.string.cover_custom_error));
            }
        });
        if (com.directomp3.data.CustomCovers.has(host, key)) {
            labels.add(host.getString(R.string.cover_custom_remove));
            actions.add(() -> {
                com.directomp3.data.CustomCovers.remove(host, key);
                onCustomCoverChanged();
            });
        }
    }

    /** Repinta la sección y fuerza a recargar la carátula del reproductor. */
    void onCustomCoverChanged() {
        host.lastNowPlayingArtKey = "__init__";
        // En sitio: conserva el desplazamiento y el foco de la lista.
        if (host.listView != null && host.listView.getAdapter() != null) host.listView.getAdapter().notifyDataSetChanged();
    }

    /** Elige (o crea) una playlist y añade la entrada. "Nueva playlist" va abajo a la izquierda. */
    void addToPlaylist(@NonNull FavoritesManager.Entry entry) {
        List<PlaylistManager.Playlist> all = host.playlistManager.getAll();
        List<String> labels = new ArrayList<>();
        for (PlaylistManager.Playlist p : all) labels.add(p.name);
        com.directomp3.ui.Modals.list(host, host.getString(R.string.playlist_choose))
                .items(labels)
                .empty(host.getString(R.string.playlist_none_yet))
                .startAction("＋ " + host.getString(R.string.playlist_new), () ->
                        promptPlaylistName(null, name -> {
                            PlaylistManager.Playlist created = host.playlistManager.create(name);
                            host.playlistManager.add(created.id, entry);
                            host.playlistManager.setLastUsed(created.id);
                            Notice.makeText(host, host.getString(R.string.playlist_added, created.name),
                                    Toast.LENGTH_SHORT).show();
                            if (host.mode == MainActivity.MODE_PLAYLISTS) host.sectionSearch.rerenderSection();
                        }))
                .onPick(which -> addToKnownPlaylist(all.get(which), entry))
                .show();
    }

    /** Añade a una playlist concreta y la recuerda como "última" para el acceso rápido. */
    void addToKnownPlaylist(@NonNull PlaylistManager.Playlist p, @NonNull FavoritesManager.Entry entry) {
        boolean added = host.playlistManager.add(p.id, entry);
        host.playlistManager.setLastUsed(p.id);
        Notice.makeText(host, host.getString(added ? R.string.playlist_added : R.string.playlist_already,
                p.name), Toast.LENGTH_SHORT).show();
        if (host.mode == MainActivity.MODE_PLAYLISTS) host.sectionSearch.rerenderSection();
    }

    /** Opción rápida "Añadir a «X»" (la última playlist usada), antes de "Añadir a playlist". */
    void addLastPlaylistOption(@NonNull List<String> labels, @NonNull List<Runnable> actions,
                                       @NonNull FavoritesManager.Entry entry) {
        PlaylistManager.Playlist last = host.playlistManager.getLastUsed();
        if (last == null) return;
        if (host.mode == MainActivity.MODE_PLAYLISTS && last.id.equals(host.openPlaylistId)) return;
        labels.add(host.getString(R.string.menu_add_to_last, last.name));
        actions.add(() -> addToKnownPlaylist(last, entry));
    }
}
