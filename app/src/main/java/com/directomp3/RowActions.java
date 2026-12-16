package com.directomp3;

import android.view.View;
import android.widget.ImageButton;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;
import com.directomp3.data.DownloadHelper;
import com.directomp3.data.FavoritesManager;
import com.directomp3.data.PlaylistManager;
import com.directomp3.model.Song;
import com.directomp3.online.OnlineTrack;
import com.directomp3.settings.AppSettings;
import com.directomp3.ui.Notice;
import java.util.ArrayList;
import java.util.List;

/**
 * Extraído de {@link MainActivity} (refactorización 15-12-2026): Botones de las filas, Número de descargas en curso.
 * Accede a la actividad mediante {@code host}.
 */
final class RowActions {

    final MainActivity host;

    RowActions(MainActivity host) {
        this.host = host;
    }


    // ---- Botones de las filas: función rápida, ▶ y ⬇ de la playlist ----

    /**
     * Acción del botón rápido para una canción de la lista. En "Canciones" siempre ⭐; en las
     * demás, la de Configuración, o ⭐ si no sirve para esa canción (no se muestran botones que
     * no funcionen).
     */
    @NonNull
    String quickFor(@NonNull Song s) {
        if (host.mode == MainActivity.MODE_SONGS || "missing".equals(s.source)) return AppSettings.QUICK_FAVORITE;
        String q = host.appSettings.getQuickAction();
        switch (q) {
            case AppSettings.QUICK_OTHER_PROVIDER:
                return s.isOnline() && host.appSettings.isOnlineSearchEnabled() ? q : AppSettings.QUICK_FAVORITE;
            case AppSettings.QUICK_DOWNLOAD:
                return host.downloadsAvailable() ? q : AppSettings.QUICK_FAVORITE;
            default:
                return q;
        }
    }

    @NonNull
    String quickFor(@NonNull OnlineTrack t) {
        String q = host.appSettings.getQuickAction();
        if (AppSettings.QUICK_DOWNLOAD.equals(q) && !host.downloadsAvailable()) return AppSettings.QUICK_FAVORITE;
        return q;
    }

    void tintRowIcon(@NonNull ImageButton b, int colorRes) {
        b.setImageTintList(ContextCompat.getColorStateList(host, colorRes));
    }

