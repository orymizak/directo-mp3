package com.directomp3.settings;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;

/**
 * Preferencias persistentes de Directo MP3 almacenadas en SharedPreferences.
 */
public class AppSettings {

    public static final String PREFS_NAME = "directo-mp3";

    public static final String PROVIDER_NONE = "none";
    public static final String ONLINE_PROVIDER_YOUTUBE = "youtube";
    public static final String ONLINE_PROVIDER_SOUNDCLOUD = "soundcloud";
    public static final String ONLINE_PROVIDER_BANDCAMP = "bandcamp";

    public static final String META_PROVIDER_MUSICBRAINZ = "MusicBrainz";
    public static final String META_PROVIDER_ITUNES = "iTunes";
    public static final String META_PROVIDER_DEEZER = "Deezer";

    private static final String KEY_ONLINE_SEARCH_ENABLED = "pref_online_search_enabled";
    private static final String KEY_ONLINE_YOUTUBE = "pref_online_youtube";
    private static final String KEY_ONLINE_SOUNDCLOUD = "pref_online_soundcloud";
    private static final String KEY_ONLINE_BANDCAMP = "pref_online_bandcamp";

    private static final String KEY_AUTO_METADATA_ENABLED = "pref_auto_metadata_enabled";
    private static final String KEY_META_MUSICBRAINZ = "pref_meta_musicbrainz";
    private static final String KEY_META_ITUNES = "pref_meta_itunes";
    private static final String KEY_META_DEEZER = "pref_meta_deezer";

    private static final String KEY_METADATA_CACHE_CLEARED_AT = "pref_metadata_cache_cleared_at";
    private static final String KEY_ADVANCED_UNLOCKED = "pref_advanced_unlocked";
    private static final String KEY_DOWNLOADS_ENABLED = "pref_downloads_enabled";

    private static final String KEY_PREFERRED_ONLINE_PROVIDER = "pref_preferred_online_provider";
    public static final String KEY_HUD_SCALE = "pref_hud_scale";
    /** Marca de "se acaba de restablecer todo" para avisar al volver a abrir. */
    public static final String KEY_JUST_RESET = "just_reset";

    private final SharedPreferences prefs;

