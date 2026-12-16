package com.directomp3.settings;

import android.content.Context;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.appcompat.view.ContextThemeWrapper;
import androidx.appcompat.widget.SwitchCompat;
import androidx.core.os.LocaleListCompat;

import com.directomp3.BuildConfig;
import com.directomp3.R;
import com.directomp3.metadata.MetadataCoordinator;
import com.directomp3.metadata.MetadataRepository;
import com.directomp3.ui.ThumbnailLoader;

/**
 * Configuración con tres pestañas (General, Reproductor, Avanzado), cada una dividida en
 * secciones. Navegable con D-pad.
 * Lo experimental (búsqueda online, descargas) vive en Avanzado, desactivado por defecto.
 */
public class SettingsActivity extends AppCompatActivity {

    /** Abre directamente "Acerca de" (Configuración se cierra al abrirlo). */
    public static final String EXTRA_ABOUT = "about";

    private AppSettings settings;
    private LinearLayout content;
    private Button tabGeneral;
    private Button tabPlayer;
    private Button tabAdvanced;
    private int currentTab = 0;
    @Nullable private com.directomp3.ui.BodySwipe bodySwipe;

    private boolean isCompactWidth() {
        return getResources().getConfiguration().screenWidthDp < 600;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        com.directomp3.ui.Hud.apply(this);
        super.onCreate(savedInstanceState);
        com.directomp3.ui.DeviceMode.applyOrientation(this);
        settings = new AppSettings(this);
        if (getIntent() != null && getIntent().getBooleanExtra(EXTRA_ABOUT, false)) {
            showAbout(true);
            return;
        }

        // A la izquierda, el modal (pestañas + opciones y su barra inferior); a la derecha, a todo
        // el alto, el panel con la explicación de la opción enfocada (no lo cruza la barra).
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setBackgroundColor(getColor(R.color.bg));
        LinearLayout main = new LinearLayout(this);
        main.setOrientation(LinearLayout.VERTICAL);
        root.addView(main, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        // Pestañas fijas arriba, fuera del área desplazable: al deslizar entre secciones solo se
        // mueve el contenido (se ven como secciones, no como pantallas distintas).
        ScrollView scroll = new ScrollView(this);
        scroll.setFadingEdgeLength(0);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        boolean compact = isCompactWidth();
        LinearLayout tabs = new LinearLayout(this);
        // Sin alinear por línea base: una pestaña se "hundía" unos píxeles al enfocarla.
        tabs.setBaselineAligned(false);
        tabs.setPadding(dp(compact ? 14 : 24), dp(compact ? 14 : 18), dp(compact ? 14 : 24), 0);
        // General | Reproductor | Avanzado. "Reproductor" (01-12-2026) reúne lo del reproductor
        // que antes estaba en General y la transición suave entre canciones.
        tabGeneral = tab(R.string.settings_tab_general);
        tabPlayer = tab(R.string.settings_tab_player);
        tabAdvanced = tab(R.string.settings_tab_advanced);
        tabGeneral.setId(View.generateViewId());
        tabPlayer.setId(View.generateViewId());
        tabAdvanced.setId(View.generateViewId());
        if (!compact) {
            tabAdvanced.setNextFocusRightId(tabAdvanced.getId());
        }
        Button[] allTabs = {tabGeneral, tabPlayer, tabAdvanced};
        int[][] tabHints = {
                {R.string.settings_tab_general, R.string.settings_hint_tab_general},
                {R.string.settings_tab_player, R.string.settings_hint_tab_player},
                {R.string.settings_tab_advanced, R.string.settings_hint_tab_advanced}};
        for (int i = 0; i < allTabs.length; i++) {
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, dp(44), 1f);
            if (i > 0) tlp.leftMargin = dp(8);
            tabs.addView(allTabs[i], tlp);
            final int idx = i;
            // Cambian al enfocarlas, sin confirmar.
            if (!compact) {
                allTabs[i].setOnFocusChangeListener((v, f) -> {
                    if (f) showHint(tabHints[idx][0], tabHints[idx][1]);
                    if (f && currentTab != idx) showTab(idx);
                });
            }
            allTabs[i].setOnClickListener(v -> showTab(idx));
        }
        main.addView(tabs, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(compact ? 14 : 24), dp(compact ? 12 : 16), dp(compact ? 14 : 24), dp(compact ? 16 : 24));
        body.addView(content);
        scroll.addView(body);
        main.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        settingsScroll = scroll;
        // Al bajar por las opciones, la enfocada no queda pegada al borde inferior: se deja
        // a la vista el margen de abajo (el último elemento ya no toca el borde).
        scroll.getViewTreeObserver().addOnGlobalFocusChangeListener((o, n) -> keepMarginBelow(n));

        // Barra inferior, siempre visible y con borde: Acerca de (izquierda) ··· Volver (derecha,
        // con el foco). A "Acerca de" solo se llega desde Volver (flecha izquierda).
        LinearLayout bar = com.directomp3.ui.Modals.bar(this);
        backButton = barButton(R.string.settings_back);
        bar.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        bar.addView(backButton, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)));
        main.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        if (!compact) {
            root.addView(hintPanel(), new LinearLayout.LayoutParams(dp(250), ViewGroup.LayoutParams.MATCH_PARENT));
        }
        backButton.setNextFocusRightId(backButton.getId());
        backButton.setNextFocusDownId(backButton.getId());
        backButton.setOnClickListener(v -> finish());
        hinted(backButton, R.string.settings_back, R.string.settings_hint_back);

        setContentView(root);
        // Se desliza la vista entera (lo visible), no el contenido largo de dentro.
        bodySwipe = new com.directomp3.ui.BodySwipe(scroll, scroll,
                delta -> showTab((currentTab + delta + 3) % 3));
        int startTab = savedInstanceState != null ? savedInstanceState.getInt("tab", 0) : 0;
        if (startTab < 0 || startTab > 2) startTab = 0;
        showTab(startTab);
        // Al abrir, el foco va a la pestaña (General, o la que estaba abierta).
        allTabs[startTab].requestFocus();
        showHint(tabHints[startTab][0], tabHints[startTab][1]);
    }

    @Nullable private ScrollView settingsScroll;

    /** Si la vista enfocada está en las opciones, deja 24 dp visibles por debajo de ella. */
    private void keepMarginBelow(@Nullable View focused) {
        ScrollView sv = settingsScroll;
        if (sv == null || focused == null || content == null) return;
        View p = focused;
        while (p != null && p != content) p = p.getParent() instanceof View ? (View) p.getParent() : null;
        if (p == null) return;
        sv.post(() -> {
            android.graphics.Rect r = new android.graphics.Rect();
            focused.getDrawingRect(r);
            try {
                sv.offsetDescendantRectToMyCoords(focused, r);
            } catch (IllegalArgumentException e) {
                return;
            }
            int want = r.bottom + dp(24) - sv.getHeight();
            if (want > sv.getScrollY()) sv.smoothScrollTo(0, want);
        });
    }

    private Button backButton;
    private TextView hintTitle;
    private TextView hintBody;

    /** Panel lateral con el título y la explicación de la opción enfocada. */
    private View hintPanel() {
        LinearLayout hc = new LinearLayout(this);
        hc.setOrientation(LinearLayout.VERTICAL);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(getColor(R.color.surface));
        bg.setStroke(Math.max(1, dp(1)), 0xFF3A2D36);
        hc.setBackground(bg);
        hc.setPadding(dp(18), dp(20), dp(18), dp(18));
        hintTitle = text(R.string.settings_title, 16, R.color.accent, false);
        hintTitle.setPadding(0, 0, 0, dp(10));
        // Título de la pista activa: una línea que se desplaza sola si no cabe.
        com.directomp3.ui.TextScroll.always(hintTitle);
        hintBody = text(R.string.settings_title, 14, R.color.text2, false);
        hintBody.setLineSpacing(dp(3), 1f);
        hintBody.setText("");
        hc.addView(hintTitle);
        hc.addView(hintBody);
        return hc;
    }

    private void showHint(@StringRes int title, @StringRes int body) {
        showHint(getString(title), getString(body));
    }

    private void showHint(CharSequence title, CharSequence body) {
        if (hintTitle == null) return;
        hintTitle.setText(title);
        hintBody.setText(body);
    }

    /** Al enfocar la vista, el panel lateral explica qué hace. */
    private void hinted(View v, @StringRes int title, @StringRes int body) {
        hinted(v, getString(title), getString(body));
    }

    private void hinted(View v, CharSequence title, CharSequence body) {
        View.OnFocusChangeListener prev = v.getOnFocusChangeListener();
        v.setOnFocusChangeListener((x, has) -> {
            if (prev != null) prev.onFocusChange(x, has);
            if (has) showHint(title, body);
        });
    }

    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent ev) {
        if (bodySwipe != null && bodySwipe.dispatch(ev, super::dispatchTouchEvent)) return true;
        return super.dispatchTouchEvent(ev);
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("tab", currentTab);
    }

    private void showTab(int tab) {
        currentTab = tab;
        tabGeneral.setSelected(tab == 0);
        tabPlayer.setSelected(tab == 1);
        tabAdvanced.setSelected(tab == 2);
        content.removeAllViews();
        if (tab == 0) buildGeneral(); else if (tab == 1) buildPlayer(); else buildAdvanced();
        // Subir desde el contenido vuelve a la pestaña activa (no a otra).
        int activeId = (tab == 0 ? tabGeneral : tab == 1 ? tabPlayer : tabAdvanced).getId();
        pointUpTo(content, activeId);
    }

    private void pointUpTo(ViewGroup group, int id) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View c = group.getChildAt(i);
            if (c.isFocusable()) {
                c.setNextFocusUpId(id);
                return;
            }
            if (c instanceof ViewGroup && c.getVisibility() == View.VISIBLE) {
                // Primer elemento enfocable dentro de un contenedor.
                ViewGroup g = (ViewGroup) c;
                for (int k = 0; k < g.getChildCount(); k++) {
                    if (g.getChildAt(k).isFocusable()) {
                        g.getChildAt(k).setNextFocusUpId(id);
                        return;
                    }
                }
            }
        }
    }

    // ---------------- General ----------------

    private void buildGeneral() {
        content.addView(section(R.string.settings_section_interface));
        TextView[] langValue = new TextView[1];
        View langRow = valueRow(R.string.settings_language_title, languageLabel(), v -> {
            String[] labels = {getString(R.string.language_auto), getString(R.string.language_es),
                    getString(R.string.language_en), getString(R.string.language_pt)};
            String[] tags = {"", "es", "en", "pt"};
            int checked = 0;
            LocaleListCompat cur = AppCompatDelegate.getApplicationLocales();
            if (!cur.isEmpty() && cur.get(0) != null) {
                for (int i = 1; i < tags.length; i++) {
                    if (tags[i].equals(cur.get(0).getLanguage())) checked = i;
                }
            }
            com.directomp3.ui.Modals.list(this, getString(R.string.settings_language_title))
                    .items(checkedLabels(labels, checked))
                    .focusIndex(checked)
                    .wrap()
                    .onPick(which -> AppCompatDelegate.setApplicationLocales(tags[which].isEmpty()
                            ? LocaleListCompat.getEmptyLocaleList()
                            : LocaleListCompat.forLanguageTags(tags[which])))
                    .show();
        }, langValue);
        hinted(langRow, R.string.settings_language_title, R.string.settings_hint_language);
        content.addView(langRow);

        TextView[] hudValue = new TextView[1];
        float[] scales = {0.8f, 1f, 1.2f};
        String[] hudLabels = {getString(R.string.hud_small), getString(R.string.hud_normal),
                getString(R.string.hud_large)};
        int hudIndex = 1;
        for (int i = 0; i < scales.length; i++) {
            if (Math.abs(scales[i] - settings.getHudScale()) < 0.01f) hudIndex = i;
        }
        final int checkedHud = hudIndex;
        // Se aplica al momento: la pantalla principal (detrás) se recrea al cambiar la preferencia.
        View hudRow = valueRow(R.string.settings_hud_title, hudLabels[hudIndex], v ->
                com.directomp3.ui.Modals.list(this, getString(R.string.settings_hud_title))
                        .items(checkedLabels(hudLabels, checkedHud))
                        .focusIndex(checkedHud)
                        .wrap()
                        .onPick(which -> {
                            if (which == checkedHud) return;
                            settings.setHudScale(scales[which]);
                            recreate();
                        })
                        .show(), hudValue);
        hinted(hudRow, R.string.settings_hud_title, R.string.settings_hint_hud);
        content.addView(hudRow);

        // Función rápida: el botón de cada fila (salvo en Canciones). Solo se ofrecen las
        // acciones que funcionan ahora (otro proveedor y descargar dependen de Avanzado).
        TextView[] quickValue = new TextView[1];
        View quickRow = valueRow(R.string.settings_quick_title, quickLabel(settings.getQuickAction()), v -> {
            java.util.List<String> ids = new java.util.ArrayList<>();
            for (String q : AppSettings.QUICK_ACTIONS) {
                if (AppSettings.QUICK_OTHER_PROVIDER.equals(q) && !settings.isOnlineSearchEnabled()) continue;
                if (AppSettings.QUICK_DOWNLOAD.equals(q)
                        && !(settings.isOnlineSearchEnabled() && settings.isDownloadsEnabled())) continue;
                ids.add(q);
            }
            String[] labels = new String[ids.size()];
            int checked = 0;
            for (int i = 0; i < ids.size(); i++) {
                labels[i] = quickLabel(ids.get(i));
                if (ids.get(i).equals(settings.getQuickAction())) checked = i;
            }
            com.directomp3.ui.Modals.list(this, getString(R.string.settings_quick_title))
                    .items(checkedLabels(labels, checked))
                    .focusIndex(checked)
                    .wrap()
                    .onPick(which -> {
                        settings.setQuickAction(ids.get(which));
                        if (quickValue[0] != null) quickValue[0].setText(labels[which]);
                    })
                    .show();
        }, quickValue);
        hinted(quickRow, R.string.settings_quick_title, R.string.settings_hint_quick);
        content.addView(quickRow);

        content.addView(section(R.string.settings_section_metadata));
        LinearLayout metaProviders = new LinearLayout(this);
        metaProviders.setOrientation(LinearLayout.VERTICAL);
        content.addView(toggle(R.string.settings_auto_metadata_title,
                R.string.settings_auto_metadata_desc, settings.isAutoMetadataEnabled(), on -> {
                    settings.setAutoMetadataEnabled(on);
                    metaProviders.setVisibility(on ? View.VISIBLE : View.GONE);
                }));
        metaProviders.addView(toggle(R.string.settings_meta_musicbrainz_title,
                R.string.settings_meta_musicbrainz_desc,
                settings.isMetadataProviderEnabled(AppSettings.META_PROVIDER_MUSICBRAINZ),
                on -> settings.setMetadataProviderEnabled(AppSettings.META_PROVIDER_MUSICBRAINZ, on)));
        metaProviders.addView(toggle(R.string.settings_meta_itunes_title,
                R.string.settings_meta_itunes_desc,
                settings.isMetadataProviderEnabled(AppSettings.META_PROVIDER_ITUNES),
                on -> settings.setMetadataProviderEnabled(AppSettings.META_PROVIDER_ITUNES, on)));
        metaProviders.addView(toggle(R.string.settings_meta_deezer_title,
                R.string.settings_meta_deezer_desc,
                settings.isMetadataProviderEnabled(AppSettings.META_PROVIDER_DEEZER),
                on -> settings.setMetadataProviderEnabled(AppSettings.META_PROVIDER_DEEZER, on)));
        metaProviders.setVisibility(settings.isAutoMetadataEnabled() ? View.VISIBLE : View.GONE);
        content.addView(metaProviders);
        // Antes estaba en Avanzado › Música descargada, aunque no tiene que ver con ella.
        content.addView(clickRow(R.string.settings_clear_cache_title,
                R.string.settings_clear_cache_desc, v -> {
                    MetadataRepository.clearPersistentCache(this);
                    MetadataCoordinator coordinator = new MetadataCoordinator(this);
                    coordinator.clearCache();
                    coordinator.resetAllCircuitBreakers();
                    coordinator.shutdown();
                    settings.markMetadataCacheCleared();
                    com.directomp3.ui.Notice.makeText(this, R.string.settings_cache_cleared, Toast.LENGTH_SHORT).show();
                }));

        content.addView(section(R.string.settings_section_updates));
        content.addView(toggle(R.string.settings_updates_auto_title,
                R.string.settings_updates_auto_desc, settings.isUpdateAutoCheck(),
                settings::setUpdateAutoCheck));
        View checkRow = valueRow(R.string.settings_updates_check_title, BuildConfig.VERSION_NAME,
                v -> com.directomp3.update.UpdatePrompt.checkNow(this), new TextView[1]);
        hinted(checkRow, R.string.settings_updates_check_title, R.string.settings_hint_updates_check);
        content.addView(checkRow);
    }

    // ---------------- Reproductor ----------------

    private void buildPlayer() {
        content.addView(section(R.string.settings_section_playback));
        // Transición suave entre canciones (desactivada por defecto): 5, 10 o 15 s.
        int[] secs = {0, 5, 10, 15};
        String[] labels = {getString(R.string.crossfade_off), getString(R.string.crossfade_seconds, 5),
                getString(R.string.crossfade_seconds, 10), getString(R.string.crossfade_seconds, 15)};
        int cur = 0;
        for (int i = 0; i < secs.length; i++) if (secs[i] == settings.getCrossfadeSeconds()) cur = i;
        final int[] checked = {cur};
        TextView[] fadeValue = new TextView[1];
        View fadeRow = valueRow(R.string.settings_crossfade_title, R.string.settings_crossfade_desc, labels[cur], v ->
                com.directomp3.ui.Modals.list(this, getString(R.string.settings_crossfade_title))
                        .items(checkedLabels(labels, checked[0]))
                        .focusIndex(checked[0])
                        .wrap()
                        .onPick(which -> {
                            checked[0] = which;
                            settings.setCrossfadeSeconds(secs[which]);
                            if (fadeValue[0] != null) fadeValue[0].setText(labels[which]);
                        })
                        .show(), fadeValue);
        content.addView(fadeRow);
        // Controles del reproductor: ocultar automáticamente (por defecto) o alternar.
        String[] hideLabels = {getString(R.string.player_controls_auto_hide),
                getString(R.string.player_controls_toggle)};
        final int[] hideChecked = {settings.isPlayerAutoHide() ? 0 : 1};
        TextView[] hideValue = new TextView[1];
        View hideRow = valueRow(R.string.settings_player_controls_title, R.string.settings_player_controls_desc,
                hideLabels[hideChecked[0]], v ->
                com.directomp3.ui.Modals.list(this, getString(R.string.settings_player_controls_title))
                        .items(checkedLabels(hideLabels, hideChecked[0]))
                        .focusIndex(hideChecked[0])
                        .wrap()
                        .onPick(which -> {
                            hideChecked[0] = which;
                            settings.setPlayerAutoHide(which == 0);
                            if (hideValue[0] != null) hideValue[0].setText(hideLabels[which]);
                        })
                        .show(), hideValue);
        content.addView(hideRow);

        content.addView(section(R.string.settings_section_cover));
        // Cargar carátulas (antes en Avanzado).
        content.addView(toggle(R.string.settings_artwork_enabled_title,
                R.string.settings_artwork_enabled_desc, settings.isArtworkEnabled(), on -> {
                    settings.setArtworkEnabled(on);
                    ThumbnailLoader loader = ThumbnailLoader.getInstance();
                    loader.setEnabled(this, on);
                    if (!on) {
                        // Las vistas existentes deben volver inmediatamente al placeholder.
                        content.postInvalidate();
                    }
                }));
        // Orden: cada opción justo debajo de la que la controla. "Carátula a
        // pantalla completa" va en Carátula; "Fotos del artista" abre su propia sección con
        // "Disponibles sin conexión", "Carátula siempre visible" (sin pantalla completa) y
        // "Desenfocar fotos" (con "Siempre visible"). Si no aplican se muestran atenuadas
        // (no seleccionables) para que se sepa que existen; su texto dice qué requieren.
        String[] blurLabels = {getString(R.string.photo_blur_off), getString(R.string.photo_blur_1),
                getString(R.string.photo_blur_2), getString(R.string.photo_blur_3)};
        final int[] blurChecked = {settings.getPhotoBlur()};
        TextView[] blurValue = new TextView[1];
        View blurRow = valueRow(R.string.settings_photo_blur_title, R.string.settings_photo_blur_desc,
                blurLabels[blurChecked[0]], v ->
                com.directomp3.ui.Modals.list(this, getString(R.string.settings_photo_blur_title))
                        .items(checkedLabels(blurLabels, blurChecked[0]))
                        .focusIndex(blurChecked[0])
                        .wrap()
                        .onPick(which -> {
                            blurChecked[0] = which;
                            settings.setPhotoBlur(which);
                            if (blurValue[0] != null) blurValue[0].setText(blurLabels[which]);
                        })
                        .show(), blurValue);
        Runnable[] syncRef = new Runnable[1];
        View alwaysRow = toggle(R.string.settings_cover_always_title, R.string.settings_cover_always_desc,
                settings.isCoverAlwaysVisible(), on -> {
                    settings.setCoverAlwaysVisible(on);
                    syncRef[0].run();
                });
        View offlineRow = toggle(R.string.settings_dynamic_offline_title, R.string.settings_dynamic_offline_desc,
                settings.isDynamicCoverOfflineRaw(), on -> {
                    settings.setDynamicCoverOffline(on);
                    if (!on) com.directomp3.online.ArtistImages.clearSaved(this);
                });
        Runnable syncAlways = () -> {
            boolean dyn = settings.isDynamicCover();
            boolean base = !settings.isPlayerFullArt() && dyn;
            setAvailable(offlineRow, dyn);
            setAvailable(alwaysRow, base);
            setAvailable(blurRow, base && settings.isCoverAlwaysVisible());
        };
        syncRef[0] = syncAlways;
        content.addView(toggle(R.string.settings_full_art_title, R.string.settings_full_art_desc,
                settings.isPlayerFullArt(), on -> {
                    settings.setPlayerFullArt(on);
                    syncAlways.run();
                }));

        content.addView(section(R.string.settings_section_artist_photos));
        content.addView(toggle(R.string.settings_dynamic_cover_title, R.string.settings_dynamic_cover_desc,
                settings.isDynamicCover(), on -> {
                    settings.setDynamicCover(on);
                    syncAlways.run();
                }));
        content.addView(offlineRow);
        content.addView(alwaysRow);
        content.addView(blurRow);
        syncAlways.run();

        content.addView(section(R.string.settings_section_saved_images));
        // Imágenes en alta calidad al reproducir online: cuánto se conservan.
        String[] hqLabels = {getString(R.string.hq_cache_session), getString(R.string.hq_cache_100_mb),
                getString(R.string.hq_cache_300_mb), getString(R.string.hq_cache_unlimited)};
        final int[] hqChecked = {settings.getHqCacheMode(this)};
        TextView[] hqValue = new TextView[1];
        View hqRow = valueRow(R.string.settings_hq_cache_title, R.string.settings_hq_cache_desc, hqLabels[hqChecked[0]], v ->
                com.directomp3.ui.Modals.list(this, getString(R.string.settings_hq_cache_title))
                        .items(checkedLabels(hqLabels, hqChecked[0]))
                        .focusIndex(hqChecked[0])
                        .wrap()
                        .onPick(which -> {
                            hqChecked[0] = which;
                            settings.setHqCacheMode(which);
                            // Tope más bajo: recortar ya (en "sesión" se borra al salir).
                            if (which != AppSettings.HQ_CACHE_SESSION) ThumbnailLoader.purgeHqCacheAsync(this);
                            if (hqValue[0] != null) hqValue[0].setText(hqLabels[which]);
                        })
                        .show(), hqValue);
        content.addView(hqRow);

        // Calidad de lo que se guarda para verse sin conexión (carátulas y fotos del artista).
        String[] qLabels = {getString(R.string.saved_quality_low), getString(R.string.saved_quality_medium),
                getString(R.string.saved_quality_high)};
        final int[] qChecked = {settings.getSavedImageQuality()};
        TextView[] qValue = new TextView[1];
        View qRow = valueRow(R.string.settings_saved_quality_title, R.string.settings_saved_quality_desc, qLabels[qChecked[0]], v ->
                com.directomp3.ui.Modals.list(this, getString(R.string.settings_saved_quality_title))
                        .items(checkedLabels(qLabels, qChecked[0]))
                        .focusIndex(qChecked[0])
                        .wrap()
                        .onPick(which -> {
                            qChecked[0] = which;
                            settings.setSavedImageQuality(which);
                            if (qValue[0] != null) qValue[0].setText(qLabels[which]);
                        })
                        .show(), qValue);
        content.addView(qRow);
    }

    @NonNull
    private String quickLabel(@NonNull String q) {
        switch (q) {
            case AppSettings.QUICK_PLAY_NEXT: return getString(R.string.menu_play_next);
            case AppSettings.QUICK_QUEUE: return getString(R.string.menu_add_queue);
            case AppSettings.QUICK_PLAYLIST: return getString(R.string.menu_add_playlist);
            case AppSettings.QUICK_OTHER_PROVIDER: return getString(R.string.menu_other_provider);
            case AppSettings.QUICK_DOWNLOAD: return getString(R.string.menu_download);
            default: return getString(R.string.favorite_action);
        }
    }

    private String languageLabel() {
        LocaleListCompat cur = AppCompatDelegate.getApplicationLocales();
        if (cur.isEmpty() || cur.get(0) == null) return getString(R.string.language_auto);
        switch (cur.get(0).getLanguage()) {
            case "es": return getString(R.string.language_es);
            case "en": return getString(R.string.language_en);
            case "pt": return getString(R.string.language_pt);
            default: return getString(R.string.language_auto);
        }
    }

    // ---------------- Avanzado ----------------

    private void buildAdvanced() {
        content.addView(section(R.string.settings_section_online));
        LinearLayout onlineBox = new LinearLayout(this);
        onlineBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(toggle(R.string.settings_online_enabled_title,
                R.string.settings_online_enabled_desc, settings.isOnlineSearchEnabled(), on -> {
                    settings.setOnlineSearchEnabled(on);
                    onlineBox.setVisibility(on ? View.VISIBLE : View.GONE);
                }));
        onlineBox.addView(toggle(R.string.settings_provider_youtube_title,
                R.string.settings_provider_youtube_desc,
                settings.isOnlineProviderEnabled(AppSettings.ONLINE_PROVIDER_YOUTUBE),
                on -> settings.setOnlineProviderEnabled(AppSettings.ONLINE_PROVIDER_YOUTUBE, on)));
        onlineBox.addView(toggle(R.string.settings_provider_soundcloud_title,
                R.string.settings_provider_soundcloud_desc,
                settings.isOnlineProviderEnabled(AppSettings.ONLINE_PROVIDER_SOUNDCLOUD),
                on -> settings.setOnlineProviderEnabled(AppSettings.ONLINE_PROVIDER_SOUNDCLOUD, on)));
        onlineBox.addView(toggle(R.string.settings_provider_bandcamp_title,
                R.string.settings_provider_bandcamp_desc,
                settings.isOnlineProviderEnabled(AppSettings.ONLINE_PROVIDER_BANDCAMP),
                on -> settings.setOnlineProviderEnabled(AppSettings.ONLINE_PROVIDER_BANDCAMP, on)));

        TextView[] prefValue = new TextView[1];
        View prefRow = valueRow(R.string.settings_preferred_title, providerLabel(
                settings.getPreferredOnlineProvider()), v -> {
            // Ajustado al contenido; foco en el proveedor elegido; "Ninguno" abajo a la
            // izquierda, junto a Cerrar.
            String[] ids = {AppSettings.ONLINE_PROVIDER_YOUTUBE, AppSettings.ONLINE_PROVIDER_SOUNDCLOUD,
                    AppSettings.ONLINE_PROVIDER_BANDCAMP};
            String[] labels = {"YouTube", "SoundCloud", "Bandcamp"};
            String cur = settings.getPreferredOnlineProvider();
            int checked = -1;
            for (int i = 0; i < ids.length; i++) if (ids[i].equals(cur)) checked = i;
            boolean none = checked < 0;
            com.directomp3.ui.Modals.ListBuilder lb = com.directomp3.ui.Modals.list(this,
                            getString(R.string.settings_preferred_title))
                    .items(checkedLabels(labels, checked))
                    .focusIndex(Math.max(0, checked))
                    .wrap()
                    .onPick(which -> {
                        settings.setPreferredOnlineProvider(ids[which]);
                        if (prefValue[0] != null) prefValue[0].setText(labels[which]);
                    })
                    .startAction((none ? "✓  " : "") + getString(R.string.provider_none), () -> {
                        settings.setPreferredOnlineProvider(AppSettings.PROVIDER_NONE);
                        if (prefValue[0] != null) prefValue[0].setText(R.string.provider_none);
                    });
            if (none) lb.focusStart();
            lb.show();
        }, prefValue);
        hinted(prefRow, R.string.settings_preferred_title, R.string.settings_preferred_desc);
        onlineBox.addView(prefRow);
        onlineBox.addView(section(R.string.settings_section_downloads));
        onlineBox.addView(toggle(R.string.advanced_downloads_title,
                R.string.advanced_downloads_desc, settings.isDownloadsEnabled(),
                settings::setDownloadsEnabled));
        onlineBox.setVisibility(settings.isOnlineSearchEnabled() ? View.VISIBLE : View.GONE);
        content.addView(onlineBox);
        // Estado de los workers de carátulas: abajo, encima de "Música descargada".
        content.addView(section(R.string.settings_section_artwork));
        LinearLayout artStatus = rowShell();
        artStatus.setOrientation(LinearLayout.VERTICAL);
        artStatus.setPadding(dp(14), dp(4), dp(14), dp(4));
        ThumbnailLoader loader = ThumbnailLoader.getInstance();
        java.util.List<String[]> artLines = java.util.Arrays.asList(
                new String[]{getString(R.string.artwork_workers_configured),
                        String.valueOf(loader.getConfiguredWorkers())},
                new String[]{getString(R.string.artwork_workers_active),
                        String.valueOf(loader.getActiveWorkers())},
                new String[]{getString(R.string.artwork_tasks_pending),
                        String.valueOf(loader.getPendingTasks())});
        for (int i = 0; i < artLines.size(); i++) {
            if (i > 0) {
                View sep = new View(this);
                sep.setBackgroundColor(0x33FFFFFF);
                artStatus.addView(sep, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1) / 2 + 1)));
            }
            LinearLayout line = new LinearLayout(this);
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.setPadding(0, dp(8), 0, dp(8));
            TextView label = new TextView(this);
            label.setText(artLines.get(i)[0]);
            label.setTextSize(16);
            label.setTextColor(getColorStateList(R.color.item_text));
            applyFont(label, false);
            line.addView(label, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView value = new TextView(this);
            value.setText(artLines.get(i)[1]);
            value.setTextSize(16);
            value.setTextColor(getColorStateList(R.color.value_text));
            applyFont(value, false);
            line.addView(value);
            artStatus.addView(line);
        }
        content.addView(artStatus);

        addStorageSection();
    }

    /**
     * Música descargada: espacio usado › espacio disponible › pistas › carátulas › carpeta.
     */
    private void addStorageSection() {
        content.addView(section(R.string.settings_section_storage));
        java.io.File dir = com.directomp3.data.DownloadHelper.getDownloadDir();
        int audioCount = 0;
        long audioBytes = 0;
        java.io.File[] files = dir.listFiles();
        if (files != null) {
            for (java.io.File f : files) {
                if (f.isFile() && f.getName().matches("(?i).+\\.(m4a|mp3|opus|ogg|webm|flac|wav|aac)$")) {
                    audioCount++;
                    audioBytes += f.length();
                }
            }
        }
        int coverCount = 0;
        java.io.File coverDir = com.directomp3.data.DownloadHelper.getCoverDir(this);
        java.io.File[] covers = coverDir == null ? null : coverDir.listFiles();
        if (covers != null) coverCount = covers.length;
        long free = -1;
        try {
            java.io.File base = dir.exists() ? dir : android.os.Environment.getExternalStorageDirectory();
            free = new android.os.StatFs(base.getAbsolutePath()).getAvailableBytes();
        } catch (Exception ignored) { }
        // Un solo elemento con todas las cifras, separadas por líneas finas.
        LinearLayout card = rowShell();
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(4), dp(14), dp(4));
        java.util.List<String[]> lines = new java.util.ArrayList<>();
        lines.add(new String[]{getString(R.string.storage_size),
                android.text.format.Formatter.formatShortFileSize(this, audioBytes)});
        if (free >= 0) {
            lines.add(new String[]{getString(R.string.storage_free),
                    android.text.format.Formatter.formatShortFileSize(this, free)});
        }
        lines.add(new String[]{getString(R.string.storage_files), String.valueOf(audioCount)});
        lines.add(new String[]{getString(R.string.storage_covers), String.valueOf(coverCount)});
        lines.add(new String[]{getString(R.string.storage_folder), "Music/directo-mp3"});
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) {
                View sep = new View(this);
                sep.setBackgroundColor(0x33FFFFFF);
                card.addView(sep, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        Math.max(1, dp(1) / 2 + 1)));
            }
            LinearLayout line = new LinearLayout(this);
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.setDuplicateParentStateEnabled(true);
            line.setPadding(0, dp(8), 0, dp(8));
            TextView l = new TextView(this);
            l.setText(lines.get(i)[0]);
            l.setTextSize(16);
            l.setTextColor(getColorStateList(R.color.item_text));
            l.setDuplicateParentStateEnabled(true);
            applyFont(l, false);
            line.addView(l, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView v = new TextView(this);
            v.setText(lines.get(i)[1]);
            v.setTextSize(16);
            v.setTextColor(getColorStateList(R.color.value_text));
            v.setDuplicateParentStateEnabled(true);
            applyFont(v, false);
            line.addView(v);
            card.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        hinted(card, R.string.settings_section_storage, R.string.settings_hint_storage);
        content.addView(card);

        content.addView(clickRow(R.string.settings_clear_artwork_title,
                R.string.settings_clear_artwork_desc, v -> {
                    ThumbnailLoader.getInstance().clearArtworkStorage(this);
                    com.directomp3.ui.Notice.makeText(this,
                            R.string.settings_artwork_cleared, Toast.LENGTH_SHORT).show();
                }));

        View aboutRow = clickRow(
                R.string.settings_about_title,
                R.string.settings_hint_about,
                v -> showAbout(false)
        );
        content.addView(aboutRow);
    }

    /** Etiquetas con ✓ en la opción actual (selectores de idioma, tamaño, proveedor). */
    private static java.util.List<String> checkedLabels(String[] labels, int checked) {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (int i = 0; i < labels.length; i++) out.add((i == checked ? "✓  " : "     ") + labels[i]);
        return out;
    }

    private String providerLabel(String id) {
        if (AppSettings.ONLINE_PROVIDER_YOUTUBE.equals(id)) return "YouTube";
        if (AppSettings.ONLINE_PROVIDER_SOUNDCLOUD.equals(id)) return "SoundCloud";
        if (AppSettings.ONLINE_PROVIDER_BANDCAMP.equals(id)) return "Bandcamp";
        return getString(R.string.provider_none);
    }

    // ---------------- Acerca de (modal) ----------------

    private void showAbout(boolean finishOnDismiss) {
        boolean compact = isCompactWidth();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(getColor(R.color.surface));
        LinearLayout inner = new LinearLayout(this);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setPadding(dp(compact ? 16 : 28), dp(compact ? 14 : 18), dp(compact ? 16 : 28), dp(compact ? 10 : 12));
        box.addView(inner);

        // Pestañas: Información | Enlaces | Créditos (cambian al enfocarlas)
        LinearLayout tabs = new LinearLayout(this);
        tabs.setBaselineAligned(false);
        Button tInfo = tab(R.string.about_tab_info);
        Button tLinks = tab(R.string.about_tab_links);
        Button tCredits = tab(R.string.about_tab_credits);
        Button[] all = {tInfo, tLinks, tCredits};
        for (int i = 0; i < all.length; i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(44), 1f);
            if (i > 0) lp.leftMargin = dp(8);
            tabs.addView(all[i], lp);
        }
        for (Button b : all) b.setId(View.generateViewId());
        if (!compact) {
            tCredits.setNextFocusRightId(tCredits.getId());
        }
        inner.addView(tabs);

        // Mismo alto en las tres secciones (el de la más alta, Enlaces), contenido centrado.
        FrameLayout page = new FrameLayout(this);
        int pageH = aboutPageHeight();
        inner.addView(page, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, pageH));

        // Barra inferior estándar de los modales (como "Restablecer todo"): RESTABLECER TODO
        // (izquierda) ··· Cerrar (derecha). Al restablecer solo se llega desde Cerrar con la
        // flecha izquierda (bajar desde las pestañas va a Cerrar).
        // Borde que separa el contenido de los botones inferiores.
        View sep = new View(this);
        sep.setBackgroundColor(0xFF3A2D36);
        LinearLayout.LayoutParams sepLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        sepLp.topMargin = dp(8);
        box.addView(sep, sepLp);
        LinearLayout bottom = com.directomp3.ui.Modals.bar(this);
        Button reset = barButton(R.string.reset_all_btn);
        bottom.addView(reset, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)));
        bottom.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        Button close = barButton(R.string.about_close);
        bottom.addView(close, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)));
        box.addView(bottom, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (!compact) {
            close.setNextFocusLeftId(reset.getId());
            close.setNextFocusRightId(close.getId());
            close.setNextFocusDownId(close.getId());
            reset.setNextFocusRightId(close.getId());
            reset.setNextFocusLeftId(reset.getId());
            reset.setNextFocusDownId(reset.getId());
        }
        reset.setOnClickListener(v -> com.directomp3.ui.Modals.confirm(this,
                getString(R.string.reset_all_title), getString(R.string.reset_all_warn),
                getString(R.string.reset_all_confirm), this::resetEverything)
                .cancelOnTouchOutside(false));

        int[] current = {-1};
        java.util.function.IntConsumer show = idx -> {
            if (current[0] == idx) return;
            current[0] = idx;
            for (int i = 0; i < all.length; i++) all[i].setSelected(i == idx);
            page.removeAllViews();
            page.addView(idx == 0 ? aboutInfo() : idx == 1 ? aboutLinks() : aboutCredits());
            if (!compact) {
                close.setNextFocusUpId(all[idx].getId());
                reset.setNextFocusUpId(all[idx].getId());
                for (Button b : all) b.setNextFocusDownId(close.getId());
            }
        };

        for (int i = 0; i < all.length; i++) {
            final int idx = i;

            if (!compact) {
                all[i].setOnFocusChangeListener((v, f) -> {
                    if (f) show.accept(idx);
                });
                tCredits.setNextFocusRightId(tCredits.getId());
            }

            all[i].setOnClickListener(v -> show.accept(idx));
        }
        if (!compact) {
            tCredits.setOnKeyListener((v, code, ev) -> {
                if (ev.getAction() != android.view.KeyEvent.ACTION_DOWN || current[0] != 2) return false;
                if (code != android.view.KeyEvent.KEYCODE_DPAD_DOWN &&
                        code != android.view.KeyEvent.KEYCODE_DPAD_UP) return false;
                View c = page.getChildCount() > 0 ? page.getChildAt(0) : null;
                if (!(c instanceof ScrollView)) return false;
                int dir = code == android.view.KeyEvent.KEYCODE_DPAD_DOWN ? 1 : -1;
                if (!c.canScrollVertically(dir)) return false;
                ((ScrollView) c).smoothScrollBy(0, dir * dp(90));
                return true;
            });
        }

        show.accept(0);
        final com.directomp3.ui.BodySwipe[] aboutSwipe = new com.directomp3.ui.BodySwipe[1];
        android.app.Dialog dlg = new android.app.Dialog(this, R.style.Theme_DirectoMP3_Modal) {
            @Override
            public boolean dispatchTouchEvent(@NonNull android.view.MotionEvent ev) {
                if (aboutSwipe[0] != null && aboutSwipe[0].dispatch(ev, super::dispatchTouchEvent)) return true;
                return super.dispatchTouchEvent(ev);
            }
        };
        if (compact) {
            aboutSwipe[0] = new com.directomp3.ui.BodySwipe(page,
                    delta -> show.accept((current[0] + delta + 3) % 3));
        }
        close.setOnClickListener(v -> dlg.dismiss());
        if (finishOnDismiss) dlg.setOnDismissListener(d -> finish());
        dlg.setContentView(box);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setLayout(Math.min(dp(760),
                    Math.round(getResources().getDisplayMetrics().widthPixels * (compact ? 0.94f : 0.92f))),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dlg.show();
        if (!compact) tInfo.requestFocus();
    }

    private View aboutInfo() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        col.setPadding(0, dp(18), 0, 0);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.logo_transparent);
        logo.setAdjustViewBounds(true);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int logoW = isCompactWidth() ? ViewGroup.LayoutParams.MATCH_PARENT : dp(420);
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(logoW, dp(isCompactWidth() ? 80 : 104));
        if (isCompactWidth()) {
            logoLp.leftMargin = dp(24);
            logoLp.rightMargin = dp(24);
        }
        col.addView(logo, logoLp);
        TextView version = text(R.string.settings_version_value, 16, R.color.text2, false);
        version.setText(getString(R.string.settings_version_value,
                BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE));
        version.setGravity(Gravity.CENTER);
        col.addView(version, margin(0, 12, 0, 0));
        TextView lic = text(R.string.about_license, 16, R.color.text, false);
        lic.setGravity(Gravity.CENTER);
        col.addView(lic, margin(0, 4, 0, 0));
        TextView disc = text(R.string.about_disclaimer, 14, R.color.text2, false);
        disc.setGravity(Gravity.CENTER);
        col.addView(disc, margin(24, 16, 24, 0));
        return centered(col);
    }

    private View aboutCredits() {
        ScrollView sv = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, dp(8), 0, dp(8));
        col.addView(text(R.string.about_credits_title, 18, R.color.accent, true));
        col.addView(text(R.string.about_credits_body, 16, R.color.text2, false), margin(0, 8, 0, 0));
        // Fotos de la Portada dinámica: el reproductor no lleva texto encima, así que el crédito
        // de cada foto mostrada (autor · licencia · archivo) va aquí.
        col.addView(text(R.string.about_photos_title, 18, R.color.accent, true), margin(0, 16, 0, 0));
        java.util.List<com.directomp3.online.ArtistImages.Image> shown =
                com.directomp3.online.ArtistImages.shown();
        StringBuilder sb = new StringBuilder(getString(R.string.about_photos_body));
        if (shown.isEmpty()) {
            sb.append("\n\n").append(getString(R.string.about_photos_none));
        } else {
            sb.append("\n");
            for (com.directomp3.online.ArtistImages.Image img : shown) {
                sb.append("\n• ").append(img.author.isEmpty() ? "?" : img.author)
                        .append(" · ").append(img.license.isEmpty() ? "?" : img.license)
                        .append(" · ").append(img.file);
            }
        }
        TextView photos = text(R.string.about_photos_body, 14, R.color.text2, false);
        photos.setText(sb.toString());
        col.addView(photos, margin(0, 8, 0, 0));
        sv.addView(col);
        sv.setFillViewport(false);
        sv.setVerticalScrollBarEnabled(true);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        sv.setLayoutParams(lp);
        return sv;
    }

    private View aboutLinks() {
        boolean compact = isCompactWidth();
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, dp(14), 0, 0);
        col.addView(text(R.string.about_support_title, 18, R.color.accent, true));
        // Primero el repositorio de Directo MP3; después los de apoyo a NewPipe.
        if (!compact) {
            int size = dp(170);
            LinearLayout grid = new LinearLayout(this);
            grid.setOrientation(LinearLayout.HORIZONTAL);
            grid.addView(qrCell(R.drawable.qr_repo, R.string.about_qr_repo, URL_REPO, size, dp(220)), cellParams());
            grid.addView(qrCell(R.drawable.qr_extractor, R.string.about_qr_extractor, URL_EXTRACTOR, size, dp(220)), cellParams());
            grid.addView(qrCell(R.drawable.qr_newpipe, R.string.about_qr_newpipe, URL_NEWPIPE, size, dp(220)), cellParams());
            col.addView(grid, margin(0, 12, 0, 0));
            return centered(col);
        }
        // Móvil: sin QR (se está en el mismo teléfono); filas con ícono que abren el enlace.
        // Los dos repositorios juntos; el donativo a NewPipe al final.
        col.addView(linkRow(R.drawable.ic_github, R.string.about_qr_repo, URL_REPO), margin(0, 12, 0, 0));
        col.addView(linkRow(R.drawable.ic_github, R.string.about_qr_extractor, URL_EXTRACTOR), margin(0, 8, 0, 0));
        col.addView(linkRow(R.drawable.ic_mdi_heart, R.string.about_qr_newpipe, URL_NEWPIPE), margin(0, 8, 0, 8));
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(true);
        sv.addView(col);
        sv.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return sv;
    }

    /** Fila de enlace (móvil): ícono, título y dirección; abre el navegador. */
    private View linkRow(int iconRes, @StringRes int titleRes, String url) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(R.drawable.selector_row_fill);
        row.setPadding(dp(14), dp(10), dp(14), dp(10));
        row.setMinimumHeight(dp(56));
        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setColorFilter(getColor(R.color.text));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(28), dp(28));
        ilp.setMarginEnd(dp(14));
        row.addView(icon, ilp);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(text(titleRes, 15, R.color.text, false));
        TextView u = new TextView(this);
        u.setText(url);
        u.setTextSize(12);
        u.setTextColor(getColor(R.color.accent));
        u.setSingleLine(true);
        u.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        applyFont(u, false);
        texts.addView(u);
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        android.content.Intent open = new android.content.Intent(android.content.Intent.ACTION_VIEW,
                android.net.Uri.parse("https://" + url));
        row.setClickable(true);
        row.setFocusable(true);
        row.setOnClickListener(v -> {
            try {
                startActivity(open);
            } catch (android.content.ActivityNotFoundException ignored) { }
        });
        return row;
    }

    /** Alto fijo de las páginas de "Acerca de" (el de la más alta, Enlaces). */
    private int aboutPageHeight() {
        return isCompactWidth()
                ? Math.min(dp(360), Math.round(getResources().getDisplayMetrics().heightPixels * 0.52f))
                : dp(272);
    }

    private static final String URL_REPO = "github.com/orymizak/directo-mp3";
    private static final String URL_NEWPIPE = "newpipe.net/donate";
    private static final String URL_EXTRACTOR = "github.com/TeamNewPipe/NewPipeExtractor";

    /** La página ocupa el alto fijo del modal y su contenido queda centrado en vertical. */
    private View centered(View v) {
        v.setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL));
        return v;
    }

    /**
     * RESTABLECER TODO (como directo-tv): borra favoritos, playlists, historial, búsquedas,
     * cola guardada, cachés y configuración, y reinicia la app. La música descargada se queda.
     */
    private void resetEverything() {
        try {
            stopService(new android.content.Intent(this, com.directomp3.player.MusicService.class));
        } catch (Exception ignored) { }
        // Música y carátulas descargadas por la app: solo su carpeta (Music/directo-mp3) y covers/.
        // Nada fuera de ellas (la música propia del usuario no se toca).
        deleteAppDownloads();
        java.io.File prefsDir = new java.io.File(getApplicationInfo().dataDir, "shared_prefs");
        java.io.File[] files = prefsDir.listFiles();
        if (files != null) {
            for (java.io.File f : files) {
                String name = f.getName();
                if (!name.endsWith(".xml")) continue;
                getSharedPreferences(name.substring(0, name.length() - 4), MODE_PRIVATE).edit().clear().commit();
            }
        }
        try {
            MetadataRepository.clearPersistentCache(this);
            ThumbnailLoader.getInstance().clear();
            deleteTree(getCacheDir());
        } catch (Exception ignored) { }
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList());
        getSharedPreferences(AppSettings.PREFS_NAME, MODE_PRIVATE).edit()
                .putBoolean(AppSettings.KEY_JUST_RESET, true).commit();
        android.content.Intent restart = android.content.Intent.makeRestartActivityTask(
                new android.content.ComponentName(this, com.directomp3.MainActivity.class));
        startActivity(restart);
        Runtime.getRuntime().exit(0);
    }

    private void deleteAppDownloads() {
        java.io.File dir = com.directomp3.data.DownloadHelper.getDownloadDir();
        java.io.File[] files = dir.listFiles();
        if (files != null) {
            for (java.io.File f : files) {
                if (!f.isFile()) continue;
                try {
                    // Quitar también su entrada de la biblioteca de Android.
                    getContentResolver().delete(android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                            android.provider.MediaStore.MediaColumns.DATA + "=?",
                            new String[]{f.getAbsolutePath()});
                } catch (Exception ignored) { }
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        }
        java.io.File covers = com.directomp3.data.DownloadHelper.getCoverDir(this);
        if (covers != null) deleteTree(covers);
        java.io.File partial = getExternalFilesDir("partial");
        if (partial != null) deleteTree(partial);
    }

    private static void deleteTree(java.io.File f) {
        if (f == null || !f.exists()) return;
        java.io.File[] kids = f.listFiles();
        if (kids != null) for (java.io.File k : kids) {
            if (k.isDirectory()) deleteTree(k);
            //noinspection ResultOfMethodCallIgnored
            k.delete();
        }
    }

    private LinearLayout.LayoutParams cellParams() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    }

    private View qrCell(int qrRes, @StringRes int captionRes, String url, int sizePx, int textMaxPx) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        cell.setPadding(dp(6), 0, dp(6), 0);
        // La celda toma el ancho del texto (no solo el del QR), para que no se corte.
        cell.setMinimumWidth(textMaxPx);
        ImageView qr = new ImageView(this);
        qr.setImageResource(qrRes);
        qr.setContentDescription(url);
        qr.setScaleType(ImageView.ScaleType.FIT_CENTER);
        cell.addView(qr, new LinearLayout.LayoutParams(sizePx, sizePx));
        TextView cap = text(captionRes, 13, R.color.text, false);
        cap.setGravity(Gravity.CENTER);
        cap.setMaxWidth(textMaxPx);
        cell.addView(cap, margin(0, 6, 0, 0));
        TextView u = new TextView(this);
        u.setText(url);
        u.setTextSize(11);
        u.setGravity(Gravity.CENTER);
        u.setTextColor(getColor(R.color.text2));
        u.setMaxWidth(textMaxPx);
        u.setSingleLine(true);
        u.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        applyFont(u, false);
        cell.addView(u);
        // QR y enlace se pueden tocar (abren el navegador). Solo si hay uno instalado (en
        // la TV puede no haberlo): sin navegador no parece un botón. Sin foco D-pad: en la TV
        // los QR son para escanearlos con el teléfono.
        android.content.Intent open = new android.content.Intent(android.content.Intent.ACTION_VIEW,
                android.net.Uri.parse("https://" + url));
        if (open.resolveActivity(getPackageManager()) != null) {
            u.setTextColor(getColor(R.color.accent));
            u.setPaintFlags(u.getPaintFlags() | android.graphics.Paint.UNDERLINE_TEXT_FLAG);
            android.util.TypedValue tv = new android.util.TypedValue();
            getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
            cell.setBackgroundResource(tv.resourceId);
            cell.setClickable(true);
            cell.setFocusable(false);
            cell.setOnClickListener(v -> {
                try {
                    startActivity(open);
                } catch (android.content.ActivityNotFoundException ignored) { }
            });
        }
        return cell;
    }

    // ---------------- Constructores de UI ----------------

    private interface Toggled { void onChange(boolean on); }

    /** Fila disponible o atenuada (no se enfoca ni se pulsa, pero sigue a la vista). */
    private static void setAvailable(@NonNull View row, boolean available) {
        row.setAlpha(available ? 1f : 0.38f);
        row.setFocusable(available);
        row.setClickable(available);
        row.setEnabled(available);
        if (row instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) row;
            for (int i = 0; i < g.getChildCount(); i++) g.getChildAt(i).setEnabled(available);
        }
    }

    /**
     * Móvil: descripción breve bajo el título (las filas no crecen). En TV la larga va en el
     * panel lateral. Sin versión breve se usa la normal.
     */
    @StringRes
    private static int shortDesc(@StringRes int desc) {
        int[][] pairs = {
                {R.string.settings_artwork_enabled_desc, R.string.settings_artwork_enabled_desc_short},
                {R.string.settings_crossfade_desc, R.string.settings_crossfade_desc_short},
                {R.string.settings_full_art_desc, R.string.settings_full_art_desc_short},
                {R.string.settings_dynamic_cover_desc, R.string.settings_dynamic_cover_desc_short},
                {R.string.settings_dynamic_offline_desc, R.string.settings_dynamic_offline_desc_short},
                {R.string.settings_cover_always_desc, R.string.settings_cover_always_desc_short},
                {R.string.settings_photo_blur_desc, R.string.settings_photo_blur_desc_short},
                {R.string.settings_hq_cache_desc, R.string.settings_hq_cache_desc_short},
                {R.string.settings_saved_quality_desc, R.string.settings_saved_quality_desc_short},
                {R.string.settings_clear_artwork_desc, R.string.settings_clear_artwork_desc_short},
                {R.string.settings_updates_auto_desc, R.string.settings_updates_auto_desc_short},
                {R.string.settings_meta_musicbrainz_desc, R.string.settings_meta_musicbrainz_desc_short},
                {R.string.settings_auto_metadata_desc, R.string.settings_auto_metadata_desc_short},
                {R.string.settings_meta_itunes_desc, R.string.settings_meta_itunes_desc_short},
                {R.string.settings_meta_deezer_desc, R.string.settings_meta_deezer_desc_short},
                {R.string.settings_provider_youtube_desc, R.string.settings_provider_youtube_desc_short},
                {R.string.settings_provider_soundcloud_desc, R.string.settings_provider_soundcloud_desc_short},
                {R.string.settings_provider_bandcamp_desc, R.string.settings_provider_bandcamp_desc_short},
                {R.string.advanced_downloads_desc, R.string.advanced_downloads_desc_short}};
        for (int[] p : pairs) if (p[0] == desc) return p[1];
        return desc;
    }

    private View toggle(@StringRes int titleRes, @StringRes int descRes, boolean checked, Toggled cb) {
        SwitchCompat sw = new SwitchCompat(this);
        sw.setChecked(checked);
        sw.setClickable(false);
        sw.setFocusable(false);
        LinearLayout row = rowShell();
        View label = isCompactWidth() && descRes != 0
                ? titleDesc(getString(titleRes), getString(shortDesc(descRes)))
                : titleOnly(getString(titleRes));
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        llp.setMarginEnd(dp(8));
        row.addView(label, llp);
        row.addView(sw);
        hinted(row, titleRes, descRes);
        row.setOnClickListener(v -> {
            sw.setChecked(!sw.isChecked());
            cb.onChange(sw.isChecked());
        });
        return row;
    }

    private View clickRow(@StringRes int titleRes, @StringRes int descRes, View.OnClickListener l) {
        LinearLayout row = rowShell();
        View label = isCompactWidth() && descRes != 0
                ? titleDesc(getString(titleRes), getString(shortDesc(descRes)))
                : titleOnly(getString(titleRes));
        row.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.setOnClickListener(l);
        hinted(row, titleRes, descRes);
        return row;
    }

    /** Fila con valor y descripción: en pantallas estrechas la descripción va bajo el título. */
    private View valueRow(@StringRes int titleRes, @StringRes int descRes, String value,
            View.OnClickListener l, TextView[] out) {
        View row = valueRow(titleRes, value, l, out);
        if (isCompactWidth()) {
            LinearLayout r = (LinearLayout) row;
            View old = r.getChildAt(0);
            r.removeViewAt(0);
            r.addView(titleDesc(getString(titleRes), getString(shortDesc(descRes))), 0, old.getLayoutParams());
        }
        hinted(row, titleRes, descRes);
        return row;
    }

    private View valueRow(@StringRes int titleRes, String value, View.OnClickListener l, TextView[] out) {
        LinearLayout row = rowShell();
        TextView t = text(titleRes, 18, R.color.text, false);
        t.setTextColor(getColorStateList(R.color.item_text));
        t.setDuplicateParentStateEnabled(true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.setMarginEnd(dp(8));
        row.addView(t, tlp);
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(16);
        v.setTextColor(getColorStateList(R.color.value_text));
        v.setDuplicateParentStateEnabled(true);
        applyFont(v, false);
        row.addView(v);
        out[0] = v;
        row.setOnClickListener(l);
        return row;
    }

    private LinearLayout rowShell() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(R.drawable.selector_card);
        row.setFocusable(true);
        row.setClickable(true);
        row.setPadding(dp(14), dp(12), dp(14), dp(12));
        row.setLayoutParams(margin(0, 0, 0, 8));
        return row;
    }

    private View titleOnly(String title) {
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(18);
        t.setTextColor(getColorStateList(R.color.item_text));
        t.setDuplicateParentStateEnabled(true);
        applyFont(t, false);
        return t;
    }

    private View titleDesc(String title, String desc) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setDuplicateParentStateEnabled(true);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(18);
        t.setTextColor(getColorStateList(R.color.item_text));
        t.setDuplicateParentStateEnabled(true);
        applyFont(t, false);
        TextView d = new TextView(this);
        d.setText(desc);
        d.setTextSize(14);
        d.setTextColor(getColorStateList(R.color.item_text2));
        d.setDuplicateParentStateEnabled(true);
        applyFont(d, false);
        col.addView(t);
        col.addView(d);
        return col;
    }

    private View section(@StringRes int res) {
        TextView t = text(res, 16, R.color.accent, true);
        t.setLayoutParams(margin(0, 12, 0, 8));
        return t;
    }

    private Button barButton(@StringRes int res) {
        Button b = button(res);
        b.setId(View.generateViewId());
        b.setGravity(Gravity.CENTER);
        b.setTextSize(15);
        b.setMinWidth(dp(isCompactWidth() ? 88 : 110));
        b.setPadding(dp(14), dp(8), dp(14), dp(8));
        return b;
    }

    private Button tab(@StringRes int res) {
        Button b = button(res);
        b.setGravity(Gravity.CENTER);
        if (isCompactWidth()) {
            b.setTextSize(13);
            b.setPadding(dp(4), dp(8), dp(4), dp(8));
        }
        return b;
    }

    private Button button(@StringRes int res) {
        Button b = new Button(new ContextThemeWrapper(this, R.style.Widget_Directo_Button), null, 0);
        b.setText(res);
        b.setFocusable(true);
        return b;
    }

    private TextView text(@StringRes int res, int sp, int colorRes, boolean bold) {
        TextView t = new TextView(this);
        t.setText(res);
        t.setTextSize(sp);
        t.setTextColor(getColor(colorRes));
        applyFont(t, bold);
        return t;
    }

    private void applyFont(TextView t, boolean bold) {
        Typeface f = androidx.core.content.res.ResourcesCompat.getFont(this, R.font.open_sans_light);
        if (f != null) t.setTypeface(f, bold ? Typeface.BOLD : Typeface.NORMAL);
        else if (bold) t.setTypeface(null, Typeface.BOLD);
    }

    private LinearLayout.LayoutParams margin(int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.setMargins(dp(l), dp(t), dp(r), dp(b));
        return p;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
