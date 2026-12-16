package com.directomp3;

import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.directomp3.data.DownloadHelper;
import com.directomp3.data.FavoritesManager;
import com.directomp3.data.HistoryManager;
import com.directomp3.data.PlaylistManager;
import com.directomp3.library.UsbStorageHelper;
import com.directomp3.model.LibraryFolder;
import com.directomp3.model.Song;
import com.directomp3.online.OnlineSearchCoordinator;
import com.directomp3.online.OnlineTrack;
import com.directomp3.settings.AppSettings;
import com.directomp3.settings.SettingsActivity;
import com.directomp3.ui.Notice;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;

/**
 * Extraído de {@link MainActivity} (refactorización 15-12-2026): Menú dropdown, Número de elementos en el menú lateral.
 * Accede a la actividad mediante {@code host}.
 */
final class SectionNav {

    final MainActivity host;

    SectionNav(MainActivity host) {
        this.host = host;
    }

    @Nullable int[] searchToolbarVisibility;
    int lastSwipeDirection = 0;
    boolean navPreview = false;
    @Nullable MainActivity.SearchViewState searchViewBeforeExpand;

    // ---- Menú dropdown, vista lista/íconos y carrusel de secciones (móvil) ----

    int dp(float v) {
        return Math.round(v * host.getResources().getDisplayMetrics().density);
    }

    void setupMobileMenu() {
        if (!host.isMobileUi) return;

        if (host.drawerLogo != null) {
            host.drawerLogo.setOnClickListener(v -> {
                if (host.drawerLayout != null) {
                    host.drawerLayout.closeDrawer(
                            androidx.core.view.GravityCompat.START
                    );
                }
            });
        }
        if (host.topLogo != null) {
            host.topLogo.setOnClickListener(v -> {
                if (host.drawerLayout != null) {
                    host.drawerLayout.openDrawer(
                            androidx.core.view.GravityCompat.START
                    );
                }
            });
        }

        if (host.menuButton != null) {
            host.menuButton.setOnClickListener(v -> showMobileDropdown());
        }
        if (host.topSearchButton != null) {
            host.topSearchButton.setOnClickListener(v -> setSearchBarExpanded(true));
        }
    }

    void setSearchBarExpanded(boolean expanded) {
        setSearchBarExpanded(expanded, true);
    }

    /** {@code edit} = enfocar el campo y abrir el teclado al mostrar la barra. */
    void setSearchBarExpanded(boolean expanded, boolean edit) {
        if (host.topSearchButton == null || expanded == host.searchBarExpanded) return;
        if (expanded) searchViewBeforeExpand = new MainActivity.SearchViewState(host);
        host.searchBarExpanded = expanded;
        View[] toolbar = {host.topLogo, host.topBackButton, host.sectionTitle, host.newPlaylistButton, host.addSongsButton,
                host.topSearchButton};
        if (expanded) {
            searchToolbarVisibility = new int[toolbar.length];
            for (int i = 0; i < toolbar.length; i++) {
                View item = toolbar[i];
                searchToolbarVisibility[i] = item == null ? View.GONE : item.getVisibility();
                if (item != null) item.setVisibility(View.GONE);
            }
        } else {
            if (searchToolbarVisibility != null) {
                for (int i = 0; i < toolbar.length; i++) {
                    if (toolbar[i] != null) toolbar[i].setVisibility(searchToolbarVisibility[i]);
                }
            }
            searchToolbarVisibility = null;
            host.showingSearchHistory = false;
        }
        host.onlineSearchBar.setVisibility(expanded ? View.VISIBLE : View.GONE);
        if (host.isMobileUi) {
            // Buscando: [campo][x][lupa]; la lupa ocupa el lugar del menú ⋮.
            host.onlineSearchSubmit.setVisibility(expanded ? View.VISIBLE : View.GONE);
            if (host.menuButton != null) host.menuButton.setVisibility(expanded ? View.GONE : View.VISIBLE);
        }
        if (expanded && !edit) {
            host.sectionSearch.updateClearButton();
        } else if (expanded) {
            host.onlineQueryInput.requestFocus();
            host.sectionSearch.updateClearButton();
            host.sectionSearch.updateSearchHistoryForInput();
            host.onlineQueryInput.post(() -> {
                if (host.searchBarExpanded && host.onlineQueryInput.hasFocus()) host.onlineQueryInput.startEditing();
            });
        }
        else {
            host.onlineQueryInput.stopEditing();
            View currentFocus = host.getCurrentFocus();
            if (currentFocus == null || MainActivity.isInside(currentFocus, host.onlineSearchBar)
                    || currentFocus == host.menuButton) {
                View root = host.findViewById(R.id.main_root);
                if (root != null) root.requestFocus();
            }
            host.sectionSearch.updateClearButton();
            restoreSearchViewState();
        }
    }

    void restoreSearchViewState() {
        MainActivity.SearchViewState previous = searchViewBeforeExpand;
        searchViewBeforeExpand = null;
        if (previous == null) {
            if (host.showingSearchHistory) {
                host.showingSearchHistory = false;
                host.sectionSearch.rerenderSection();
            }
            return;
        }

        if (host.onlineSearchGeneration.get() != previous.onlineGeneration) {
            host.onlineSearchGeneration.incrementAndGet();
        }
        host.mode = previous.mode;
        host.sectionQuery[host.mode] = previous.query;
        host.openFolderId = previous.folderId;
        host.openPlaylistId = previous.playlistId;
        host.onlineTracks = new ArrayList<>(previous.onlineTracks);
        host.lastOnlineQuery = previous.lastOnlineQuery;
        host.lastOnlineError = previous.lastOnlineError;
        host.lastOnlineNoProviders = previous.lastOnlineNoProviders;
        host.onlineSearchCompleted = previous.onlineSearchCompleted;
        host.onlineHasMore = previous.onlineHasMore;
        host.onlineMoreLoading = previous.onlineMoreLoading
                && host.onlineSearchGeneration.get() == previous.onlineGeneration;
        host.onlineQueryInput.setText(previous.query);
        host.sectionSearch.loadSectionQuery();
        host.setLoading(false, null);
        selectNav();
        host.sectionSearch.rerenderSection();
    }

    void rememberExpandedSearchState() {
        if (host.searchBarExpanded) searchViewBeforeExpand = new MainActivity.SearchViewState(host);
    }

    boolean isSearchInteractionView(@Nullable View view) {
        return view != null && (MainActivity.isInside(view, host.onlineSearchBar)
                || (host.searchBarExpanded && view == host.menuButton)
                || (host.showingSearchHistory && MainActivity.isInside(view, host.listView)));
    }

    boolean isCompactPlayerView(@Nullable View view) {
        return view != null && (view == host.nowPlayingBoxView || MainActivity.isInside(view, host.nowPlayingBoxView));
    }

