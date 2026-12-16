package com.directomp3;

import android.text.Editable;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import androidx.annotation.NonNull;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Extraído de {@link MainActivity} (refactorización 15-12-2026): Buscador (uno por sección).
 * Accede a la actividad mediante {@code host}.
 */
final class SectionSearch {

    final MainActivity host;

    SectionSearch(MainActivity host) {
        this.host = host;
    }

    final List<String> displayedSearchHistory = new ArrayList<>();

    // ---- Buscador (uno por sección) ----

    void setupSearchBar() {
        host.onlineSearchSubmit.setOnClickListener(v -> {
            if (!host.isMobileUi && inputText().isEmpty()) {
                host.onlineQueryInput.requestFocus();
                host.onlineQueryInput.startEditing();
                return;
            }
            if (host.scanButton == null && inputText().isEmpty() && !host.searchBarExpanded) host.refreshLibrary();
            else submitSearch();
        });
        host.onlineQueryInput.setOnEditorActionListener((v, actionId, event) -> {
            boolean isSearchAction = actionId == EditorInfo.IME_ACTION_SEARCH
                    || actionId == EditorInfo.IME_ACTION_DONE
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    && event.getAction() == KeyEvent.ACTION_DOWN);
            if (isSearchAction) {
                submitSearch();
                return true;
            }
            return false;
        });
        host.onlineQueryInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override
            public void afterTextChanged(Editable s) {
                updateClearButton();
                updateSearchHistoryForInput();
            }
        });
        host.onlineQueryInput.setOnEditStartListener(() -> {
            if (!host.isMobileUi) {
                if (inputText().isEmpty()) showSearchHistory();
                else updateClearButton();
            }
        });
        host.onlineQueryInput.setOnEditStopListener(() -> {
            if (!host.isMobileUi) updateClearButton();
        });
        host.onlineQueryInput.setOnFocusChangeListener((v, hasFocus) -> {
            // En TV, enfocar el buscador (hint) no abre el historial; se abre al interactuar (OK/clic).
            if (host.isMobileUi && hasFocus && host.topSearchButton == null && inputText().isEmpty()) {
                updateSearchHistoryForInput();
            }
        });
        if (host.searchClearButton != null) host.searchClearButton.setOnClickListener(v -> onSearchClearClick());
    }

    void updateClearButton() {
        String typed = inputText();
        String appliedQuery = host.sectionQuery[host.mode];
        boolean hasText = host.onlineQueryInput.getText() != null && host.onlineQueryInput.getText().length() > 0;
        boolean applied = !appliedQuery.isEmpty();
        if (!host.isMobileUi && host.scanButton != null) {
            boolean searchOpen = host.showingSearchHistory || host.onlineQueryInput.isEditing();
            boolean textModified = !typed.equals(appliedQuery);
            boolean showClear = applied || hasText; // vacío: la X no haría nada útil
            boolean showSubmit = !applied || searchOpen || textModified;
            boolean showScan = !searchOpen && (!applied || !textModified);

            if (host.searchClearButton != null) {
                if (!showClear && host.searchClearButton.hasFocus()) host.onlineQueryInput.requestFocus();
                host.searchClearButton.setVisibility(showClear ? View.VISIBLE : View.GONE);
            }
            if (!showSubmit && host.onlineSearchSubmit.hasFocus()) {
                if (showScan) host.scanButton.requestFocus();
                else host.onlineQueryInput.requestFocus();
            }
            host.onlineSearchSubmit.setVisibility(showSubmit ? View.VISIBLE : View.GONE);
            if (!showScan && host.scanButton.hasFocus()) {
                if (showSubmit) host.onlineSearchSubmit.requestFocus();
                else host.onlineQueryInput.requestFocus();
            }
            host.scanButton.setVisibility(showScan ? View.VISIBLE : View.GONE);
            return;
        }
        if (host.searchClearButton != null) {
            boolean show = host.searchBarExpanded || hasText || applied;
            if (!show && host.searchClearButton.hasFocus()) host.onlineQueryInput.requestFocus();
            host.searchClearButton.setVisibility(show ? View.VISIBLE : View.GONE);
        }
        if (host.scanButton == null) {
            host.onlineSearchSubmit.setImageResource(
                    host.searchBarExpanded || hasText ? R.drawable.ic_search : R.drawable.ic_menu_scan);
            host.onlineSearchSubmit.setContentDescription(host.getString(
                    host.searchBarExpanded || hasText ? R.string.online_search_action : R.string.scan_music));
        }
    }

    void updateSearchHistoryForInput() {
        if (!host.searchBarExpanded && host.mode != MainActivity.MODE_ONLINE && host.topSearchButton != null) return;
        if (!host.isMobileUi && !host.onlineQueryInput.isEditing() && !host.showingSearchHistory) return;
        if (!host.searchBarExpanded && !host.onlineQueryInput.hasFocus() && !host.showingSearchHistory) return;

        // Escribir no cierra el historial de búsquedas: lo filtra. La sección se filtra al buscar.
        if (host.showingSearchHistory || inputText().isEmpty()) showSearchHistory();
    }

    void onSearchClearClick() {
        if (host.onlineQueryInput.getText() != null && host.onlineQueryInput.getText().length() > 0) {
            clearSearch();
            host.onlineQueryInput.requestFocus();
            if (host.searchBarExpanded) host.onlineQueryInput.startEditing();
        } else if (host.searchBarExpanded) {
            host.sectionNav.setSearchBarExpanded(false);
        } else if (host.showingSearchHistory) {
            host.showingSearchHistory = false;
            host.onlineQueryInput.stopEditing();
            rerenderSection();
            updateClearButton();
            if (!host.isMobileUi) host.onlineQueryInput.requestFocus();
        } else if (!host.sectionQuery[host.mode].isEmpty()) {
            clearSearch();
        }
    }

    /** Pone en el campo la búsqueda propia de la sección actual. */
    void loadSectionQuery() {
        String q = host.sectionQuery[host.mode];
        String cur = host.onlineQueryInput.getText() == null ? "" : host.onlineQueryInput.getText().toString();
        if (!cur.equals(q)) host.onlineQueryInput.setText(q);
        host.onlineQueryInput.setHint(host.mode == MainActivity.MODE_ONLINE ? R.string.online_search_hint : R.string.online_search_action);
        updateClearButton();
    }

    @NonNull
    String inputText() {
        return host.onlineQueryInput.getText() != null ? host.onlineQueryInput.getText().toString().trim() : "";
    }

    void submitSearch() {
        host.onlineQueryInput.stopEditing();
        String query = inputText();
        if (host.mode == MainActivity.MODE_ONLINE && (query.isEmpty() || !host.appSettings.isOnlineSearchEnabled())) {
            host.onlineSearch.performOnlineSearch();
            return;
        }
        host.showingSearchHistory = false;
        View currentFocus = host.getCurrentFocus();
        if (host.isMobileUi && host.listView.isInTouchMode()) {
            // Táctil: al buscar, el campo suelta el foco (no queda el borde de acento).
            View root = host.findViewById(R.id.main_root);
            if (root != null) root.requestFocus(); else host.onlineQueryInput.clearFocus();
        } else if (host.isMobileUi && (currentFocus == null || !MainActivity.isInside(currentFocus, host.onlineSearchBar))) {
            host.onlineSearchSubmit.requestFocus();
        }
        if (host.mode == MainActivity.MODE_ONLINE) {
            host.onlineSearch.performOnlineSearch();
        } else {
            host.onlineSearch.performLocalSearch();
        }
    }

    void clearSearch() {
        // Primero la búsqueda aplicada: setText("") puede abrir el historial y la sección
        // quedaba filtrada (y al volver a abrir el buscador reaparecía el texto).
        host.sectionQuery[host.mode] = "";
        if (host.mode == MainActivity.MODE_ONLINE) {
            host.onlineTracks = new ArrayList<>();
            host.onlineSearchCompleted = false;
            host.onlineHasMore = false;
            host.lastOnlineQuery = "";
        }
        if (!host.isMobileUi) {
            host.showingSearchHistory = false;
            host.onlineQueryInput.stopEditing();
        }
        host.onlineQueryInput.setText("");
        if (!host.showingSearchHistory) rerenderSection();
        updateClearButton();
        host.sectionNav.rememberExpandedSearchState();
        if (!host.isMobileUi) host.onlineQueryInput.requestFocus();
    }

    void showSearchHistory() {
        showSearchHistory(inputText());
    }

    /**
     * Online sin resultados: el historial de búsquedas es la vista de reposo (en lugar del texto
     * "Escribe una canción…"). Abrir o cerrar el buscador no la cambia. {@code false} si no hay
     * historial (se deja el texto).
     */
    boolean showOnlineRestingHistory() {
        if (host.listLoading) return false; // buscando: se queda "Buscando…"
        if (host.searchHistory.get(MainActivity.SECTION_KEYS[MainActivity.MODE_ONLINE]).isEmpty()) return false;
        boolean editing = host.searchBarExpanded || host.onlineQueryInput.isEditing();
        showSearchHistory(editing ? inputText() : "");
        return true;
    }

    /** Vista de reposo de Online (historial sin resultados ni búsqueda en curso). */
    boolean isOnlineRestingHistory() {
        return host.mode == MainActivity.MODE_ONLINE && host.showingSearchHistory
                && host.onlineTracks.isEmpty() && !host.onlineSearchCompleted;
    }

    /* DEUDA TÉCNICA (ver docs/DEUDA-TEMA-ONLINE.md):
    /** Tras maquetar las filas (grises), fundirlas al tono de Online a la vez que el fondo. * /
    private void fadeHistoryInAfterLayout() {
        final View list = host.listView;
        list.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                if (list.getViewTreeObserver().isAlive()) list.getViewTreeObserver().removeOnPreDrawListener(this);
                if (host.mode == MainActivity.MODE_ONLINE && host.showingSearchHistory && !host.sectionPeeking) {
                    host.songAdapter.fadeOnlineTiles(true, host.listView);
                }
                return true;
            }
        });
    }
    */

    private void showSearchHistory(@NonNull String filter) {
        displayedSearchHistory.clear();
        List<String> all = host.searchHistory.get(MainActivity.SECTION_KEYS[host.mode]);
        String typed = filter.toLowerCase(Locale.ROOT);
        for (String entry : all) {
            if (typed.isEmpty() || entry.toLowerCase(Locale.ROOT).contains(typed)) {
                displayedSearchHistory.add(entry);
            }
        }
        host.showingSearchHistory = true;
        host.setLoading(false, null);
        /* DEUDA TÉCNICA (ver docs/DEUDA-TEMA-ONLINE.md):
        // Online: el historial entra gris y pasa a su tono con el fondo. Deslizando, al llegar
        // al centro (applySectionColors); si no, tras maquetarse. Si ya se veía (filtrar), igual.
        boolean wantOnline = host.mode == MainActivity.MODE_ONLINE && !host.sectionPeeking;
        boolean alreadyOnline = host.songAdapter.isShowingOnlineHistory()
                && host.listView.getAdapter() == host.songAdapter;
        host.songAdapter.setOnlineTiles(wantOnline && alreadyOnline);
        if (wantOnline && !alreadyOnline) fadeHistoryInAfterLayout();
        */
        host.songAdapter.setSearchHistoryEntries(displayedSearchHistory);
        host.sectionNav.swapAdapter(host.songAdapter);
        host.countText.setText("");
        if (all.isEmpty()) {
            host.sectionNav.parkFocusBeforeHidingList();
            host.listView.setVisibility(View.GONE);
            host.statusText.setVisibility(View.VISIBLE);
            host.statusText.setText(R.string.search_history_empty);
        } else {
            host.statusText.setVisibility(View.GONE);
            host.listView.setVisibility(View.VISIBLE);
        }
        updateClearButton();
    }

    void rerenderSection() {
        updateClearButton();
        switch (host.mode) {
            case MainActivity.MODE_PLAYLISTS:
                if (host.openPlaylistId != null) host.openPlaylist(host.openPlaylistId, false); else host.showPlaylists();
                break;
            case MainActivity.MODE_FAVORITES: host.showFavorites(); break;
            case MainActivity.MODE_HISTORY: host.showHistory(); break;
            case MainActivity.MODE_ONLINE: host.onlineSearch.renderOnlineState(); break;
            default: host.sectionNav.applySongFilter(false); break;
        }
    }
}
