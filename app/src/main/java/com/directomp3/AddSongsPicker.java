package com.directomp3;

import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import com.directomp3.data.FavoritesManager;
import com.directomp3.data.HistoryManager;
import com.directomp3.data.PlaylistManager;
import com.directomp3.model.Song;
import com.directomp3.online.OnlineTrack;
import com.directomp3.ui.Notice;
import java.util.ArrayList;
import java.util.List;

/**
 * Extraído de {@link MainActivity} (refactorización 15-12-2026): Selector "Añadir canciones".
 * Accede a la actividad mediante {@code host}.
 */
final class AddSongsPicker {

    final MainActivity host;

    AddSongsPicker(MainActivity host) {
        this.host = host;
    }


    // ---- Selector "Añadir canciones" (playlist) ----

    /**
     * Modal con secciones Canciones / Favoritos / Búsqueda / Historial para marcar rápido.
     * Lo que ya está en la playlist aparece marcado; arriba, el total; "Resumen" muestra
     * qué se añade y qué se quita antes de guardar.
     */
    void showSongPicker(@NonNull String playlistId) {
        PlaylistManager.Playlist playlist = host.playlistManager.get(playlistId);
        if (playlist == null) return;
        final java.util.LinkedHashMap<String, FavoritesManager.Entry> checked = new java.util.LinkedHashMap<>();
        final java.util.Set<String> original = new java.util.HashSet<>();
        for (FavoritesManager.Entry e : playlist.entries) {
            checked.put(e.key, e);
            original.add(e.key);
        }

        // Secciones (pueden repetir canciones: una marca vale para todas). Lo que ya está en la
        // playlist no aparece: aquí solo se añade (se quita desde la playlist, con el menú ⋮).
        List<List<FavoritesManager.Entry>> sections = new ArrayList<>();
        List<FavoritesManager.Entry> songs = new ArrayList<>();
        for (Song s : host.allSongs) songs.add(SectionNav.entryOf(s));
        sections.add(songs);
        sections.add(new ArrayList<>(host.favoritesManager.getEntries()));
        List<FavoritesManager.Entry> search = new ArrayList<>();
        for (OnlineTrack t : host.onlineTracks) search.add(SectionNav.entryOf(t));
        sections.add(search);
        List<FavoritesManager.Entry> hist = new ArrayList<>();
        for (HistoryManager.HistoryEntry h : host.historyManager.getAll()) {
            boolean online = !"local".equals(h.provider)
                    && (h.originalUrl.startsWith("http://") || h.originalUrl.startsWith("https://"));
            if (online) {
                hist.add(new FavoritesManager.Entry(h.originalUrl, h.title, h.artist, h.provider,
                        h.provider, h.artworkUrl, h.durationMs));
            } else {
                Song local = host.sectionNav.findLocalSong(h.uri);
                if (local != null) hist.add(SectionNav.entryOf(local));
            }
        }
        sections.add(hist);
        for (List<FavoritesManager.Entry> sec : sections) sec.removeIf(e -> original.contains(e.key));
        int[] tabLabels = {R.string.picker_tab_songs, R.string.picker_tab_favorites,
                R.string.picker_tab_search, R.string.picker_tab_history};
        int[] tabIcons = {R.drawable.ic_menu_songs, R.drawable.ic_star,
                R.drawable.ic_menu_search, R.drawable.ic_mdi_history};

        float d = host.getResources().getDisplayMetrics().density;
        // Modal estándar: cuerpo + barra inferior (Guardar · Resumen ··· Cancelar).
        com.directomp3.ui.Modals.Frame frame = com.directomp3.ui.Modals.custom(host,
                host.getString(R.string.picker_title, playlist.name));
        LinearLayout root = frame.body();
        TextView total = frame.text("", 15, R.color.accent);
        total.setPadding(0, 0, 0, (int) (10 * d));
        root.addView(total);

        LinearLayout tabs = new LinearLayout(host);
        Button[] tabButtons = new Button[4];
        for (int i = 0; i < 4; i++) {
            Button b = new Button(new androidx.appcompat.view.ContextThemeWrapper(host, R.style.Widget_Directo_Button), null, 0);
            b.setGravity(android.view.Gravity.CENTER);
            b.setId(View.generateViewId());
            // Sección activa: como en el menú lateral (barra de acento a la izquierda).
            b.setBackgroundResource(R.drawable.selector_nav);
            // Ícono de la sección arriba y "marcadas/total" pequeño debajo; el nombre de la
            // sección va en una etiqueta discreta sobre la lista (con texto no cabían 4).
            b.setTextSize(11);
            b.setPadding(0, (int) (5 * d), 0, (int) (3 * d));
            b.setSingleLine(true);
            b.setAllCaps(false);
            b.setContentDescription(host.getString(tabLabels[i]));
            android.graphics.drawable.Drawable icon = ContextCompat.getDrawable(host, tabIcons[i]);
            if (icon != null) {
                icon = icon.mutate();
                int sz = (int) (20 * d);
                icon.setBounds(0, 0, sz, sz);
                b.setCompoundDrawables(null, icon, null, null);
                b.setCompoundDrawablePadding((int) (2 * d));
                b.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(
                        ContextCompat.getColor(host, R.color.text)));
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, (int) (48 * d), 1f);
            if (i > 0) lp.leftMargin = (int) (4 * d);
            tabs.addView(b, lp);
            tabButtons[i] = b;
        }
        tabButtons[3].setNextFocusRightId(tabButtons[3].getId());
        root.addView(tabs);
        TextView sectionLabel = frame.text("", 13, R.color.text2);
        sectionLabel.setPadding(0, (int) (6 * d), 0, 0);
        root.addView(sectionLabel);