    public AppSettings(@NonNull Context context) {
        this(context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE));
    }

    public AppSettings(@NonNull SharedPreferences prefs) {
        this.prefs = prefs;
    }

    public boolean isOnlineSearchEnabled() {
        return prefs.getBoolean(KEY_ONLINE_SEARCH_ENABLED, false);
    }

    public void setOnlineSearchEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_ONLINE_SEARCH_ENABLED, enabled).apply();
    }

    public boolean isOnlineProviderEnabled(@NonNull String providerId) {
        return prefs.getBoolean(onlineProviderKey(providerId), true);
    }

    public void setOnlineProviderEnabled(@NonNull String providerId, boolean enabled) {
        prefs.edit().putBoolean(onlineProviderKey(providerId), enabled).apply();
    }

    public boolean isAutoMetadataEnabled() {
        return prefs.getBoolean(KEY_AUTO_METADATA_ENABLED, true);
    }

    public void setAutoMetadataEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_AUTO_METADATA_ENABLED, enabled).apply();
    }

    public boolean isMetadataProviderEnabled(@NonNull String providerName) {
        return prefs.getBoolean(metadataProviderKey(providerName), true);
    }

    public void setMetadataProviderEnabled(@NonNull String providerName, boolean enabled) {
        prefs.edit().putBoolean(metadataProviderKey(providerName), enabled).apply();
    }

    public long getMetadataCacheClearedAt() {
        return prefs.getLong(KEY_METADATA_CACHE_CLEARED_AT, 0L);
    }

    public void markMetadataCacheCleared() {
        prefs.edit().putLong(KEY_METADATA_CACHE_CLEARED_AT, System.currentTimeMillis()).apply();
    }

    @NonNull
    private static String onlineProviderKey(@NonNull String providerId) {
        if (ONLINE_PROVIDER_YOUTUBE.equalsIgnoreCase(providerId)) {
            return KEY_ONLINE_YOUTUBE;
        }
        if (ONLINE_PROVIDER_SOUNDCLOUD.equalsIgnoreCase(providerId)) {
            return KEY_ONLINE_SOUNDCLOUD;
        }
        if (ONLINE_PROVIDER_BANDCAMP.equalsIgnoreCase(providerId)) {
            return KEY_ONLINE_BANDCAMP;
        }
        return "pref_online_" + providerId.toLowerCase();
    }

    /** Entrada "funcionalidades avanzadas" visible en Ajustes. Por defecto oculta. */
    public boolean isAdvancedUnlocked() {
        return prefs.getBoolean(KEY_ADVANCED_UNLOCKED, false);
    }

    public void setAdvancedUnlocked(boolean unlocked) {
        prefs.edit().putBoolean(KEY_ADVANCED_UNLOCKED, unlocked).apply();
    }

    /** Descargas de audio (botón y pulsación larga). Por defecto desactivadas. */
    public boolean isDownloadsEnabled() {
        return prefs.getBoolean(KEY_DOWNLOADS_ENABLED, false);
    }

    public void setDownloadsEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_DOWNLOADS_ENABLED, enabled).apply();
    }

    public String getPreferredOnlineProvider() {
        return prefs.getString(KEY_PREFERRED_ONLINE_PROVIDER, ONLINE_PROVIDER_YOUTUBE);
    }

    public void setPreferredOnlineProvider(@NonNull String providerId) {
        prefs.edit().putString(KEY_PREFERRED_ONLINE_PROVIDER, providerId).apply();
    }

    @NonNull
    private static String metadataProviderKey(@NonNull String providerName) {
        if (META_PROVIDER_MUSICBRAINZ.equalsIgnoreCase(providerName)) {
            return KEY_META_MUSICBRAINZ;
        }
        if (META_PROVIDER_ITUNES.equalsIgnoreCase(providerName)) {
            return KEY_META_ITUNES;
        }
        if (META_PROVIDER_DEEZER.equalsIgnoreCase(providerName)) {
            return KEY_META_DEEZER;
        }
        return "pref_meta_" + providerName.toLowerCase();
    }

    private static final String KEY_PLAYER_FULL_ART = "pref_player_full_art";

    /** Reproductor: carátula a pantalla completa (en vez de fondo desenfocado). Por defecto no. */
    public boolean isPlayerFullArt() {
        return prefs.getBoolean(KEY_PLAYER_FULL_ART, false);
    }

    public void setPlayerFullArt(boolean enabled) {
        prefs.edit().putBoolean(KEY_PLAYER_FULL_ART, enabled).apply();
    }

    private static final String KEY_DYNAMIC_COVER_LOCAL = "pref_dynamic_cover_local";

    /**
     * Portada dinámica (fotos del artista de Wikimedia Commons) también para la música local.
     * En la música online se usa siempre; para la local, por defecto no.
     */
    public boolean isDynamicCoverLocal() {
        return prefs.getBoolean(KEY_DYNAMIC_COVER_LOCAL, false);
    }

    public void setDynamicCoverLocal(boolean enabled) {
        prefs.edit().putBoolean(KEY_DYNAMIC_COVER_LOCAL, enabled).apply();
    }

    private static final String KEY_DYNAMIC_COVER_PEEK = "pref_dynamic_cover_peek";

    /**
     * Portada dinámica: dejar ver la carátula durante el fundido entre dos fotos (efecto de
     * transición). Por defecto no: la nueva foto entra encima y la anterior no se desvanece.
     */
    public boolean isDynamicCoverPeek() {
        return prefs.getBoolean(KEY_DYNAMIC_COVER_PEEK, false);
    }

    public void setDynamicCoverPeek(boolean enabled) {
        prefs.edit().putBoolean(KEY_DYNAMIC_COVER_PEEK, enabled).apply();
    }

    /** Escala de la interfaz: 0,8 pequeño, 1 normal, 1,2 grande. */
    public float getHudScale() {
        float v = prefs.getFloat(KEY_HUD_SCALE, 1f);
        return (v >= 0.7f && v <= 1.3f) ? v : 1f;
    }

    public void setHudScale(float scale) {
        prefs.edit().putFloat(KEY_HUD_SCALE, scale).apply();
    }

    private static final String KEY_CROSSFADE_SECONDS = "pref_crossfade_seconds";

    /**
     * Transición suave entre canciones, en segundos: 0 (desactivada, por defecto), 5, 10 o 15.
     * La aplica {@link com.directomp3.player.MusicService} (también con la app en segundo plano).
     */
    public int getCrossfadeSeconds() {
        int v = prefs.getInt(KEY_CROSSFADE_SECONDS, 0);
        return (v == 5 || v == 10 || v == 15) ? v : 0;
    }

    public void setCrossfadeSeconds(int seconds) {
        prefs.edit().putInt(KEY_CROSSFADE_SECONDS, seconds).apply();
    }

    // ---- Función rápida (botón de cada fila, salvo en "Canciones") ----

    public static final String QUICK_FAVORITE = "favorite";
    public static final String QUICK_PLAY_NEXT = "play_next";
    public static final String QUICK_QUEUE = "queue";
    public static final String QUICK_PLAYLIST = "playlist";
    public static final String QUICK_OTHER_PROVIDER = "other_provider";
    public static final String QUICK_DOWNLOAD = "download";
    public static final String[] QUICK_ACTIONS = {QUICK_FAVORITE, QUICK_PLAY_NEXT, QUICK_QUEUE,
            QUICK_PLAYLIST, QUICK_OTHER_PROVIDER, QUICK_DOWNLOAD};

    private static final String KEY_QUICK_ACTION = "pref_quick_action";

    /** Acción del botón rápido de las filas (por defecto, favorito). */
    @NonNull
    public String getQuickAction() {
        String v = prefs.getString(KEY_QUICK_ACTION, QUICK_FAVORITE);
        for (String q : QUICK_ACTIONS) if (q.equals(v)) return q;
        return QUICK_FAVORITE;
    }

    public void setQuickAction(@NonNull String action) {
        prefs.edit().putString(KEY_QUICK_ACTION, action).apply();
    }

    // ---- Actualizaciones (GitHub Releases) ----

    private static final String KEY_UPDATE_AUTO = "pref_update_auto";
    private static final String KEY_UPDATE_LAST_CHECK = "update_last_check";
    private static final String KEY_UPDATE_SKIPPED = "update_skipped_version";

    public boolean isUpdateAutoCheck() {
        return prefs.getBoolean(KEY_UPDATE_AUTO, true);
    }

    public void setUpdateAutoCheck(boolean enabled) {
        prefs.edit().putBoolean(KEY_UPDATE_AUTO, enabled).apply();
    }

    public long getUpdateLastCheck() {
        return prefs.getLong(KEY_UPDATE_LAST_CHECK, 0L);
    }

    public void setUpdateLastCheck(long millis) {
        prefs.edit().putLong(KEY_UPDATE_LAST_CHECK, millis).apply();
    }

    @androidx.annotation.Nullable
    public String getUpdateSkippedVersion() {
        return prefs.getString(KEY_UPDATE_SKIPPED, null);
    }

    public void setUpdateSkippedVersion(@androidx.annotation.Nullable String version) {
        prefs.edit().putString(KEY_UPDATE_SKIPPED, version).apply();
    }
}