    /** Dropdown Metro con Descargas, Configuración y Carpeta USB (si está conectada). */
    void showMobileDropdown() {
        if (host.menuButton == null) return;
        android.widget.LinearLayout panel = new android.widget.LinearLayout(host);
        panel.setOrientation(android.widget.LinearLayout.VERTICAL);
        panel.setMinimumWidth(dp(200));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(ContextCompat.getColor(host, Boolean.TRUE.equals(shownOnlineTiles)
                ? R.color.online_drawer : R.color.surface));
        bg.setStroke(dp(1), 0x33FFFFFF);
        panel.setBackground(bg);
        panel.setPadding(0, dp(4), 0, dp(4));

        android.widget.PopupWindow popup = new android.widget.PopupWindow(
                panel,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                true);
        popup.setOutsideTouchable(true);
        popup.setElevation(dp(8));
        popup.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));

        if (host.downloadsAvailable()) {
            int active = DownloadHelper.activeCount();
            addDropdownItem(panel, popup, R.drawable.ic_appbar_inbox,
                    host.getString(R.string.settings_section_downloads),
                    active > 0 ? String.valueOf(active) : null,
                    host.downloads::showDownloadManager);
        }
        if (host.mode == MainActivity.MODE_HISTORY && host.historyManager.getCount() > 0) {
            addDropdownItem(panel, popup, R.drawable.ic_clear,
                    host.getString(R.string.history_clear), null,
                    () -> com.directomp3.ui.Modals.confirm(host, host.getString(R.string.history_clear),
                            host.getString(R.string.history_clear_confirm), host.getString(R.string.delete_confirm),
                            () -> {
                                host.historyManager.clear();
                                if (host.mode == MainActivity.MODE_HISTORY) host.showHistory();
                            }));
        }
        if (hasRefreshableSectionData()) {
            addDropdownItem(panel, popup, R.drawable.ic_menu_scan,
                    host.getString(R.string.scan_music), null, host::refreshLibrary);
        }
        addDropdownItem(panel, popup,
                host.listIconsMode ? R.drawable.ic_view_list : R.drawable.ic_view_grid,
                host.getString(host.listIconsMode ? R.string.menu_view_list : R.string.menu_view_icons),
                null,
                () -> {
                    host.listIconsMode = !host.listIconsMode;
                    host.getSharedPreferences(AppSettings.PREFS_NAME, android.content.Context.MODE_PRIVATE).edit()
                            .putBoolean(MainActivity.KEY_LIST_ICONS, host.listIconsMode).apply();

                    if (host.listView != null) {
                        android.transition.TransitionManager.beginDelayedTransition(
                                host.listView, new android.transition.Fade().setDuration(160));
                    }
                    applyListViewMode();
                });
        addDropdownItem(panel, popup, R.drawable.ic_menu_settings,
                host.getString(R.string.settings),
                null,
                () -> host.startActivity(new Intent(host, SettingsActivity.class)));
        if (UsbStorageHelper.hasMountedRemovableStorage(host)) {
            addDropdownItem(panel, popup, R.drawable.ic_menu_usb,
                    host.getString(R.string.pick_usb_folder),
                    null,
                    host::pickUsbFolder);
        }

        // Fondo oscurecido detrás del menú (se desvanece al cerrarlo).
        android.view.ViewGroup content = host.findViewById(android.R.id.content);
        // El botón ⋮ queda sin oscurecer para que se note de dónde sale el menú.
        final View anchor = host.menuButton;
        View backdrop = new View(host) {
            private final int[] a = new int[2], c = new int[2];
            @Override protected void onDraw(android.graphics.Canvas canvas) {
                anchor.getLocationInWindow(a);
                getLocationInWindow(c);
                float l = a[0] - c[0], t = a[1] - c[1];
                canvas.save();
                if (android.os.Build.VERSION.SDK_INT >= 26) {
                    canvas.clipOutRect(l, t, l + anchor.getWidth(), t + anchor.getHeight());
                } else {
                    canvas.clipRect(l, t, l + anchor.getWidth(), t + anchor.getHeight(),
                            android.graphics.Region.Op.DIFFERENCE);
                }
                canvas.drawColor(0x99000000);
                canvas.restore();
            }
        };
        backdrop.setWillNotDraw(false);
        backdrop.setAlpha(0f);
        content.addView(backdrop, new android.widget.FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT));
        backdrop.animate().alpha(1f).setDuration(160).start();
        popup.setOnDismissListener(() -> backdrop.animate().alpha(0f).setDuration(140)
                .withEndAction(() -> content.removeView(backdrop)).start());

        popup.showAsDropDown(host.menuButton, 0, dp(2), android.view.Gravity.END);
    }

    void addDropdownItem(@NonNull android.widget.LinearLayout parent,
            @NonNull android.widget.PopupWindow popup,
            int iconRes,
            @NonNull String label,
            @Nullable String badge,
            @NonNull Runnable action) {
        android.widget.LinearLayout row = new android.widget.LinearLayout(host);
        row.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(Boolean.TRUE.equals(shownOnlineTiles)
                ? R.drawable.selector_row_fill_online : R.drawable.selector_row_fill);
        row.setPadding(dp(14), 0, dp(14), 0);
        row.setMinimumHeight(dp(48));

        ImageView icon = new ImageView(host);
        icon.setImageResource(iconRes);
        icon.setColorFilter(ContextCompat.getColor(host, R.color.item_text));
        android.widget.LinearLayout.LayoutParams iconLp =
                new android.widget.LinearLayout.LayoutParams(dp(20), dp(20));
        iconLp.setMarginEnd(dp(12));
        row.addView(icon, iconLp);

        TextView tv = new TextView(host);
        tv.setText(label);
        tv.setTextColor(ContextCompat.getColor(host, R.color.text));
        tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15);
        android.widget.LinearLayout.LayoutParams tvLp =
                new android.widget.LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        row.addView(tv, tvLp);

        if (badge != null) {
            TextView countTv = new TextView(host);
            countTv.setText(badge);
            countTv.setTextColor(ContextCompat.getColor(host, R.color.accent));
            countTv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13);
            android.widget.LinearLayout.LayoutParams badgeLp =
                    new android.widget.LinearLayout.LayoutParams(
                            android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                            android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
            badgeLp.setMarginStart(dp(10));
            row.addView(countTv, badgeLp);
        }

        row.setOnClickListener(v -> {
            popup.dismiss();
            action.run();
        });
        parent.addView(row, new android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    /**
     * Aplica los colores base neutros (fondo, barra superior y barras del sistema).
     *
     * <p>DEUDA TÉCNICA (ver {@code docs/DEUDA-TEMA-ONLINE.md}): el cambio de paleta morada y las
     * transiciones animadas al entrar/salir de Buscar online se dejaron comentadas porque
     * provocaban lag en móvil.
     */
    void applySectionColors() {
        if (shownSectionBg != null && shownSectionBar != null) return;
        int bg = ContextCompat.getColor(host, R.color.bg);
        int bar = ContextCompat.getColor(host, host.isMobileUi ? R.color.surface : R.color.bg);
        paintSectionColors(bg, bar);
        /* DEUDA TÉCNICA (ver docs/DEUDA-TEMA-ONLINE.md):
        // Arrastrando entre secciones: el color cambia cuando la sección llega al centro
        // (onPeekEnd), no en cuanto empieza a entrar.
        if (host.sectionPeeking) return;
        paintSectionTheme(host.mode == MainActivity.MODE_ONLINE);
        */
    }

    /* DEUDA TÉCNICA: tema de color y fundidos de Buscar online (ver docs/DEUDA-TEMA-ONLINE.md).
    void paintSectionTheme(boolean online) {
        int bg = ContextCompat.getColor(host, online ? R.color.online_bg : R.color.bg);
        int bar = ContextCompat.getColor(host, online
                ? R.color.online_bar
                : (host.isMobileUi ? R.color.surface : R.color.bg));
        applyTopBarTiles(online);
        // El historial de Online solo se tiñe con su fondo (si se está mostrando).
        if (host.listView != null) host.songAdapter.fadeOnlineTiles(online && host.showingSearchHistory, host.listView);
        // Resultados de Online: neutros al salir; al entrar, grises y tras maquetarse se tiñen.
        if (host.listView != null && host.onlineAdapter != null) {
            if (!online) host.onlineAdapter.retheme(false, host.listView, true);
            else if (!host.onlineAdapter.isOnlineTiles()) fadeResultsInAfterLayout();
        }
        // Una animación anterior en curso se cancela siempre: al cambiar rápido (Online → Canciones
        // antes de su primer fotograma) seguía y dejaba el tono de la sección que ya se dejó.
        if (sectionColorAnim != null) {
            sectionColorAnim.cancel();
            sectionColorAnim = null;
        }
        if (shownSectionBg == null || shownSectionBar == null) {
            paintSectionColors(bg, bar);
            return;
        }
        if (shownSectionBg == bg && shownSectionBar == bar) return;
        // Transición suave de color al entrar en Online o salir de ella.
        final int fromBg = shownSectionBg, fromBar = shownSectionBar;
        android.animation.ArgbEvaluator argb = new android.animation.ArgbEvaluator();
        android.animation.ValueAnimator anim = android.animation.ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(280);
        anim.addUpdateListener(a -> {
            float f = a.getAnimatedFraction();
            paintSectionColors((int) argb.evaluate(f, fromBg, bg), (int) argb.evaluate(f, fromBar, bar));
        });
        sectionColorAnim = anim;
        anim.start();
    }
    */

    @Nullable Integer shownSectionBg, shownSectionBar;
    @Nullable android.animation.ValueAnimator sectionColorAnim;

    /** Cuerpo y barra de estado del color de la lista; solo el rectángulo de la barra, con su tono. */
    void paintSectionColors(int bg, int bar) {
        shownSectionBg = bg;
        shownSectionBar = bar;
        View root = host.findViewById(R.id.main_root);
        if (root != null) root.setBackgroundColor(bg);
        View topBar = host.findViewById(R.id.top_bar);
        if (topBar != null) topBar.setBackgroundColor(bar);
        // Con el reproductor abierto en móvil la barra de estado es transparente (se restaura al cerrarlo).
        if (host.getWindow() != null && !host.playerScreen.isEdgeToEdge()) {
            host.getWindow().setStatusBarColor(bg);
            paintNavBar();
        }
        if (host.isMobileUi && host.nowPlayingBoxView != null) host.nowPlayingBoxView.setBackgroundColor(bar);
    }

    /**
     * Móvil, fuera del reproductor: barra de navegación del sistema con el color de fondo de la
     * sección, como la barra de estado; así se distingue del mini reproductor, que va en el tono
     * de la barra superior.
     */
    void paintNavBar() {
        android.view.Window w = host.getWindow();
        if (w == null || !host.isMobileUi) return;
        w.setNavigationBarColor(shownSectionBg != null ? shownSectionBg
                : ContextCompat.getColor(host, R.color.bg));
        if (android.os.Build.VERSION.SDK_INT >= 29) w.setNavigationBarContrastEnforced(false);
        androidx.core.view.WindowCompat.getInsetsController(w, w.getDecorView())
                .setAppearanceLightNavigationBars(false);
    }

    @Nullable Boolean shownOnlineTiles;

    /* DEUDA TÉCNICA: cuadros de barra superior, drawer y resultados en Online (ver docs/DEUDA-TEMA-ONLINE.md).
    void applyTopBarTiles(boolean online) {
        if (shownOnlineTiles != null && shownOnlineTiles == online) return;
        // Primera vez: sin fundido. Después, el mismo fundido (280 ms) que el fondo.
        boolean animate = shownOnlineTiles != null;
        shownOnlineTiles = online;
        int res = online ? R.drawable.selector_icon_online : R.drawable.selector_icon;
        int fromRes = online ? R.drawable.selector_icon : R.drawable.selector_icon_online;
        int[] ids = host.isMobileUi
                ? new int[]{R.id.top_logo, R.id.top_back_button, R.id.new_playlist_button,
                        R.id.add_songs_button, R.id.top_search_button, R.id.search_clear_button,
                        R.id.online_search_submit, R.id.menu_button}
                : new int[]{R.id.search_clear_button, R.id.online_search_submit, R.id.scan_button,
                        R.id.back_button, R.id.new_playlist_button, R.id.add_songs_button,
                        R.id.manager_button, R.id.settings_button};
        for (int id : ids) {
            View v = host.findViewById(id);
            if (v != null) com.directomp3.ui.Fades.crossfadeBackground(v, fromRes, res, animate);
        }
        // Móvil: el drawer (fondo y secciones) también, en un rosa más oscuro.
        if (host.isMobileUi) {
            View drawer = host.findViewById(R.id.nav_drawer);
            if (drawer != null) com.directomp3.ui.Fades.crossfadeBackground(drawer,
                    online ? R.color.surface : R.color.online_drawer,
                    online ? R.color.online_drawer : R.color.surface, animate);
            for (int id : new int[]{R.id.songs_button, R.id.playlists_button, R.id.favorites_button,
                    R.id.history_button, R.id.online_button}) {
                View v = host.findViewById(id);
                if (v == null) continue;
                com.directomp3.ui.Fades.crossfadeBackground(v,
                        online ? R.drawable.selector_nav : R.drawable.selector_nav_online,
                        online ? R.drawable.selector_nav_online : R.drawable.selector_nav, animate);
                fadeNavIconBox(v, online, animate);
            }
        }
        // El campo del buscador abierto también sigue a la sección.
        View field = host.findViewById(R.id.online_query_input);
        if (field != null) {
            com.directomp3.ui.Fades.crossfadeBackground(field,
                    online ? R.drawable.selector_field : R.drawable.selector_field_online,
                    online ? R.drawable.selector_field_online : R.drawable.selector_field, animate);
        }
    }

    private void fadeResultsInAfterLayout() {
        final View list = host.listView;
        // Si ya se ven teñidos (p. ej. al volver sin cambiar de sección tras deslizar), igual.
        host.onlineAdapter.setOnlineTiles(false);
        list.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                if (list.getViewTreeObserver().isAlive()) list.getViewTreeObserver().removeOnPreDrawListener(this);
                if (host.mode == MainActivity.MODE_ONLINE && !host.sectionPeeking) {
                    host.onlineAdapter.retheme(true, host.listView, true);
                }
                return true;
            }
        });
    }

    private void fadeNavIconBox(@NonNull View v, boolean online, boolean animate) {
        if (!(v instanceof android.widget.TextView)) return;
        android.graphics.drawable.Drawable d = ((android.widget.TextView) v).getCompoundDrawablesRelative()[0];
        if (!(d instanceof android.graphics.drawable.LayerDrawable)) return;
        android.graphics.drawable.LayerDrawable ld = (android.graphics.drawable.LayerDrawable) d;
        android.graphics.drawable.Drawable from = ContextCompat.getDrawable(host,
                online ? R.drawable.selector_index : R.drawable.selector_index_online);
        android.graphics.drawable.Drawable to = ContextCompat.getDrawable(host,
                online ? R.drawable.selector_index_online : R.drawable.selector_index);
        if (from == null || to == null) return;
        com.directomp3.ui.Fades.crossfadeLayer(v, ld, 0, from, to, animate);
    }
    */

    /** Alterna la vista de lista o íconos en los elementos de las secciones (móvil). */
    void applyListViewMode() {
        if (!host.isMobileUi) return;
        host.songAdapter.setGridMode(host.listIconsMode && host.mode != MainActivity.MODE_HISTORY);
        host.songAdapter.setShowIndex(host.mode != MainActivity.MODE_HISTORY);
        host.onlineAdapter.setGridMode(host.listIconsMode);
        host.folderAdapter.setGridMode(host.listIconsMode);
        host.playlistAdapter.setGridMode(host.listIconsMode);
        if (host.listView != null && host.listView.getAdapter() != null) {
            updateListLayoutManager(host.listView.getAdapter());
        }
    }

    /** Cambia a la sección anterior (-1) o siguiente (+1) con rotación infinita. */
    void stepSection(int delta) {
        List<Integer> order = new ArrayList<>();
        order.add(MainActivity.MODE_SONGS);
        order.add(MainActivity.MODE_PLAYLISTS);
        order.add(MainActivity.MODE_FAVORITES);
        order.add(MainActivity.MODE_HISTORY);
        if (host.appSettings.isOnlineSearchEnabled()) order.add(MainActivity.MODE_ONLINE);
        int idx = order.indexOf(host.mode);
        if (idx < 0) idx = 0;
        int nextMode = order.get((idx + delta + order.size()) % order.size());
        lastSwipeDirection = delta;
        switch (nextMode) {
            case MainActivity.MODE_FAVORITES: host.showFavorites(); break;
            case MainActivity.MODE_PLAYLISTS: host.showPlaylists(); break;
            case MainActivity.MODE_ONLINE: host.onlineSearch.showOnlineSearch(); break;
            case MainActivity.MODE_HISTORY: host.showHistory(); break;
            default: showSongs(); break;
        }
    }

    void selectNav() {
        if (host.songsButton != null) host.songsButton.setSelected(host.mode == MainActivity.MODE_SONGS);
        if (host.playlistsButton != null) host.playlistsButton.setSelected(host.mode == MainActivity.MODE_PLAYLISTS);
        if (host.onlineButton != null) host.onlineButton.setSelected(host.mode == MainActivity.MODE_ONLINE);
        if (host.favoritesButton != null) host.favoritesButton.setSelected(host.mode == MainActivity.MODE_FAVORITES);
        if (host.historyButton != null) host.historyButton.setSelected(host.mode == MainActivity.MODE_HISTORY);
    }

    int sectionTitleRes(int m) {
        switch (m) {
            case MainActivity.MODE_PLAYLISTS: return R.string.playlists;
            case MainActivity.MODE_ONLINE: return R.string.online_search;
            case MainActivity.MODE_FAVORITES: return R.string.favorites;
            case MainActivity.MODE_HISTORY: return R.string.history;
            default: return R.string.songs;
        }
    }

    /**
     * En móvil, al abrir una carpeta o playlist, el botón volver sustituye al logo en la barra
     * superior y el título pasa a mostrar el nombre de la carpeta/playlist.
     */
    void setTopBarSubheader(@Nullable String subTitle) {
        if (host.searchBarExpanded) return;

        if (host.topLogo != null && host.topBackButton != null) {
            host.backButton.setVisibility(View.GONE);
            host.sectionTitle.setVisibility(View.VISIBLE);
            if (subTitle != null) {
                host.topLogo.setVisibility(View.GONE);
                host.topBackButton.setVisibility(View.VISIBLE);
                host.sectionTitle.setText(subTitle);
            } else {
                host.topBackButton.setVisibility(View.GONE);
                host.topLogo.setVisibility(View.VISIBLE);
                host.sectionTitle.setText(sectionTitleRes(host.mode));
            }
        } else {
            if (subTitle != null) {
                if (!host.isMobileUi) host.sectionTitle.setVisibility(View.GONE);
                host.backButton.setVisibility(View.VISIBLE);
                host.backButton.setText(subTitle);
            } else {
                host.backButton.setVisibility(View.GONE);
                host.sectionTitle.setVisibility(View.VISIBLE);
                host.sectionTitle.setText(sectionTitleRes(host.mode));
            }
        }
    }

    /** Cambia de sección: título, botones del buscador y su búsqueda propia. */
    void enterMode(int newMode) {
        if (newMode == host.mode && host.searchBarExpanded) {
            // Volver a pintar la misma sección (buscar/filtrar): el buscador sigue abierto.
            host.showingSearchHistory = false;
            applyListViewMode();
            return;
        }
        host.sectionQuery[host.mode] = host.sectionSearch.inputText();
        if (host.searchBarExpanded) {
            host.searchBarExpanded = false;
            host.onlineQueryInput.stopEditing();

            View[] toolbar = {host.topLogo, host.topBackButton, host.sectionTitle, host.newPlaylistButton,
                    host.addSongsButton, host.topSearchButton};

            if (searchToolbarVisibility != null) {
                for (int i = 0; i < toolbar.length; i++) {
                    if (toolbar[i] != null) {
                        toolbar[i].setVisibility(searchToolbarVisibility[i]);
                    }
                }
            }

            searchToolbarVisibility = null;
            searchViewBeforeExpand = null;
            if (host.isMobileUi && host.menuButton != null) host.menuButton.setVisibility(View.VISIBLE);
        }

        if (host.mode == MainActivity.MODE_ONLINE) {
            host.onlineQueryInput.stopEditing();
        }

        host.showingSearchHistory = false;
        host.mode = newMode;
        applyListViewMode();
        applySectionColors();

        if (newMode != MainActivity.MODE_SONGS) host.openFolderId = null;
        if (newMode != MainActivity.MODE_PLAYLISTS) host.openPlaylistId = null;

        host.addSongsButton.setVisibility(View.GONE);
        host.newPlaylistButton.setVisibility(
                newMode == MainActivity.MODE_PLAYLISTS ? View.VISIBLE : View.GONE);

        if (host.isMobileUi && host.scanButton != null) {
            host.scanButton.setVisibility(
                    newMode == MainActivity.MODE_SONGS || newMode == MainActivity.MODE_PLAYLISTS
                            ? View.VISIBLE : View.GONE);
        }

        selectNav();

        int title = sectionTitleRes(newMode);
        boolean titleChanged =
                !host.getString(title).contentEquals(host.sectionTitle.getText());

        setTopBarSubheader(null);

        if (host.isMobileUi) {
            if (host.topLogo != null) host.topLogo.setVisibility(View.VISIBLE);
            if (host.topBackButton != null) host.topBackButton.setVisibility(View.GONE);
            if (host.sectionTitle != null) host.sectionTitle.setVisibility(View.VISIBLE);
            if (host.topSearchButton != null) host.topSearchButton.setVisibility(View.VISIBLE);
            host.onlineSearchBar.setVisibility(host.searchBarExpanded ? View.VISIBLE : View.GONE);
        } else {
            host.onlineSearchBar.setVisibility(View.VISIBLE);
        }

        if (titleChanged) {
            float offset = lastSwipeDirection != 0
                    ? lastSwipeDirection * dp(28) : dp(12);

            host.sectionTitle.setAlpha(0f);
            host.sectionTitle.setTranslationX(offset);
            host.sectionTitle.animate()
                    .alpha(1f)
                    .translationX(0f)
                    .setDuration(220)
                    .start();

            View animTarget = host.contentFrame != null ? host.contentFrame : host.listView;
            if (animTarget != null && host.isMobileUi && !host.sectionPeeking) {
                animTarget.setAlpha(0f);
                animTarget.setTranslationX(offset);
                animTarget.animate()
                        .alpha(1f)
                        .translationX(0f)
                        .setDuration(220)
                        .start();
            }
        }

        lastSwipeDirection = 0;
        host.sectionSearch.loadSectionQuery();
        updateRefreshActionVisibility();
        // Móvil: al volver a Online con una búsqueda hecha, la barra se muestra con ella
        // (sin abrir el teclado).
        if (host.isMobileUi && newMode == MainActivity.MODE_ONLINE && !host.searchBarExpanded
                && host.sectionQuery[MainActivity.MODE_ONLINE] != null && !host.sectionQuery[MainActivity.MODE_ONLINE].trim().isEmpty()) {
            setSearchBarExpanded(true, false);
        }
    }

    /**
     * Antes de ocultar la lista: si tiene el foco, pasarlo a la barra de búsqueda. Si no, Android
     * lo manda al primer botón del menú ("Canciones") y, como enfocar una sección la abre, se
     * salía de la playlist (bug de la playlist vacía "Q").
     */
    void parkFocusBeforeHidingList() {
        if (host.listView == null || !host.listView.hasFocus()) return;
        swappingList = true;
        try {
            if (host.addSongsButton.getVisibility() == View.VISIBLE) host.addSongsButton.requestFocus();
            else if (host.onlineSearchBar.getVisibility() == View.VISIBLE) host.onlineQueryInput.requestFocus();
            else if (host.topSearchButton != null) host.topSearchButton.requestFocus();
        } finally {
            swappingList = false;
        }
    }

    /** Vista que tenía el foco justo antes del cambio actual (lo anota un oyente global). */
    @Nullable View previousFocus;

    /** true mientras se cambia el contenido de la lista: el foco que se mueve no es del usuario. */
    boolean swappingList = false;

    /**
     * Cambia el adaptador de la lista sin perder el foco hacia el menú: si una fila enfocada
     * desaparece, Android enfoca "Canciones", eso abría esa sección en mitad del cambio y la
     * app se cerraba (IllegalStateException en RecyclerView.setAdapter; bug de la playlist "Q").
     */
    void updateListLayoutManager(@NonNull RecyclerView.Adapter<?> adapter) {
        int cols = host.isMobileUi
                ? (host.mode != MainActivity.MODE_HISTORY && !host.showingSearchHistory && host.listIconsMode
                        ? Math.max(2, host.getResources().getInteger(R.integer.album_grid_columns)) : 1)
                : 1;
        RecyclerView.LayoutManager current = host.listView.getLayoutManager();
        if (cols > 1) {
            if (!(current instanceof GridLayoutManager)
                    || ((GridLayoutManager) current).getSpanCount() != cols) {
                host.listView.setLayoutManager(new GridLayoutManager(host, cols));
            }
        } else if (!(current instanceof LinearLayoutManager)
                || (current instanceof GridLayoutManager)) {
            host.listView.setLayoutManager(new LinearLayoutManager(host));
        }

        host.updateGridSpacing();
    }

    void swapAdapter(@NonNull RecyclerView.Adapter<?> adapter) {
        updateListLayoutManager(adapter);
        if (host.listView.getAdapter() == adapter) return;
        swappingList = true;
        try {
            if (host.listView.hasFocus()) {
                if (host.onlineSearchBar.getVisibility() == View.VISIBLE) host.onlineQueryInput.requestFocus();
                else if (host.topSearchButton != null) host.topSearchButton.requestFocus();
            }
            host.listView.setAdapter(adapter);
        } finally {
            swappingList = false;
        }
    }

    /** Muestra canciones en la lista (o un mensaje si no hay). */
    void showSongList(@NonNull List<Song> songs, @NonNull String count, int emptyRes,
                              boolean focusFirstItem) {
        host.setLoading(false, null);
        updateNavCounts();
        host.shownSongs = songs;
        if (songs.isEmpty()) {
            parkFocusBeforeHidingList();
            host.listView.setVisibility(View.GONE);
            host.statusText.setVisibility(View.VISIBLE);
            host.statusText.setText(emptyRes);
            host.countText.setText(count);
            return;
        }
        swapAdapter(host.songAdapter);
        host.songAdapter.setSongs(host.shownSongs);
        host.countText.setText(count);
        host.statusText.setVisibility(View.GONE);
        host.listView.setVisibility(View.VISIBLE);
        host.markPlayingRow();
        if (focusFirstItem) focusFirstRow();
    }

    @NonNull
    String countLabel(int n, int oneRes, int manyRes) {
        return n == 1 ? host.getString(oneRes) : host.getString(manyRes, n);
    }

    void focusFirstRow() {
        host.listView.post(() -> {
            View first = host.listView.getChildAt(0);
            if (first != null) first.requestFocus();
        });
    }

    @NonNull
    List<LibraryFolder> buildLibraryFolders() {
        return LibraryFolder.group(
                host.allSongs,
                host.getString(R.string.app_name),
                "USB",
                host.getString(R.string.storage_folder));
    }

    void openFolder(@NonNull String folderId, boolean focusFirst) {
        if (host.mode != MainActivity.MODE_SONGS) enterMode(MainActivity.MODE_SONGS);
        host.openFolderId = folderId;
        applySongFilter(focusFirst);
    }

    /** ▶ de una carpeta: reproduce sus canciones desde la primera y abre el reproductor. */
    void playFolder(@NonNull LibraryFolder folder) {
        if (folder.songs.isEmpty()) {
            Notice.makeText(host, R.string.folder_empty, Toast.LENGTH_SHORT).show();
            return;
        }
        Song first = folder.songs.get(0);
        host.historyPlayback.playSequence(folder.songs, 0);
        final String key = first.favoriteKey();
        host.playerScreen.showPlayerDialog();
        host.playerScreen.setPlayerPending(s -> key.equals(s.favoriteKey()), first);
    }

    /** ⋮ de una carpeta: añadir sus canciones a la cola o a una playlist. */
    void showFolderMenu(@NonNull LibraryFolder folder) {
        if (folder.songs.isEmpty()) {
            Notice.makeText(host, R.string.folder_empty, Toast.LENGTH_SHORT).show();
            return;
        }
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        labels.add(host.getString(R.string.menu_add_queue));
        actions.add(() -> queueFolder(folder));
        labels.add(host.getString(R.string.menu_add_playlist));
        actions.add(() -> addFolderToPlaylist(folder));
        host.menus.showMenu(folder.name, labels, actions);
    }

    void queueFolder(@NonNull LibraryFolder folder) {
        if (folder.songs.isEmpty() || host.playerController == null) return;
        for (Song s : folder.songs) {
            host.playerController.addToQueue(s);
        }
        Notice.makeText(host, R.string.toast_added_queue, Toast.LENGTH_SHORT).show();
    }

    void addFolderToPlaylist(@NonNull LibraryFolder folder) {
        if (folder.songs.isEmpty()) return;
        List<FavoritesManager.Entry> entries = new ArrayList<>(folder.songs.size());
        for (Song s : folder.songs) entries.add(entryOf(s));
        addEntriesToPlaylist(entries);
    }

    /** Elige (o crea) una playlist y le añade todas esas canciones. */
    void addEntriesToPlaylist(@NonNull List<FavoritesManager.Entry> entries) {
        if (entries.isEmpty()) return;
        List<PlaylistManager.Playlist> all = host.playlistManager.getAll();
        List<String> labels = new ArrayList<>();
        for (PlaylistManager.Playlist p : all) labels.add(p.name);
        com.directomp3.ui.Modals.list(host, host.getString(R.string.playlist_choose))
                .items(labels)
                .empty(host.getString(R.string.playlist_none_yet))
                .startAction("＋ " + host.getString(R.string.playlist_new), () ->
                        host.reorder.promptPlaylistName(null, name -> {
                            PlaylistManager.Playlist created = host.playlistManager.create(name);
                            for (FavoritesManager.Entry e : entries) host.playlistManager.add(created.id, e);
                            host.playlistManager.setLastUsed(created.id);
                            Notice.makeText(host, host.getString(R.string.playlist_added, created.name),
                                    Toast.LENGTH_SHORT).show();
                            if (host.mode == MainActivity.MODE_PLAYLISTS) host.sectionSearch.rerenderSection();
                        }))
                .onPick(which -> {
                    PlaylistManager.Playlist p = all.get(which);
                    boolean anyAdded = false;
                    for (FavoritesManager.Entry e : entries) {
                        if (host.playlistManager.add(p.id, e)) anyAdded = true;
                    }
                    host.playlistManager.setLastUsed(p.id);
                    Notice.makeText(host, host.getString(anyAdded ? R.string.playlist_added : R.string.playlist_already,
                            p.name), Toast.LENGTH_SHORT).show();
                    if (host.mode == MainActivity.MODE_PLAYLISTS) host.sectionSearch.rerenderSection();
                })
                .show();
    }

    void applySongFilter(boolean focusFirstItem) {
        String q = host.sectionQuery[MainActivity.MODE_SONGS].toLowerCase(Locale.ROOT);
        if (!q.isEmpty()) {
            // Al buscar en Biblioteca se muestran solo canciones (nunca carpetas).
            setTopBarSubheader(null);
            List<Song> out = new ArrayList<>();
            for (Song song : host.allSongs) {
                if (matchesQuery(q, song.title, song.artist, song.album)) out.add(song);
            }
            if (out.isEmpty()) {
                host.setLoading(false, null);
                host.shownSongs = out;
                parkFocusBeforeHidingList();
                host.listView.setVisibility(View.GONE);
                host.statusText.setVisibility(View.VISIBLE);
                host.statusText.setText(host.allSongs.isEmpty()
                        ? host.getString(R.string.empty_library_detail)
                        : host.getString(R.string.online_search_empty, host.sectionQuery[MainActivity.MODE_SONGS]));
                host.countText.setText("");
                return;
            }
            showSongList(out, countLabel(out.size(), R.string.count_one_song, R.string.songs_count_only),
                    R.string.empty_library_detail, focusFirstItem);
            return;
        }

        List<LibraryFolder> folders = buildLibraryFolders();
        if (host.openFolderId != null) {
            LibraryFolder open = null;
            for (LibraryFolder f : folders) {
                if (f.id.equals(host.openFolderId)) {
                    open = f;
                    break;
                }
            }
            if (open != null) {
                setTopBarSubheader(open.name);
                showSongList(open.songs,
                        countLabel(open.songs.size(), R.string.count_one_song, R.string.songs_count_only),
                        R.string.folder_empty, focusFirstItem);
                return;
            }
            host.openFolderId = null;
        }

        setTopBarSubheader(null);
        host.setLoading(false, null);
        updateNavCounts();
        host.shownSongs = Collections.emptyList();
        host.countText.setText(countLabel(folders.size(), R.string.count_one_folder, R.string.folders_count));
        swapAdapter(host.folderAdapter);
        host.folderAdapter.setFolders(folders);
        host.statusText.setVisibility(View.GONE);
        host.listView.setVisibility(View.VISIBLE);
        if (focusFirstItem) focusFirstRow();
    }

    void showSongs() {
        host.openFolderId = null;
        enterMode(MainActivity.MODE_SONGS);
        applySongFilter(false);
    }

    // ---- Número de elementos en el menú lateral ----

    final MainActivity.CountDrawable[] navCounts = new MainActivity.CountDrawable[5];

    @NonNull
    MainActivity.CountDrawable attachCount(@NonNull Button b) {
        MainActivity.CountDrawable d = new MainActivity.CountDrawable();
        d.paint.setTextSize(b.getTextSize() * 0.92f);
        d.paint.setColor(ContextCompat.getColor(host, R.color.text2));
        if (b.getTypeface() != null) d.paint.setTypeface(b.getTypeface());
        return d;
    }

    void setNavCount(int m, @NonNull String text) {
        MainActivity.CountDrawable d = navCounts[m];
        if (d == null || d.text.equals(text)) return;
        d.text = text;
        Button b = m == MainActivity.MODE_SONGS ? host.songsButton : m == MainActivity.MODE_PLAYLISTS ? host.playlistsButton
                : m == MainActivity.MODE_ONLINE ? host.onlineButton : m == MainActivity.MODE_FAVORITES ? host.favoritesButton : host.historyButton;
        if (b == null) return;
        d.setBounds(0, 0, d.getIntrinsicWidth(), d.getIntrinsicHeight());
        android.graphics.drawable.Drawable[] cd = b.getCompoundDrawablesRelative();
        b.setCompoundDrawablesRelative(cd[0], cd[1], text.isEmpty() ? null : d, null);
    }

    /** Actualiza los números del menú (canciones, favoritos, playlists, resultados, historial). */
    void updateNavCounts() {
        if (navCounts[0] != null) {
            setNavCount(MainActivity.MODE_SONGS, String.valueOf(host.allSongs.size()));
            int fav = 0;
            for (FavoritesManager.Entry e : host.favoritesManager.getEntries()) {
                if (songFromEntry(e) != null) fav++;
            }
            setNavCount(MainActivity.MODE_FAVORITES, String.valueOf(fav));
            setNavCount(MainActivity.MODE_PLAYLISTS, String.valueOf(host.playlistManager.getAll().size()));
            setNavCount(MainActivity.MODE_ONLINE, host.onlineTracks.isEmpty() ? "" : String.valueOf(host.onlineTracks.size()));
            setNavCount(MainActivity.MODE_HISTORY, String.valueOf(host.historyManager.getAll().size()));
        }
        updateRefreshActionVisibility();
    }

    boolean hasRefreshableSectionData() {
        switch (host.mode) {
            case MainActivity.MODE_SONGS:
                return true;
            case MainActivity.MODE_PLAYLISTS:
                return !host.playlistManager.getAll().isEmpty();
            case MainActivity.MODE_ONLINE:
                return !host.onlineTracks.isEmpty();
            case MainActivity.MODE_FAVORITES:
                return !host.favoritesManager.getEntries().isEmpty();
            case MainActivity.MODE_HISTORY:
                return !host.historyManager.getAll().isEmpty();
            default:
                return false;
        }
    }

    void updateRefreshActionVisibility() {
        if (host.refreshButton != null) {
            host.refreshButton.setVisibility(hasRefreshableSectionData() ? View.VISIBLE : View.GONE);
        }
    }

    /** Enfocar una sección cambia el contenido sin mover el foco; confirmar lleva al buscador. */
    void bindNav(@Nullable View button, int targetMode, @NonNull Runnable show) {
        if (button == null) return;
        button.setOnFocusChangeListener((v, hasFocus) -> {
            if (!hasFocus || swappingList
                    || (host.mode == targetMode && host.openPlaylistId == null && host.openFolderId == null)) return;
            // Solo si el usuario se mueve dentro del menú (o sube desde la tarjeta). Un foco que
            // Android reasigna tras perderse (fila quitada, lista oculta) llega sin foco previo.
            View from = previousFocus;
            boolean fromMenu = from != null && (host.isNavButton(from) || from == host.nowPlayingBoxView
                    || from == host.playPauseButton);
            if (!fromMenu) return;
            navPreview = true;
            try {
                show.run();
            } finally {
                navPreview = false;
            }
        });
        button.setOnClickListener(v -> {
            if (host.drawerLayout != null && host.drawerLayout.isDrawerOpen(androidx.core.view.GravityCompat.START)) {
                host.drawerLayout.closeDrawer(androidx.core.view.GravityCompat.START);
            }
            if (!(host.mode == targetMode && host.openPlaylistId == null && host.openFolderId == null)) show.run();
            if (!host.isMobileUi && host.onlineSearchBar.getVisibility() == View.VISIBLE) host.onlineQueryInput.requestFocus();
        });
    }

    private static int navIndex(@Nullable View b) {
        if (b == null || !(b.getParent() instanceof ViewGroup)) return Integer.MAX_VALUE;
        return ((ViewGroup) b.getParent()).indexOfChild(b);
    }

    /** Encadena el foco vertical del menú lateral sin saltarse botones visibles (ej. Online). */
    void updateNavFocusEdges() {
        // En el orden del XML (en TV "Buscar online" va segundo; en móvil, al final).
        Button[] order = {host.songsButton, host.playlistsButton, host.favoritesButton, host.historyButton, host.onlineButton};
        java.util.Arrays.sort(order, (x, y) -> Integer.compare(navIndex(x), navIndex(y)));
        order = java.util.Arrays.copyOf(order, order.length + 1);
        order[order.length - 1] = host.usbButton;
        List<Button> visible = new ArrayList<>();
        for (Button b : order) {
            if (b == null) continue;
            b.setNextFocusUpId(View.NO_ID);
            b.setNextFocusDownId(View.NO_ID);
            if (b.getVisibility() == View.VISIBLE) visible.add(b);
        }
        if (visible.isEmpty()) return;
        for (int i = 0; i < visible.size(); i++) {
            Button cur = visible.get(i);
            if (i > 0) cur.setNextFocusUpId(visible.get(i - 1).getId());
            if (i + 1 < visible.size()) cur.setNextFocusDownId(visible.get(i + 1).getId());
        }
        Button last = visible.get(visible.size() - 1);
        boolean cardVisible = host.nowPlayingBoxView != null && host.nowPlayingBoxView.getVisibility() == View.VISIBLE;
        last.setNextFocusDownId(cardVisible ? R.id.now_playing_box : last.getId());
        if (host.nowPlayingBoxView != null) {
            host.nowPlayingBoxView.setNextFocusUpId(last.getId());
        }
    }

    @Nullable
    Song findLocalSong(@NonNull String uri) {
        for (Song s : host.allSongs) {
            if (s.uri.toString().equals(uri)) return s;
        }
        return null;
    }

    static boolean matchesQuery(@NonNull String q, @NonNull String... parts) {
        if (q.isEmpty()) return true;
        StringBuilder sb = new StringBuilder();
        for (String s : parts) sb.append(s).append(' ');
        return sb.toString().toLowerCase(Locale.ROOT).contains(q);
    }

    Song onlineSavedSong(@NonNull String pageUrl, @NonNull String title,
                                 @NonNull String artist, @NonNull String provider,
                                 long durationMs, @Nullable String thumb) {
        return new Song(pageUrl.hashCode(), title, artist, provider, durationMs,
                Uri.parse(pageUrl), "online", thumb, pageUrl);
    }

    @Nullable
    Song songFromEntry(@NonNull FavoritesManager.Entry e) {
        if (e.isOnline()) {
            return onlineSavedSong(e.key, e.title, e.artist, e.provider, e.durationMs, e.thumbnail);
        }
        return findLocalSong(e.key);
    }

    @NonNull
    static FavoritesManager.Entry entryOf(@NonNull Song s) {
        if (s.isOnline()) {
            return new FavoritesManager.Entry(s.favoriteKey(), s.title, s.artist, s.album, s.album,
                    s.artworkUrl, s.durationMs);
        }
        return new FavoritesManager.Entry(s.uri.toString(), s.title, s.artist, s.album, "local",
                s.artworkUrl, s.durationMs);
    }

    @NonNull
    static FavoritesManager.Entry entryOf(@NonNull OnlineTrack t) {
        return new FavoritesManager.Entry(t.pageUrl, t.title, t.artistOrChannel, t.providerName,
                t.providerName, t.thumbnailUrl, t.durationMs);
    }

    @NonNull
    OnlineTrack trackOf(@NonNull Song s) {
        String provider = s.album;
        return new OnlineTrack(provider.toLowerCase(Locale.ROOT), provider, s.title, s.artist,
                s.durationMs, s.artworkUrl, Objects.requireNonNull(s.pageUrl));
    }

    /** Canción local que ya no existe: se conserva el nombre para buscarla online al pulsarla. */
    @NonNull
    Song missingSong(@NonNull HistoryManager.HistoryEntry e) {
        return new Song(e.uri.hashCode(), e.title, e.artist, host.getString(R.string.missing_tag),
                e.durationMs, Uri.EMPTY, "missing", e.artworkUrl);
    }

    /** Busca online "artista título" de una canción borrada y reproduce el primer resultado. */
    void playMissingOnline(@NonNull Song missing) {
        playMissingOnline(missing, track -> host.onlineSearch.onOnlineTrackClicked(-1, track));
    }

    void playMissingOnline(@NonNull Song missing,
                                   @NonNull Consumer<OnlineTrack> onFound) {
        if (!host.appSettings.isOnlineSearchEnabled()) {
            Notice.makeText(host, R.string.song_not_found, Toast.LENGTH_SHORT).show();
            return;
        }
        String query = (Song.isUnknownArtist(missing.artist) ? "" : missing.artist + " ") + missing.displayTitle();
        Notice searching = Notice.makeText(host, host.getString(R.string.missing_searching, query.trim()),
                Toast.LENGTH_LONG).sticky();
        searching.show();
        host.setCardBusy(true);
        try {
            host.onlineExecutor.execute(() -> {
                OnlineSearchCoordinator.SearchOutcome r = host.onlineSearchCoordinator.search(query.trim());
                host.runOnUiThread(() -> {
                    searching.dismiss();
                    host.setCardBusy(false);
                    if (host.isFinishing() || host.isDestroyed()) return;
                    if (r.tracks.isEmpty()) {
                        Notice.makeText(host, R.string.song_not_found, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    onFound.accept(r.tracks.get(0));
                });
            });
        } catch (RejectedExecutionException ignored) {
            searching.dismiss();
            host.setCardBusy(false);
        }
    }

    /** ¿Es la canción actual del reproductor (suene o esté en pausa)? */
    boolean isCurrentSong(@NonNull Song s) {
        Song current = host.playerController == null ? null : host.playerController.getCurrentSong();
        if (current == null || "missing".equals(s.source)) return false;
        return s.equals(current) || (current.pageUrl != null && current.pageUrl.equals(s.pageUrl));
    }

    /** Clic en una canción de cualquier lista de canciones. */
    void onSongClicked(int position) {
        if (host.showingSearchHistory) {
            if (position < 0 || position >= host.sectionSearch.displayedSearchHistory.size()) return;
            String query = host.sectionSearch.displayedSearchHistory.get(position);
            host.showingSearchHistory = false;
            host.onlineQueryInput.setText(query);
            host.sectionSearch.submitSearch();
            return;
        }
        if (position < 0 || position >= host.shownSongs.size()) return;
        Song selected = host.shownSongs.get(position);
        boolean collection = host.mode == MainActivity.MODE_HISTORY || host.mode == MainActivity.MODE_FAVORITES
                || (host.mode == MainActivity.MODE_PLAYLISTS && host.openPlaylistId != null);
        // Segundo toque sobre la que ya suena (también en historial, favoritos y playlists):
        // abre el reproductor; antes, en las colecciones, la volvía a lanzar o la pausaba.
        if (isCurrentSong(selected)) {
            host.playerScreen.showPlayerDialog();
            return;
        }
        if (collection) {
            // Estas listas continúan en el orden visible y preparan lo online en paralelo.
            host.historyPlayback.playSequence(host.shownSongs, position);
            return;
        }
        if ("missing".equals(selected.source)) {
            playMissingOnline(selected);
            return;
        }
        if (selected.isOnline()) {
            // Favorito/historial/playlist online: el stream guardado caducó; se vuelve a extraer.
            host.onlineSearch.onOnlineTrackClicked(-1, trackOf(selected));
            return;
        }
        // La cola solo lleva las canciones locales de la lista (las online se extraen al pulsarlas).
        List<Song> queue = new ArrayList<>();
        int index = 0;
        for (Song s : host.shownSongs) {
            if (s.isOnline() || "missing".equals(s.source)) continue;
            if (s.equals(selected)) index = queue.size();
            queue.add(s);
        }
        host.autoplayList = null;
        host.historyPlayback.cancelSequence();
        host.playerController.playQueue(queue, index);
        host.songAdapter.setPlayingPosition(position);
        host.historyManager.recordPlay(selected.title, selected.artist, selected.album,
                selected.uri.toString(), selected.uri.toString(), "local", selected.artworkUrl,
                selected.durationMs);
        if (selected.needsMetadataEnrichment()) {
            host.metadataRepository.enrichSongPriority(selected, host::onSongEnriched);
        }
    }
}