        ListView list = new ListView(host);
        list.setDivider(null);
        list.setDividerHeight((int) (3 * d));
        // Filas con foco propio: con itemsCanFocus=false el ListView ignora el OK del D-pad
        // cuando la fila es enfocable (AbsListView.keyPressed) y no había clic.
        list.setItemsCanFocus(true);
        // Alto fijo: el modal no crece ni se encoge al cambiar de sección. Una sección vacía
        // muestra una fila "vacía" (enfocable, con ◀ ▶) en lugar de quitar la lista.
        // A 1080p (540 dp de alto) 320 dp no cabían con el resto y Android aplastaba la barra
        // inferior: la lista ocupa como mucho la mitad del alto de la pantalla.
        int listH = Math.min((int) (320 * d), Math.round(host.getResources().getDisplayMetrics().heightPixels * 0.5f));
        LinearLayout.LayoutParams listLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, listH);
        listLp.topMargin = (int) (4 * d);
        root.addView(list, listLp);

        final int[] current = {-1};
        final java.util.function.IntConsumer[] switchTo = new java.util.function.IntConsumer[1];
        Runnable updateCounts = () -> {
            int added = 0;
            for (String k : checked.keySet()) if (!original.contains(k)) added++;
            total.setText(host.getString(R.string.picker_total, checked.size(), added));
            for (int i = 0; i < 4; i++) {
                int n = 0;
                for (FavoritesManager.Entry e : sections.get(i)) if (checked.containsKey(e.key)) n++;
                tabButtons[i].setText(n + "/" + sections.get(i).size());
            }
        };
        java.util.function.IntConsumer showSection = idx -> {
            if (current[0] == idx) return;
            current[0] = idx;
            for (int i = 0; i < 4; i++) tabButtons[i].setSelected(i == idx);
            sectionLabel.setText(host.getString(tabLabels[idx]));
            List<FavoritesManager.Entry> items = sections.get(idx);
            MainActivity.PickerRows adapter = host.new PickerRows(list, items, checked, switchTo[0], idx);
            list.setAdapter(adapter);
            list.setOnItemClickListener((parent, v, position, id) -> {
                if (position < 0 || position >= items.size()) return; // fila "vacía"
                FavoritesManager.Entry e = items.get(position);
                if (checked.remove(e.key) == null) checked.put(e.key, e);
                // En sitio: la fila conserva el foco.
                v.setActivated(checked.containsKey(e.key));
                updateCounts.run();
                // Los contadores cambian el texto de las pestañas y la lista se vuelve a maquetar:
                // devolver el foco a esta misma fila si se movió.
                list.post(() -> {
                    View row = list.getChildAt(position - list.getFirstVisiblePosition());
                    if (row != null && !row.isFocused()) row.requestFocus();
                });
            });
        };
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            tabButtons[i].setOnFocusChangeListener((v, f) -> { if (f) showSection.accept(idx); });
            tabButtons[i].setOnClickListener(v -> showSection.accept(idx));
        }
        // ◀ ▶ desde una fila: sección anterior/siguiente (sin saltar del primero al último) y
        // directo al primer elemento de la nueva sección (o a su fila "vacía"). Mientras se
        // cambia la lista, el foco espera en el total (sin borde de foco, no se ve): antes pasaba
        // por la pestaña y se veía un salto título → primer elemento.
        switchTo[0] = target -> {
            if (target < 0 || target > 3 || target == current[0]) return;
            total.setFocusable(true);
            total.requestFocus();
            showSection.accept(target);
            list.setSelection(0);
            list.post(() -> {
                View c = list.getChildAt(0);
                if (c != null) c.requestFocus();
                else tabButtons[target].requestFocus();
                total.setFocusable(false);
            });
        };
        updateCounts.run();
        showSection.accept(0);

        Button save = frame.addStart(host.getString(R.string.picker_save));
        Button cancel = frame.addEnd(host.getString(R.string.cancel));
        Runnable commit = () -> {
            frame.dismiss();
            List<FavoritesManager.Entry> out = new ArrayList<>();
            for (FavoritesManager.Entry e : playlist.entries) if (checked.containsKey(e.key)) out.add(e);
            for (FavoritesManager.Entry e : checked.values()) if (!original.contains(e.key)) out.add(e);
            host.playlistManager.setEntries(playlistId, out);
            host.playlistManager.setLastUsed(playlistId);
            Notice.makeText(host, host.getString(R.string.picker_saved, out.size()), Toast.LENGTH_SHORT).show();
            if (host.mode == MainActivity.MODE_PLAYLISTS && playlistId.equals(host.openPlaylistId)) host.openPlaylist(playlistId, false);
        };
        cancel.setOnClickListener(v -> frame.dismiss());
        // Guardar muestra el resumen: Confirmar guarda y cierra ambos; Cancelar vuelve a la lista.
        save.setOnClickListener(v -> {
            StringBuilder sb = new StringBuilder();
            List<String> addedNames = new ArrayList<>();
            for (FavoritesManager.Entry e : checked.values()) if (!original.contains(e.key)) addedNames.add(e.title);
            List<String> removedNames = new ArrayList<>();
            for (FavoritesManager.Entry e : playlist.entries) if (!checked.containsKey(e.key)) removedNames.add(e.title);
            if (!addedNames.isEmpty()) {
                sb.append(host.getString(R.string.picker_summary_title)).append(" (").append(addedNames.size()).append("):\n");
                for (String n : addedNames) sb.append("＋ ").append(n).append('\n');
            }
            if (!removedNames.isEmpty()) {
                if (sb.length() > 0) sb.append('\n');
                sb.append(host.getString(R.string.picker_summary_removed)).append(" (").append(removedNames.size()).append("):\n");
                for (String n : removedNames) sb.append("－ ").append(n).append('\n');
            }
            com.directomp3.ui.Modals.confirm(host, host.getString(R.string.picker_summary),
                    sb.length() == 0 ? host.getString(R.string.picker_summary_none) : sb.toString().trim(),
                    host.getString(R.string.picker_confirm), commit);
        });
        frame.enableBodySwipe(list, delta -> {
            showSection.accept((current[0] + delta + 4) % 4);
            list.setSelection(0);
        });
        frame.show(560);
        frame.focus(tabButtons[0]);
    }
}