    /** Icono de descarga: check verde si ya está descargada, descarga en acento si está en curso. */
    void paintDownloadIcon(@NonNull ImageButton b, boolean downloaded, boolean active) {
        b.setImageResource(downloaded ? R.drawable.ic_mdi_check : R.drawable.ic_appbar_inbox);
        if (downloaded) b.setImageTintList(android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(host, R.color.downloaded)));
        else if (active) b.setImageTintList(android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(host, R.color.accent)));
        else tintRowIcon(b, R.color.item_text);
        b.setContentDescription(host.getString(downloaded ? R.string.download_on_device : R.string.menu_download));
    }

    /** Pinta el botón rápido. {@code song} o {@code track}: uno de los dos. */
    void bindQuickButton(@NonNull ImageButton b, @NonNull String q, @Nullable Song song,
                                 @Nullable OnlineTrack track) {
        b.setVisibility(View.VISIBLE);
        switch (q) {
            case AppSettings.QUICK_PLAY_NEXT:
                b.setImageResource(R.drawable.ic_appbar_upload);
                tintRowIcon(b, R.color.item_text);
                b.setContentDescription(host.getString(R.string.menu_play_next));
                return;
            case AppSettings.QUICK_QUEUE:
                b.setImageResource(R.drawable.ic_appbar_cell_down);
                tintRowIcon(b, R.color.item_text);
                b.setContentDescription(host.getString(R.string.menu_add_queue));
                return;
            case AppSettings.QUICK_PLAYLIST:
                b.setImageResource(R.drawable.ic_playlist);
                tintRowIcon(b, R.color.item_text);
                b.setContentDescription(host.getString(R.string.menu_add_playlist));
                return;
            case AppSettings.QUICK_OTHER_PROVIDER:
                b.setImageResource(R.drawable.ic_appbar_music_wifi);
                tintRowIcon(b, R.color.item_text);
                b.setContentDescription(host.getString(R.string.menu_other_provider));
                return;
            case AppSettings.QUICK_DOWNLOAD:
                if (track != null) {
                    paintDownloadIcon(b, DownloadsController.isDownloaded(track.title, track.artistOrChannel),
                            DownloadHelper.isActive(track.pageUrl));
                } else if (song != null) {
                    boolean online = song.isOnline();
                    paintDownloadIcon(b, !online || DownloadsController.isDownloaded(song.title, song.artist),
                            online && DownloadHelper.isActive(song.favoriteKey()));
                }
                return;
            default:
                boolean fav = track != null ? host.favoritesManager.isFavorite(track.pageUrl)
                        : song != null && host.favoritesManager.isFavorite(song);
                b.setImageTintList(null);
                b.setImageResource(fav ? R.drawable.ic_star : R.drawable.ic_star_white);
                b.setContentDescription(host.getString(R.string.favorite_action));
        }
    }

    /** Ejecuta la función rápida y vuelve a pintar el botón en sitio. */
    void runQuick(@NonNull ImageButton b, @NonNull String q, @Nullable Song song,
                          @Nullable OnlineTrack track) {
        if (song == null && track == null) return;
        switch (q) {
            case AppSettings.QUICK_PLAY_NEXT:
                if (track != null) host.menus.playNextTrack(track); else host.menus.playNextSong(song);
                return;
            case AppSettings.QUICK_QUEUE:
                if (track != null) host.menus.queueTrack(track); else host.playerScreen.queueSong(song);
                return;
            case AppSettings.QUICK_PLAYLIST:
                host.reorder.addToPlaylist(track != null ? SectionNav.entryOf(track) : SectionNav.entryOf(song));
                return;
            case AppSettings.QUICK_OTHER_PROVIDER:
                host.menus.chooseOtherProvider(track != null ? track : host.sectionNav.trackOf(song));
                return;
            case AppSettings.QUICK_DOWNLOAD:
                if (track != null) host.downloads.downloadOnlineTrack(track);
                else downloadFromRow(song, b);
                bindQuickButton(b, q, song, track);
                return;
            default:
                boolean on;
                if (track != null) {
                    on = host.favoritesManager.toggle(track.pageUrl, track.title, track.artistOrChannel,
                            track.providerName, track.thumbnailUrl, track.durationMs);
                } else {
                    on = host.favoritesManager.toggle(song);
                }
                Notice.makeText(host, on ? R.string.added_to_favorites : R.string.removed_from_favorites,
                        Toast.LENGTH_SHORT).show();
                host.sectionNav.updateNavCounts();
                bindQuickButton(b, q, song, track);
                if (track == null && host.mode == MainActivity.MODE_FAVORITES) {
                    host.sectionNav.swappingList = true;
                    try { host.showFavorites(); } finally { host.sectionNav.swappingList = false; }
                }
        }
    }

    void downloadFromRow(@NonNull Song s, @NonNull ImageButton b) {
        if (!s.isOnline() || DownloadsController.isDownloaded(s.title, s.artist)) {
            Notice.makeText(host, R.string.download_on_device, Toast.LENGTH_SHORT).show();
            return;
        }
        host.downloads.downloadOnlineTrack(host.sectionNav.trackOf(s));
    }

    /** Canciones de una playlist que existen (las locales borradas no se cuentan). */
    @NonNull
    List<Song> playlistSongs(@NonNull PlaylistManager.Playlist p) {
        List<Song> out = new ArrayList<>();
        for (FavoritesManager.Entry e : p.entries) {
            Song s = host.sectionNav.songFromEntry(e);
            if (s != null) out.add(s);
        }
        return out;
    }

    /**
     * ⬇ de la playlist: verde si todas sus canciones ya están en el dispositivo (locales o
     * descargadas); acento si alguna se está descargando. Sin descargas activadas solo se
     * muestra si ya está completa (como indicador).
     */
    void bindPlaylistDownload(@NonNull PlaylistManager.Playlist p, @NonNull ImageButton b) {
        boolean all = true, active = false;
        for (Song s : playlistSongs(p)) {
            if (!s.isOnline()) continue;
            if (DownloadHelper.isActive(s.favoriteKey())) active = true;
            if (!DownloadsController.isDownloaded(s.title, s.artist)) all = false;
        }
        boolean show = all || host.downloadsAvailable();
        b.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) paintDownloadIcon(b, all, active);
    }

    /** Descarga las canciones online de la playlist que aún no están descargadas. */
    void downloadPlaylist(@NonNull PlaylistManager.Playlist p, @NonNull ImageButton b) {
        List<OnlineTrack> pending = new ArrayList<>();
        for (Song s : playlistSongs(p)) {
            if (!s.isOnline() || DownloadsController.isDownloaded(s.title, s.artist) || DownloadHelper.isActive(s.favoriteKey())) continue;
            pending.add(host.sectionNav.trackOf(s));
        }
        if (pending.isEmpty()) {
            boolean anyActive = false;
            for (Song s : playlistSongs(p)) anyActive |= s.isOnline() && DownloadHelper.isActive(s.favoriteKey());
            Notice.makeText(host, anyActive ? R.string.download_in_progress : R.string.download_on_device,
                    Toast.LENGTH_SHORT).show();
            return;
        }
        if (!host.downloadsAvailable()) return;
        for (OnlineTrack t : pending) host.downloads.downloadOnlineTrack(t);
        bindPlaylistDownload(p, b);
    }

    /** ▶ de la playlist: la reproduce desde la primera canción y abre el reproductor. */
    void playPlaylist(@NonNull PlaylistManager.Playlist p) {
        List<Song> songs = playlistSongs(p);
        if (songs.isEmpty()) {
            Notice.makeText(host, R.string.playlist_empty, Toast.LENGTH_SHORT).show();
            return;
        }
        Song first = songs.get(0);
        host.historyPlayback.playSequence(songs, 0);
        final String key = first.favoriteKey();
        host.playerScreen.showPlayerDialog();
        host.playerScreen.setPlayerPending(s -> key.equals(s.favoriteKey()), first);
    }

    /** Repinta los botones de las filas visibles (descarga terminada, ajustes cambiados). */
    void refreshRowButtons() {
        if (host.listView == null) return;
        RecyclerView.Adapter<?> a = host.listView.getAdapter();
        if (a == host.songAdapter) host.songAdapter.refreshButtons(host.listView);
        else if (a == host.onlineAdapter) host.onlineAdapter.refreshButtons(host.listView);
        else if (a == host.playlistAdapter) host.playlistAdapter.refreshButtons(host.listView);
    }

    // ---- Número de descargas en curso (botón del gestor) ----

    @Nullable MainActivity.CountDrawable managerCount;
    int shownDownloadCount = -1;
    final Runnable downloadBadgeTick = this::updateDownloadBadge;

    /** Actualiza el número; mientras haya descargas se revisa cada segundo. */
    void updateDownloadBadge() {
        host.handler.removeCallbacks(downloadBadgeTick);
        int n = DownloadHelper.activeCount();
        if (n != shownDownloadCount) {
            boolean fewer = shownDownloadCount > n;
            shownDownloadCount = n;
            if (managerCount != null && host.managerButton != null) {
                String text = n > 0 ? String.valueOf(n) : "";
                managerCount.text = text;
                managerCount.setBounds(0, 0, managerCount.getIntrinsicWidth(), managerCount.getIntrinsicHeight());
                android.graphics.drawable.Drawable[] cd = host.managerButton.getCompoundDrawablesRelative();
                host.managerButton.setCompoundDrawablesRelative(cd[0], null, text.isEmpty() ? null : managerCount, null);
            }
            // Terminó alguna: el ⬇ de su fila pasa a verde.
            if (fewer) refreshRowButtons();
        }
        if (n > 0) host.handler.postDelayed(downloadBadgeTick, 1000L);
    }
}
