package com.directomp3;

import android.graphics.Rect;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.media3.common.Player;
import com.directomp3.data.HistoryManager;
import com.directomp3.model.Song;
import com.directomp3.online.OnlineTrack;
import com.directomp3.ui.Notice;
import com.directomp3.ui.ThumbnailLoader;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Extraído de {@link MainActivity} (refactorización 15-12-2026): Reproductor completo, Reproductor sin música, Navegación diferida, Controles del reproductor que se ocultan solos.
 * Accede a la actividad mediante {@code host}.
 */
final class PlayerScreen {

    final MainActivity host;

    PlayerScreen(MainActivity host) {
        this.host = host;
    }

    /** El arrastre ya terminó de mostrar la carátula siguiente; falta que cambie la canción. */
    boolean playerSwipeCompleted = false;
    boolean playerArtTransitionRunning = false;
    @Nullable String playerSwipeTargetSongKey;
    @Nullable android.graphics.Bitmap playerSwipeArtworkBitmap;
    int playerSwipeArtworkRequest;
    float playerSwipeArtworkDx;
    Handler playerHandler;
    Runnable playerUpdater;
    long playerPendingDeadline = 0L;

    void queueSong(@NonNull Song song) {
        if (song.isOnline()) { host.menus.queueTrack(host.sectionNav.trackOf(song)); return; }
        host.playerController.addToQueue(song);
        Notice.makeText(host, R.string.toast_added_queue, Toast.LENGTH_SHORT).show();
    }

    // ---- Reproductor completo ----

    void setPlayerPending(@NonNull Predicate<Song> match, @Nullable Song target) {
        host.playerPending = match;
        host.playerPendingLocal = target != null && !target.isOnline() && !"online".equals(target.source);
        playerPendingDeadline = System.currentTimeMillis() + 15_000L;
        host.updateLoader();
        if (host.playerOverlay != null) {
            TextView progress = host.playerOverlay.findViewById(R.id.player_progress);
            if (progress != null) progress.setText(R.string.player_loading);
        }
    }

    @Nullable
    Song queueSong(int index) {
        List<Song> q = host.playerController != null ? host.playerController.getQueue() : null;
        return q != null && index >= 0 && index < q.size() ? q.get(index) : null;
    }

    void clearPlayerPending() {
        host.playerPending = null;
        if (navList == null) {
            playerNavPreview = null;
            Song cur = host.playerController != null ? host.playerController.getCurrentSong() : null;
            if (navShownSongKey != null && (cur == null || !navShownSongKey.equals(cur.favoriteKey()))) {
                // No llegó la elegida (falló): volver a la carátula de la que suena.
                navShownSongKey = null;
                playerArtForceReload = true;
            }
        }
        host.updateLoader();
    }

    /** Vistas del reproductor abierto (null si está cerrado). */
    @Nullable View hudTop;
    @Nullable View hudControls;
    @Nullable View playerListPanel;
    @Nullable TextView playerHint;
    @Nullable View playerEye;
    @Nullable View playerSeekForward;
    @Nullable View playerListView;
    @Nullable View[] playerTabs;
    @Nullable com.directomp3.ui.DynamicCoverView playerDynamic;
    @Nullable ImageButton playerDownloadButton;
    boolean playerSeeking = false;

    void showPlayerDialog() {
        if (host.playerController == null) return;
        hidePlayerDialog(false);

        ViewGroup content = host.findViewById(android.R.id.content);
        View view = LayoutInflater.from(host).inflate(R.layout.dialog_player, content, false);
        content.addView(view, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        host.playerOverlay = view;
        if (host.isMobileUi) enterEdgeToEdge(view);
        View mainRoot = host.findViewById(R.id.main_root);
        if (mainRoot != null) mainRoot.setVisibility(View.INVISIBLE);
        if (host.isMobileUi) {
            view.setAlpha(0f);
            view.setTranslationY(host.sectionNav.dp(24));
            view.animate().alpha(1f).translationY(0f).setDuration(240).start();
        }

        ImageView artBg = view.findViewById(R.id.player_art_bg);
        ImageView playerArtBgNext = view.findViewById(R.id.player_art_bg_next);
        final int artPx = 1280;
        hudTop = view.findViewById(R.id.player_top);
        hudControls = view.findViewById(R.id.player_controls);
        // Móvil: los avisos empiezan encima de los controles (visibles al abrir) y siguen su altura.
        View noticeHostInit = view.findViewById(R.id.notice_host);
        if (noticeHostInit != null && noticeHostInit.getParent() == view && hudControls != null) {
            hudControls.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, orr, ob) -> {
                // Tras el pase de diseño (antes el contenedor aún medía 0 y el aviso quedaba
                // sobre los botones).
                if ((b - t != ob - ot || t != ot) && !hudHidden) noticeHostInit.post(() -> {
                    if (!hudHidden) noticeHostInit.setTranslationY(-noticeLift(noticeHostInit));
                });
            });
        }
        playerListPanel = view.findViewById(R.id.player_list_panel);
        playerHint = view.findViewById(R.id.player_hint);
        // La pista activa (junto al botón enfocado) se desplaza sola si no cabe.
        if (playerHint != null) com.directomp3.ui.TextScroll.always(playerHint);
        hudHidden = false;
        hudBackdrop = false;

        ListView playerList = view.findViewById(R.id.player_list_view);
        playerList.setItemsCanFocus(true);
        View listPanel = playerListPanel;
        ImageButton eye = view.findViewById(R.id.player_eye);
        Button backBtn = view.findViewById(R.id.player_back);
        ImageView playerArt = view.findViewById(R.id.player_art);
        ImageView playerArtNext = view.findViewById(R.id.player_art_next);
        FrameLayout playerArtPanel = view.findViewById(R.id.player_art_panel);
        TextView playerTitle = view.findViewById(R.id.player_title);
        TextView playerArtist = view.findViewById(R.id.player_artist);
        TextView playerProgress = view.findViewById(R.id.player_progress);
        // Títulos largos: desplazamiento lateral para leerlos completos.
        if (playerTitle != null) com.directomp3.ui.TextScroll.always(playerTitle);
        if (playerArtist != null) com.directomp3.ui.TextScroll.always(playerArtist);
        ProgressBar playerProgressBar = view.findViewById(R.id.player_progress_bar);
        ImageButton pShuffle = view.findViewById(R.id.p_shuffle);
        ImageButton pRepeat = view.findViewById(R.id.p_repeat);
        ImageButton pFavorite = view.findViewById(R.id.p_favorite);
        ImageButton pDownload = view.findViewById(R.id.p_download);
        ImageButton pSleep = view.findViewById(R.id.p_sleep);
        ImageButton pSeekBack = view.findViewById(R.id.p_seek_back);
        ImageButton pPrev = view.findViewById(R.id.p_prev);
        ImageButton pPlayPause = view.findViewById(R.id.p_playpause);
        ImageButton pNext = view.findViewById(R.id.p_next);
        ImageButton pSeekForward = view.findViewById(R.id.p_seek_forward);
        Button fSearch = view.findViewById(R.id.filter_search_button);
        Button fQueue = view.findViewById(R.id.filter_queue_button);
        Button fHistory = view.findViewById(R.id.filter_history_button);
        playerEye = eye;
        playerSeekForward = pSeekForward;
        playerDownloadButton = pDownload;
        playerSeeking = false;
        playerListView = playerList;
        playerTabs = new View[]{fSearch, fQueue, fHistory};

        // Botones del reproductor.
        hudIcons = pDownload != null
                ? new View[]{backBtn, pShuffle, pRepeat, pDownload, pFavorite, pSleep, eye,
                        pSeekBack, pPrev, pPlayPause, pNext, pSeekForward}
                : new View[]{backBtn, pShuffle, pRepeat, pFavorite, pSleep, eye,
                        pSeekBack, pPrev, pPlayPause, pNext, pSeekForward};
        // Borde gris al 75 % en todos los botones, en cualquier modo (la barra de progreso no).
        for (View b : hudIcons) if (b != null) b.setBackgroundResource(R.drawable.selector_player_icon_border);

        // Opción "Carátula a pantalla completa": la imagen nítida cubre toda la pantalla.
        final boolean fullArt = host.appSettings.isPlayerFullArt();
        playerFullArt = fullArt;
        playerBack = backBtn;
        if (fullArt) {
            playerArt.setVisibility(View.INVISIBLE);
            View dim = view.findViewById(R.id.player_dim);
            if (dim != null) dim.setBackgroundColor(0x66000000);
            // Sobre la imagen: nombre de pista, barra y botones en un solo contenedor; todo el
            // HUD al 90 % de opacidad para que se lea.
            setHudBackdrop(true);
            listPanel.setBackgroundColor(0xE61B1920);
        }
        // Título y artista: con "…" si no caben, sin desplazarse (solo la tarjeta del menú y la
        // pista activa se desplazan solas).

        backBtn.setOnClickListener(v -> hidePlayerDialog(true));

        // Ojo (barra superior, fuera de la lista): muestra u oculta la lista.
        // Con la lista visible, "Volver" queda solo como icono.
        final boolean hasResults = !host.onlineTracks.isEmpty() && host.autoplayList != null;
        final int firstTabId = hasResults ? R.id.filter_search_button : R.id.filter_queue_button;
        Runnable applyListVisibility = () -> {
            listPanel.animate().cancel();
            listPanel.setTranslationY(0f);
            listPanel.setAlpha(1f);
            listPanel.setVisibility(host.playerListVisible ? View.VISIBLE : View.GONE);
            eye.setImageResource(host.playerListVisible ? R.drawable.ic_mdi_eye_off : R.drawable.ic_mdi_eye);
            eye.setContentDescription(host.getString(host.playerListVisible ? R.string.hint_list_hide : R.string.hint_list_show));
            pSeekForward.setNextFocusRightId(host.playerListVisible ? R.id.player_list_view : R.id.p_seek_forward);
            // Subir desde los controles de abajo (barra de progreso): con la lista abierta, al ojo
            // (es lo que se usa para cerrarla); sin lista, a Volver.
            playerProgressBar.setNextFocusUpId(host.playerListVisible ? R.id.player_eye : R.id.player_back);
            // Con la lista abierta, derecha desde el ojo entra en sus pestañas.
            eye.setNextFocusRightId(host.playerListVisible ? firstTabId : R.id.player_eye);
            // El ojo (cerrar la lista) sigue visible aunque se oculten los controles.
            if (hudHidden) eye.setAlpha(host.playerListVisible ? listIdleAlpha() : 0f);
            pPlayPause.setNextFocusRightId(R.id.p_next);
            // Abajo desde la barra superior: siempre a los controles de abajo. A la lista solo se
            // entra hacia la derecha (desde el ojo tachado y desde "avanzar 10 s").
            int down = R.id.player_progress_bar;
            pShuffle.setNextFocusDownId(R.id.player_progress_bar);
            pRepeat.setNextFocusDownId(R.id.player_progress_bar);
            pFavorite.setNextFocusDownId(down);
            pSleep.setNextFocusDownId(down);
            eye.setNextFocusDownId(down);
            if (eye.hasFocus()) {
                showHintFor(eye);
                // El ojo cambia de sitio al abrir/cerrar la lista: recolocar la pista tras el layout.
                eye.getViewTreeObserver().addOnGlobalLayoutListener(
                        new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
                            @Override
                            public void onGlobalLayout() {
                                eye.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                                if (eye.hasFocus()) showHintFor(eye);
                            }
                        });
            }
        };
        host.playerToggleList = () -> {
            host.playerListVisible = !host.playerListVisible;
            if (!host.isMobileUi) {
                applyListVisibility.run();
                return;
            }
            if (host.playerListVisible) {
                applyListVisibility.run();
                listPanel.setAlpha(0f);
                listPanel.setTranslationY(host.sectionNav.dp(48));
                listPanel.animate().alpha(1f).translationY(0f).setDuration(200).start();
            } else {
                listPanel.animate().alpha(0f).translationY(host.sectionNav.dp(48)).setDuration(180)
                        .withEndAction(applyListVisibility).start();
            }
        };
        eye.setOnClickListener(v -> {
            if (host.playerToggleList != null) host.playerToggleList.run();
        });
        backBtn.setNextFocusLeftId(R.id.player_back);
        backBtn.setNextFocusDownId(R.id.player_progress_bar);
        fSearch.setNextFocusUpId(R.id.player_eye);
        fQueue.setNextFocusUpId(R.id.player_eye);
        fSearch.setNextFocusLeftId(R.id.player_eye);
        fHistory.setNextFocusUpId(R.id.player_eye);
        pSeekBack.setNextFocusLeftId(R.id.p_seek_back);
        applyListVisibility.run();

        // Barra de progreso: en TV izquierda/derecha saltan ±10 s (±30 s si se mantiene pulsado).
        // En móvil (SeekBar), también permite arrastrar/tocar para saltar directamente.
        playerProgressBar.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (keyCode != KeyEvent.KEYCODE_DPAD_LEFT && keyCode != KeyEvent.KEYCODE_DPAD_RIGHT) return false;
            long step = event.getRepeatCount() > 0 ? 30_000L : 10_000L;
            host.playerController.seekRelative(keyCode == KeyEvent.KEYCODE_DPAD_LEFT ? -step : step);
            return true;
        });
        if (playerProgressBar instanceof android.widget.SeekBar) {
            ((android.widget.SeekBar) playerProgressBar).setOnSeekBarChangeListener(
                    new android.widget.SeekBar.OnSeekBarChangeListener() {
                        @Override
                        public void onProgressChanged(android.widget.SeekBar seekBar, int progress, boolean fromUser) {
                            if (!fromUser || host.playerController == null) return;
                            long dur = host.playerController.getDurationMs();
                            if (dur <= 0) {
                                Song cur = host.playerController.getCurrentSong();
                                if (cur != null) dur = cur.durationMs;
                            }
                            if (dur > 0) {
                                playerProgress.setText(host.formatTime(dur * progress / 1000L) + " / " + host.formatTime(dur));
                            }
                        }

                        @Override
                        public void onStartTrackingTouch(android.widget.SeekBar seekBar) {
                            playerSeeking = true;
                            bumpHud();
                        }

                        @Override
                        public void onStopTrackingTouch(android.widget.SeekBar seekBar) {
                            playerSeeking = false;
                            if (host.playerController == null) return;
                            long dur = host.playerController.getDurationMs();
                            if (dur <= 0) {
                                Song cur = host.playerController.getCurrentSong();
                                if (cur != null) dur = cur.durationMs;
                            }
                            if (dur > 0) {
                                host.playerController.seekTo(dur * seekBar.getProgress() / 1000L);
                            }
                            bumpHud();
                        }
                    });
        }
        View artPanel = view.findViewById(R.id.player_art_panel);
        if (artPanel != null) {
            artPanel.setOnClickListener(v -> {
                if (host.isMobileUi) setHudVisible(hudHidden);
                else bumpHud();
            });
        }

        Runnable refresh = () -> updatePlayerDialog(playerTitle, playerArtist, playerProgress,
                playerProgressBar, pPlayPause, pShuffle, pRepeat, pFavorite, pSleep);
        pPlayPause.setOnClickListener(v -> {
            host.playerController.togglePlayPause();
            refresh.run();
            showHintFor(pPlayPause);
        });
        pPrev.setOnClickListener(v -> {
            if (navStep(1, true) >= 0) return;
            if (host.playerArtDirection == 0) host.playerArtDirection = 1;
            int target = host.playerController.getQueuePosition() - 1;
            if (target >= 0) setPlayerPending(s -> host.playerController.getQueuePosition() == target, queueSong(target));
            host.playerController.previous();
            refresh.run();
            if (playerHandler != null && playerUpdater != null) {
                playerHandler.removeCallbacks(playerUpdater);
                playerHandler.post(playerUpdater);
            }
        });
        pNext.setOnClickListener(v -> {
            if (navStep(-1, true) >= 0) return;
            if (host.playerArtDirection == 0) host.playerArtDirection = -1;
            int target = host.playerController.getQueuePosition() + 1;
            if (target < host.playerController.getQueueSize()) {
                setPlayerPending(s -> host.playerController.getQueuePosition() == target, queueSong(target));
            }
            host.playerController.next();
            refresh.run();
            if (playerHandler != null && playerUpdater != null) {
                playerHandler.removeCallbacks(playerUpdater);
                playerHandler.post(playerUpdater);
            }
        });
        host.playerPrevTrack = () -> pPrev.performClick();
        host.playerNextTrack = () -> pNext.performClick();
        pSeekBack.setOnClickListener(v -> host.playerController.seekRelative(-10_000));
        pSeekForward.setOnClickListener(v -> host.playerController.seekRelative(10_000));
        // Iconos secundarios: sin texto; el estado se avisa con una notificación.
        pShuffle.setOnClickListener(v -> {
            boolean on = host.playerController.toggleShuffle();
            Notice.makeText(host, on ? R.string.shuffle_on : R.string.shuffle_off, Toast.LENGTH_SHORT).show();
            refresh.run();
        });
        pRepeat.setOnClickListener(v -> {
            int m = host.playerController.toggleRepeatMode();
            Notice.makeText(host, m == Player.REPEAT_MODE_ALL ? R.string.repeat_status_all
                    : m == Player.REPEAT_MODE_ONE ? R.string.repeat_status_one
                    : R.string.repeat_status_off, Toast.LENGTH_SHORT).show();
            refresh.run();
        });
        pFavorite.setOnClickListener(v -> {
            Song current = host.playerController.getCurrentSong();
            if (current == null) return;
            boolean on = host.favoritesManager.toggle(current);
            Notice.makeText(host, on ? R.string.added_to_favorites : R.string.removed_from_favorites,
                    Toast.LENGTH_SHORT).show();
            host.sectionNav.updateNavCounts();
            refresh.run();
        });
        if (pDownload != null) {
            pDownload.setOnClickListener(v -> {
                Song current = host.playerController.getCurrentSong();
                if (current == null || !current.isOnline() || !host.downloadsAvailable()) return;
                host.downloads.downloadOnlineTrack(host.sectionNav.trackOf(current));
                refresh.run();
            });
        }
        pSleep.setOnClickListener(v -> {
            host.sleepIndex = (host.sleepIndex + 1) % MainActivity.SLEEP_MINUTES.length;
            int min = MainActivity.SLEEP_MINUTES[host.sleepIndex];
            host.sleepAtMs = min == 0 ? 0L : System.currentTimeMillis() + min * 60_000L;
            Notice.makeText(host, min == 0 ? host.getString(R.string.sleep_off)
                    : host.getString(R.string.sleep_on, min), Toast.LENGTH_SHORT).show();
            refresh.run();
        });

        // Pestañas: 0 = resultados online (solo si lo que suena viene de ellos), 1 = cola,
        // 2 = historial. Cambian al enfocarlas, sin confirmar.
        final int[] tab = {-1};
        final int[] shownQueueIndex = {-2};
        final int[] shownQueueSize = {-1};
        final String[] shownOnlineKey = {null};
        final String[] shownHistoryKey = {null};
        fSearch.setVisibility(hasResults ? View.VISIBLE : View.GONE);
        fQueue.setNextFocusLeftId(hasResults ? R.id.filter_search_button : R.id.player_eye);
        final List<HistoryManager.HistoryEntry> historyRows = new ArrayList<>();

        Runnable showSearchList = () -> {
            tab[0] = 0;
            fSearch.setSelected(true);
            fQueue.setSelected(false);
            fHistory.setSelected(false);
            List<String> labels = new ArrayList<>();
            Song playing = host.playerController.getCurrentSong();
            int cur = -1;
            for (int i = 0; i < host.onlineTracks.size(); i++) {
                OnlineTrack tr = host.onlineTracks.get(i);
                boolean on = playing != null && tr.pageUrl.equals(playing.pageUrl);
                if (on) cur = i;
                String[] ta = Song.splitOnline(tr.title, tr.artistOrChannel);
                labels.add(rowLabel(ta[0], ta[1]));
            }
            shownOnlineKey[0] = playing == null ? "" : String.valueOf(playing.pageUrl);
            setPlayerRows(playerList, labels, tab[0], cur);
            if (cur >= 0 && !playerList.hasFocus()) playerList.setSelection(cur);
            playerList.setOnItemClickListener((parent, v2, position, id) -> {
                if (position < 0 || position >= host.onlineTracks.size()) return;
                OnlineTrack t = host.onlineTracks.get(position);
                Song playingNow = host.playerController.getCurrentSong();
                if (playingNow != null && t.pageUrl.equals(playingNow.pageUrl)) return;
                // ¿Ya está en la cola (preparada)? Saltar directo, sin volver a extraer.
                List<Song> q = host.playerController.getQueue();
                for (int i = 0; i < q.size(); i++) {
                    if (t.pageUrl.equals(q.get(i).pageUrl)) {
                        final int qi = i;
                        setPlayerPending(s -> host.playerController.getQueuePosition() == qi, queueSong(qi));
                        host.autoplayIndex = position;
                        host.playerController.seekToQueueIndex(i);
                        return;
                    }
                }
                setPlayerPending(s -> t.pageUrl.equals(s.pageUrl), null);
                host.onlineSearch.onOnlineTrackClicked(position, t);
            });
        };
        Runnable showQueueList = () -> {
            tab[0] = 1;
            fSearch.setSelected(false);
            fQueue.setSelected(true);
            fHistory.setSelected(false);
            List<String> labels = new ArrayList<>();
            List<Song> queue = host.playerController.getQueue();
            int cur = host.playerController.getQueuePosition();
            for (int i = 0; i < queue.size(); i++) {
                Song s = queue.get(i);
                String who = s.isOnline() ? Song.splitOnline(s.title, s.artist)[1]
                        : (Song.isUnknownArtist(s.artist) ? "" : s.artist);
                labels.add(rowLabel(s.displayTitle(), who));
            }
            shownQueueIndex[0] = cur;
            shownQueueSize[0] = queue.size();
            setPlayerRows(playerList, labels, tab[0], cur);
            if (cur >= 0 && !playerList.hasFocus()) playerList.setSelection(cur);
            playerList.setOnItemClickListener((parent, v2, position, id) -> {
                // La que ya suena: no se reinicia.
                if (position == host.playerController.getQueuePosition()) return;
                setPlayerPending(s -> host.playerController.getQueuePosition() == position, queueSong(position));
                host.playerController.seekToQueueIndex(position);
                shownQueueIndex[0] = -2;
            });
        };
        Runnable showHistoryList = () -> {
            tab[0] = 2;
            fSearch.setSelected(false);
            fQueue.setSelected(false);
            fHistory.setSelected(true);
            historyRows.clear();
            historyRows.addAll(host.historyManager.getAll());
            Song playing = host.playerController.getCurrentSong();
            int cur = -1;
            List<String> labels = new ArrayList<>();
            for (int i = 0; i < historyRows.size(); i++) {
                HistoryManager.HistoryEntry e = historyRows.get(i);
                if (cur < 0 && MainActivity.historyMatches(e, playing)) cur = i;
                Song tmp = new Song(0, e.title, e.artist, e.album, 0, Uri.EMPTY, "local");
                labels.add(rowLabel(tmp.displayTitle(), Song.isUnknownArtist(e.artist) ? "" : e.artist));
            }
            shownHistoryKey[0] = playing == null ? "" : playing.favoriteKey();
            setPlayerRows(playerList, labels, tab[0], cur);
            if (cur >= 0 && !playerList.hasFocus()) playerList.setSelection(cur);
            playerList.setOnItemClickListener((parent, v2, position, id) -> {
                if (position < 0 || position >= historyRows.size()) return;
                HistoryManager.HistoryEntry e = historyRows.get(position);
                if (MainActivity.historyMatches(e, host.playerController.getCurrentSong())) return; // ya suena
                // Todas las del historial, desde esta y en el orden visible.
                List<Song> seq = new ArrayList<>();
                for (HistoryManager.HistoryEntry h2 : historyRows) seq.add(host.historySong(h2));
                Song sel = seq.get(position);
                if (!"missing".equals(sel.source)) setPlayerPending(s -> MainActivity.historyMatches(e, s), sel);
                host.historyPlayback.playSequence(seq, position);
            });
        };

        Runnable[] tabShow = {showSearchList, showQueueList, showHistoryList};
        Button[] tabButtons = {fSearch, fQueue, fHistory};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            tabButtons[i].setOnFocusChangeListener((v, f) -> { if (f && tab[0] != idx) tabShow[idx].run(); });
            tabButtons[i].setOnClickListener(v -> { if (tab[0] != idx) tabShow[idx].run(); });
        }

        refresh.run();
        if (!host.playerController.getQueue().isEmpty() || !hasResults) {
            showQueueList.run();
        } else {
            showSearchList.run();
        }

        // Pista del botón enfocado (solo botones de los controles, no la lista).
        view.getViewTreeObserver().addOnGlobalFocusChangeListener((oldF, newF) -> {
            if (host.playerOverlay != view) return;
            if (newF != null && (MainActivity.isInside(newF, hudTop) || MainActivity.isInside(newF, hudControls))) {
                showHintFor(newF);
            } else if (playerHint != null) {
                playerHint.setVisibility(View.INVISIBLE);
            }
        });

        final String[] lastArt = {"__none__"};
        final int[] artRequestId = {0};
        // Portada dinámica: fotos del artista (Wikimedia Commons). Con carátula a pantalla
        // completa ocupan toda la pantalla; sin ella, sustituyen al fondo desenfocado y la carátula
        // reducida queda encima. Con la opción activada: en lo online siempre; en lo local solo
        // si "También en música local" lo está. Mismo artista = sigue la misma secuencia.
        com.directomp3.ui.DynamicCoverView dynamic = view.findViewById(R.id.player_dynamic);
        playerDynamic = dynamic;
        // Logo abajo a la derecha (como la pantalla del temporizador): aparece si la música
        // terminó y pasan 15 s más sin tocar nada.
        ImageView afk = new ImageView(host);
        afk.setImageResource(R.drawable.logo_transparent);
        afk.setAdjustViewBounds(true);
        afk.setScaleType(ImageView.ScaleType.FIT_END);
        afk.setAlpha(0f);
        afk.setVisibility(View.GONE);
        afk.setFocusable(false);
        float dd = host.getResources().getDisplayMetrics().density;
        FrameLayout.LayoutParams alp = new FrameLayout.LayoutParams((int) (150 * dd), (int) (40 * dd),
                android.view.Gravity.BOTTOM | android.view.Gravity.END);
        alp.rightMargin = (int) (40 * dd);
        alp.bottomMargin = (int) (32 * dd);
        // Sombra inferior a todo lo ancho, hasta la altura del logo (con un poco de difuminado
        // por encima) para que se vea sobre fotos claras. Aparece y se va con el logo.
        View afkShadow = new View(host);
        afkShadow.setBackgroundResource(R.drawable.scrim_afk);
        afkShadow.setAlpha(0f);
        afkShadow.setVisibility(View.GONE);
        afkShadow.setFocusable(false);
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                alp.bottomMargin + alp.height + (int) (28 * dd), android.view.Gravity.BOTTOM);
        ((ViewGroup) view).addView(afkShadow, slp);
        ((ViewGroup) view).addView(afk, alp);
        playerAfkLogo = afk;
        playerAfkShadow = afkShadow;
        playerEndedSince = 0L;
        playerHoldSince = 0L;
        lastPlayerInteraction = android.os.SystemClock.uptimeMillis();
        View dimView = view.findViewById(R.id.player_dim);
        final int dimNormal = fullArt ? 0x66000000 : 0xA6000000;
        final String[] dynArtist = {null};
        final String[] dynSong = {null};
        // Buscando fotos del artista: el backdrop ya se muestra (no aparece de golpe al llegar).
        final boolean[] dynLoading = {false};
        dynamic.setOnFirstImage(() -> {
            if (dimView != null) dimView.setBackgroundColor(fullArt ? 0x33000000 : 0x80000000);
        });
        java.util.function.Consumer<Song> updateDynamic = cur -> {
            if (!host.appSettings.isArtworkEnabled()) {
                dynamic.setImages(new ArrayList<>());
                if (dimView != null) dimView.setBackgroundColor(dimNormal);
                dynArtist[0] = "";
                return;
            }
            String who = "";
            if (cur != null) {
                boolean allowed = host.appSettings.isDynamicCover() && (cur.isOnline()
                        ? host.appSettings.isOnlineSearchEnabled()
                        : host.appSettings.isDynamicCoverLocal());
                if (allowed) {
                    // Local sin etiqueta de artista: el del nombre "Grupo - Canción" (como en la lista).
                    who = cur.isOnline() ? Song.splitOnline(cur.title,
                            Song.isUnknownArtist(cur.artist) ? "" : cur.artist)[1]
                            : Song.splitLocal(cur.title, cur.artist)[1];
                    if (Song.isUnknownArtist(who)) who = "";
                }
            }
            String clean = com.directomp3.online.ArtistImages.cleanArtist(who);
            String songKey = cur == null ? "" : cur.favoriteKey();
            if (dynArtist[0] != null && clean.equalsIgnoreCase(dynArtist[0])) {
                // Mismo artista, otra canción: las fotos se funden, se ve su carátula y luego
                // vuelven a empezar (como al abrir el reproductor).
                if (!songKey.equals(dynSong[0])) {
                    dynSong[0] = songKey;
                    dynamic.restartWithCover();
                    if (dimView != null) dimView.setBackgroundColor(dimNormal);
                }
                return;
            }
            dynArtist[0] = clean;
            dynSong[0] = songKey;
            // Otro artista: las fotos del anterior se quitan ya (antes seguían hasta que
            // llegaban las nuevas) y se ve la carátula de la canción mientras tanto.
            dynamic.animate().cancel();
            dynamic.setTranslationX(0f);
            dynamic.setImages(new ArrayList<>());
            if (dimView != null) dimView.setBackgroundColor(dimNormal);
            dynLoading[0] = !clean.isEmpty();
            if (clean.isEmpty()) return;
            com.directomp3.online.ArtistImages.fetch(host, clean, (artist, images) -> {
                if (clean.equalsIgnoreCase(dynArtist[0])) dynLoading[0] = false;
                if (!host.appSettings.isArtworkEnabled()) return;
                if (host.playerOverlay != view || !clean.equalsIgnoreCase(dynArtist[0])) return;
                dynamic.setImages(images);
                updatePlayerIdle(dynamic);
                if (images.isEmpty() && dimView != null) dimView.setBackgroundColor(dimNormal);
            });
        };
        final float[] artFadeTarget = {1f};
        final android.animation.ValueAnimator[] artFade = {null};
        Handler h = new Handler(Looper.getMainLooper());
        Runnable updater = new Runnable() {
            @Override
            public void run() {
                if (host.playerOverlay != view) return;
                Song current = host.playerController.getCurrentSong();
                if (host.playerPending != null) {
                    boolean done = current != null && host.playerController.isPlaying() && host.playerPending.test(current);
                    if (done || System.currentTimeMillis() > playerPendingDeadline) clearPlayerPending();
                }
                refresh.run();
                if (host.playerPending != null) playerProgress.setText(R.string.player_loading);
                updateDynamic.accept(playerNavPreview != null ? playerNavPreview : current);
                updatePlayerIdle(dynamic);
                if (!fullArt) setHudBackdrop(dynamic.getVisibility() == View.VISIBLE
                        && (dynamic.hasImages() || dynLoading[0]));
                // Sin carátula a pantalla completa ni "Carátula siempre visible": la carátula
                // reducida se desvanece mientras pasan las fotos y vuelve con la canción siguiente
                // (o al arrastrarla).
                // Desenfoque de las fotos: solo con la carátula reducida siempre encima.
                dynamic.setBlurLevel(!fullArt && host.appSettings.isCoverAlwaysVisible()
                        ? host.appSettings.getPhotoBlur() : 0);
                // Solo las imágenes: en el mismo panel están los avisos, que no deben ocultarse.
                // Animador propio: playerArt.animate().cancel() (transiciones) no lo corta.
                if (!fullArt) {
                    boolean hide = !host.appSettings.isCoverAlwaysVisible()
                            && host.playerSwipeArtworkKey == null && dynamic.isShowingPhoto();
                    float target = hide ? 0f : 1f;
                    if (artFadeTarget[0] != target) {
                        artFadeTarget[0] = target;
                        if (artFade[0] != null) artFade[0].cancel();
                        android.animation.ValueAnimator va = android.animation.ValueAnimator
                                .ofFloat(playerArt.getAlpha(), target);
                        va.setDuration(hide ? 900 : 450);
                        va.addUpdateListener(a -> {
                            float v = (float) a.getAnimatedValue();
                            playerArt.setAlpha(v);
                            if (playerArtNext != null) playerArtNext.setAlpha(v);
                        });
                        artFade[0] = va;
                        va.start();
                    }
                }
                
                if (current != null) {
                    String art = com.directomp3.data.CustomCovers.songArt(host, current);

                    String key = art == null ? "" : art;
                    final String artUrl = art;

                    if (playerArtForceReload) {
                        playerArtForceReload = false;
                        lastArt[0] = "__none__";
                        host.playerArtDirection = 0;
                    }
                    if (navShownSongKey != null && current.favoriteKey().equals(navShownSongKey)) {
                        // Su carátula ya se puso al elegirla: sin segunda transición.
                        navShownSongKey = null;
                        if (!key.equals(lastArt[0])) {
                            lastArt[0] = key;
                            ++artRequestId[0];
                            host.playerArtDirection = 0;
                            clearSwipeArtwork(false);
                        }
                    }

                    if (!playerArtTransitionRunning && key.equals(lastArt[0])
                            && current.favoriteKey().equals(playerSwipeTargetSongKey)) {
                        clearSwipeArtwork(true);
                        host.playerArtDirection = 0;
                    }
                    if (!key.equals(lastArt[0])) {
                        lastArt[0] = key;
                        int requestId = ++artRequestId[0];

                        // Cancelar cualquier transición anterior interrumpida.
                        if (playerArtTransitionRunning) {
                            if (playerArtNext != null) {
                                playerArtNext.animate().cancel();
                                playerArtNext.setTranslationX(0f);
                                playerArtNext.setVisibility(View.GONE);
                                playerArtNext.setImageDrawable(null);
                            }
                            playerArt.animate().cancel();
                            playerArt.setTranslationX(0f);

                            if (playerArtBgNext != null) {
                                playerArtBgNext.animate().cancel();
                                playerArtBgNext.setTranslationX(0f);
                                playerArtBgNext.setVisibility(View.GONE);
                                playerArtBgNext.setImageDrawable(null);
                            }
                            artBg.animate().cancel();
                            artBg.setTranslationX(0f);

                            playerArtTransitionRunning = false;
                        }

                        // Arrastre ya completado hacia esta canción (online: su carátula extraída
                        // puede tener otra URL que la de la lista): no volver atrás la imagen.
                        boolean completedForThis = playerSwipeCompleted
                                && current.favoriteKey().equals(playerSwipeTargetSongKey);
                        if (host.playerSwipeArtworkKey != null && !key.equals(host.playerSwipeArtworkKey)
                                && !completedForThis) {
                            clearSwipeArtwork(true);
                        }
                        final boolean swipePreview = key.equals(host.playerSwipeArtworkKey) || completedForThis;
                        final ImageView outgoing = fullArt ? artBg : playerArt;
                        final ImageView incoming = fullArt ? playerArtBgNext : playerArtNext;

                        if (fullArt && host.playerArtDirection == 0) {
                            ThumbnailLoader.getInstance().load(
                                    view.getContext(), artBg, artUrl,
                                    playerPlaceholder(), artPx);

                        } else if (host.playerArtDirection != 0 && outgoing != null && incoming != null) {

                            final int direction = host.playerArtDirection;
                            host.playerArtDirection = 0;

                            java.util.function.Consumer<android.graphics.Bitmap> startTransition = bitmap -> {
                                if (host.playerOverlay != view || requestId != artRequestId[0]) return;

                                playerArtTransitionRunning = true;

                                int width = fullArt ? artBg.getWidth()
                                        : (playerArtPanel != null ? playerArtPanel.getWidth() : 0);
                                if (width <= 0) width = view.getWidth();

                                outgoing.animate().cancel();
                                incoming.animate().cancel();

                                if (bitmap != null) {
                                    incoming.setImageBitmap(bitmap);
                                } else {
                                    incoming.setImageResource(playerPlaceholder());
                                }

                                incoming.setVisibility(View.VISIBLE);
                                if (!swipePreview) {
                                    incoming.setTranslationX(direction < 0 ? width : -width);
                                    outgoing.setTranslationX(0f);
                                }

                                // No usar bringToFront(): puede tapar el HUD.
                                outgoing.animate()
                                        .translationX(direction < 0 ? -width : width)
                                        .setDuration(220)
                                        .start();
                                if (fullArt && dynamic.getVisibility() == View.VISIBLE) {
                                    // Las fotos del artista (encima de la carátula) salen junto
                                    // con ella y vuelven a empezar sobre la canción nueva.
                                    dynamic.animate().cancel();
                                    dynamic.animate()
                                            .translationX(direction < 0 ? -width : width)
                                            .setDuration(220)
                                            .withEndAction(() -> {
                                                // Ya salieron de la pantalla: se vacían sin fundido.
                                                dynamic.clearNow();
                                                dynamic.setTranslationX(0f);
                                                if (host.playerOverlay != view) return;
                                                if (dimView != null) dimView.setBackgroundColor(dimNormal);
                                                dynArtist[0] = null;
                                            })
                                            .start();
                                }

                                incoming.animate()
                                        .translationX(0f)
                                        .setDuration(220)
                                        .withEndAction(() -> {
                                            if (host.playerOverlay != view || requestId != artRequestId[0]) return;

                                            outgoing.animate().cancel();
                                            outgoing.setImageDrawable(incoming.getDrawable());
                                            outgoing.setTranslationX(0f);
                                            incoming.setTranslationX(0f);
                                            incoming.setVisibility(View.GONE);
                                            incoming.setImageDrawable(null);
                                            playerArtTransitionRunning = false;
                                            clearSwipeArtwork(false);
                                        })
                                        .start();

                                if (!fullArt && artUrl != null && !artUrl.isEmpty()) {
                                    ThumbnailLoader.getInstance().loadBlurred(
                                            view.getContext(), artBg, artUrl);
                                }
                            };

                            if (swipePreview && playerSwipeArtworkBitmap != null
                                    && key.equals(host.playerSwipeArtworkKey)) {
                                startTransition.accept(playerSwipeArtworkBitmap);
                            } else if (artUrl != null && !artUrl.isEmpty()) {
                                ThumbnailLoader.getInstance().fetch(
                                        view.getContext(), artUrl, artPx, startTransition::accept);
                            } else {
                                startTransition.accept(null);
                            }

                        } else {
                            host.playerArtDirection = 0;

                            if (fullArt) {
                                ThumbnailLoader.getInstance().load(
                                        view.getContext(), artBg, artUrl,
                                        playerPlaceholder(), artPx);
                            } else {
                                ThumbnailLoader.getInstance().load(
                                        view.getContext(), playerArt, artUrl,
                                        R.drawable.art_placeholder, artPx);

                                ThumbnailLoader.getInstance().loadBlurred(
                                        view.getContext(), artBg, artUrl);
                            }
                        }
                    }
                }
                
                if (tab[0] == 1 && (shownQueueIndex[0] != host.playerController.getQueuePosition()
                        || shownQueueSize[0] != host.playerController.getQueueSize())) {
                    showQueueList.run();
                }
                if (tab[0] == 0) {
                    String k = current == null ? "" : String.valueOf(current.pageUrl);
                    if (!k.equals(shownOnlineKey[0])) showSearchList.run();
                }
                if (tab[0] == 2) {
                    String k = current == null ? "" : current.favoriteKey();
                    if (!k.equals(shownHistoryKey[0])) showHistoryList.run();
                }
                h.postDelayed(this, 400);
            }
        };
        playerHandler = h;
        playerUpdater = updater;
        h.post(updater);
        pPlayPause.post(pPlayPause::requestFocus);
        bumpHud();
    }

    // ---- Reproductor sin música: presentación detenida y logo ----

    @Nullable ImageView playerAfkLogo;
    @Nullable View playerAfkShadow;
    /** Desde cuándo la reproducción está terminada (0 = no lo está). */
    long playerEndedSince = 0L;
    /** Desde cuándo la reproducción está detenida o en pausa (0 = sonando). */
    long playerHoldSince = 0L;
    /** Última tecla o toque con el reproductor abierto. */
    long lastPlayerInteraction = 0L;
    /** Margen antes de dar la música por terminada (la cola online puede estar añadiendo la siguiente). */
    static final long ENDED_GRACE_MS = 2500L;
    static final long AFK_MS = 15_000L;

    /**
     * Música terminada (no queda nada por delante; una pausa voluntaria no cuenta): la
     * presentación se detiene en una foto. Si además pasan 15 s sin interacción, aparece el
     * logo abajo a la derecha. Cualquier tecla lo quita; si vuelve a sonar algo, la
     * presentación sigue.
     */
    void updatePlayerIdle(@NonNull com.directomp3.ui.DynamicCoverView dynamic) {
        long now = android.os.SystemClock.uptimeMillis();
        boolean ended = host.playerController != null && host.playerController.isEnded()
                && host.playerPending == null && !host.historyPlayback.seqExtracting;
        if (!ended) playerEndedSince = 0L;
        else if (playerEndedSince == 0L) playerEndedSince = now;
        boolean stopped = playerEndedSince != 0L && now - playerEndedSince >= ENDED_GRACE_MS;
        // Pausa voluntaria (botón, mando, temporizador): la presentación también se detiene.
        boolean paused = host.playerController != null && host.playerController.isPausedByUser()
                && host.playerPending == null && !host.historyPlayback.seqExtracting;
        boolean hold = stopped || paused;
        if (!hold) playerHoldSince = 0L;
        else if (playerHoldSince == 0L) playerHoldSince = now;
        if (hold && dynamic.hasImages() && !dynamic.isFrozen()) dynamic.freeze();
        if (!hold && dynamic.isFrozen()) dynamic.resume();
        long idleFrom = Math.max(playerHoldSince, lastPlayerInteraction);
        setAfkLogoVisible(hold && now - idleFrom >= AFK_MS);
    }

    void setAfkLogoVisible(boolean visible) {
        ImageView logo = playerAfkLogo;
        if (logo == null) return;
        if (visible && !com.directomp3.ui.DeviceMode.isTv(host)) return; // Logo AFK: solo presentación TV
        boolean shown = logo.getVisibility() == View.VISIBLE;
        if (visible == shown) return;
        logo.animate().cancel();
        View shadow = playerAfkShadow;
        if (shadow != null) shadow.animate().cancel();
        if (visible) {
            logo.setVisibility(View.VISIBLE);
            logo.animate().alpha(0.6f).setDuration(1200).start();
            if (shadow != null) {
                shadow.setVisibility(View.VISIBLE);
                shadow.animate().alpha(1f).setDuration(1200).start();
            }
        } else {
            logo.animate().alpha(0f).setDuration(200)
                    .withEndAction(() -> logo.setVisibility(View.GONE)).start();
            if (shadow != null) {
                shadow.animate().alpha(0f).setDuration(200)
                        .withEndAction(() -> shadow.setVisibility(View.GONE)).start();
            }
        }
    }

    /** Hubo interacción con el reproductor abierto: quita el logo enseguida. */
    void notePlayerInteraction() {
        lastPlayerInteraction = android.os.SystemClock.uptimeMillis();
        setAfkLogoVisible(false);
    }

    @Nullable
    Song songForSwipeDirection(int direction) {
        if (host.playerController == null) return null;
        // Navegación diferida disponible: su lista manda (null = no hay más hacia ese lado).
        if (canBuildNav()) return navPeek(direction);
        if (host.historyPlayback.extractingPageUrl == null) {
            Song queued = direction < 0 ? host.playerController.getNextSong()
                    : host.playerController.getPreviousSong();
            if (queued != null) return queued;
        }
        int index = sequenceSwipeIndex(direction);
        List<Song> list = host.historyPlayback.seqList;
        return index >= 0 && list != null ? list.get(index) : null;
    }

    /**
     * Posición de {@link #seqList} a la que salta un arrastre cuando esa canción aún no está en la
     * cola (online sin extraer) o mientras se extrae otra: así se recorre la lista sin esperar.
     * -1 si no hay.
     */
    int sequenceSwipeIndex(int direction) {
        List<Song> list = host.historyPlayback.seqList;
        if (list == null) return -1;
        int i;
        if (direction < 0) {
            if (host.historyPlayback.seqNext < 0 && !host.historyPlayback.seqExtracting) return -1;
            // Con una extracción en curso, seqNext ya apunta a la siguiente de la que se extrae.
            i = host.historyPlayback.extractingPageUrl == null && host.historyPlayback.seqExtracting ? host.historyPlayback.seqNext - 1 : host.historyPlayback.seqNext;
            if (i < 0) return -1;
            while (i < list.size() && "missing".equals(list.get(i).source)) i++;
            return i < list.size() ? i : -1;
        }
        if (host.historyPlayback.seqPrev < 0 && !host.historyPlayback.seqPrepending) return -1;
        i = host.historyPlayback.extractingPageUrl == null && host.historyPlayback.seqPrepending ? host.historyPlayback.seqPrev + 1 : host.historyPlayback.seqPrev;
        while (i >= 0 && i < list.size() && "missing".equals(list.get(i).source)) i--;
        return i >= 0 && i < list.size() ? i : -1;
    }

    /** true si el arrastre en esa dirección debe saltar en la secuencia (no está en la cola). */
    boolean swipeJumpsInSequence(int direction) {
        if (host.playerController == null) return false;
        if (host.historyPlayback.extractingPageUrl == null) {
            Song queued = direction < 0 ? host.playerController.getNextSong()
                    : host.playerController.getPreviousSong();
            if (queued != null) return false;
        }
        return sequenceSwipeIndex(direction) >= 0;
    }

    boolean prepareSwipeArtwork(int direction) {
        if (host.playerOverlay == null) return false;
        if (playerSwipeCompleted && playerNavPreview != null) settleSwipeArtwork();
        Song target = songForSwipeDirection(direction);
        if (target == null) {
            clearSwipeArtwork(true);
            return false;
        }
        String artwork = com.directomp3.data.CustomCovers.songArt(host, target);
        String key = artwork == null ? "" : artwork;
        if (direction == host.playerSwipeArtworkDirection && key.equals(host.playerSwipeArtworkKey)) return true;

        clearSwipeArtwork(true);
        host.playerSwipeArtworkDirection = direction;
        host.playerSwipeArtworkKey = key;
        playerSwipeTargetSongKey = target.favoriteKey();
        int request = ++playerSwipeArtworkRequest;
        ImageView incoming = host.playerOverlay.findViewById(
                playerFullArt ? R.id.player_art_bg_next : R.id.player_art_next);
        ImageView outgoing = host.playerOverlay.findViewById(
                playerFullArt ? R.id.player_art_bg : R.id.player_art);
        if (incoming == null || outgoing == null) return false;
        int width = Math.max(1, incoming.getWidth());
        incoming.setImageResource(playerPlaceholder());
        incoming.setVisibility(View.VISIBLE);
        incoming.setTranslationX((direction < 0 ? width : -width) + playerSwipeArtworkDx);
        outgoing.setTranslationX(playerSwipeArtworkDx);
        if (artwork != null && !artwork.isEmpty()) {
            ThumbnailLoader.getInstance().fetch(host, artwork, 1280, bitmap -> {
                if (request != playerSwipeArtworkRequest || !key.equals(host.playerSwipeArtworkKey)
                        || host.playerOverlay == null) return;
                playerSwipeArtworkBitmap = bitmap;
                if (bitmap != null) incoming.setImageBitmap(bitmap);
            });
        }
        return true;
    }

    void moveSwipeArtwork(float dx) {
        playerSwipeArtworkDx = dx;
        if (host.playerOverlay == null || host.playerSwipeArtworkKey == null) return;
        ImageView incoming = host.playerOverlay.findViewById(
                playerFullArt ? R.id.player_art_bg_next : R.id.player_art_next);
        ImageView outgoing = host.playerOverlay.findViewById(
                playerFullArt ? R.id.player_art_bg : R.id.player_art);
        if (incoming == null || outgoing == null) return;
        int width = Math.max(1, incoming.getWidth());
        incoming.setTranslationX((host.playerSwipeArtworkDirection < 0 ? width : -width) + dx);
        outgoing.setTranslationX(dx);
        // Carátula a pantalla completa: las fotos del artista van encima y se mueven con ella.
        if (playerFullArt && playerDynamic != null && playerDynamic.getVisibility() == View.VISIBLE) {
            playerDynamic.setTranslationX(dx);
        }
    }

    /** Lleva el arrastre a su fin (carátula siguiente en su sitio) sin esperar a la canción. */
    void completeSwipeArtwork(int direction) {
        if (host.playerOverlay == null || host.playerSwipeArtworkKey == null) return;
        ImageView incoming = host.playerOverlay.findViewById(
                playerFullArt ? R.id.player_art_bg_next : R.id.player_art_next);
        ImageView outgoing = host.playerOverlay.findViewById(
                playerFullArt ? R.id.player_art_bg : R.id.player_art);
        if (incoming == null || outgoing == null) return;
        int width = Math.max(1, incoming.getWidth());
        float out = direction < 0 ? -width : width;
        outgoing.animate().cancel();
        incoming.animate().cancel();
        outgoing.animate().translationX(out).setDuration(180).start();
        incoming.animate().translationX(0f).setDuration(180).withEndAction(() -> {
            if (playerNavPreview != null && playerSwipeCompleted) settleSwipeArtwork();
        }).start();
        if (playerFullArt && playerDynamic != null && playerDynamic.getVisibility() == View.VISIBLE) {
            playerDynamic.animate().cancel();
            playerDynamic.animate().translationX(out).setDuration(180).start();
        }
        playerSwipeCompleted = true;
        // Si la canción no llega a cambiar (falla la extracción), volver a la actual.
        final int request = playerSwipeArtworkRequest;
        host.getWindow().getDecorView().postDelayed(() -> {
            if (playerSwipeCompleted && request == playerSwipeArtworkRequest) clearSwipeArtwork(true);
        }, 12000);
    }

    void clearSwipeArtwork(boolean resetViews) {
        playerSwipeCompleted = false;
        playerSwipeArtworkRequest++;
        if (resetViews && host.playerOverlay != null) {
            ImageView incoming = host.playerOverlay.findViewById(
                    playerFullArt ? R.id.player_art_bg_next : R.id.player_art_next);
            ImageView outgoing = host.playerOverlay.findViewById(
                    playerFullArt ? R.id.player_art_bg : R.id.player_art);
            if (incoming != null) {
                incoming.animate().cancel();
                incoming.setTranslationX(0f);
                incoming.setVisibility(View.GONE);
                incoming.setImageDrawable(null);
            }
            if (outgoing != null) {
                outgoing.animate().cancel();
                outgoing.setTranslationX(0f);
            }
            if (playerDynamic != null && !playerArtTransitionRunning) {
                playerDynamic.animate().cancel();
                playerDynamic.setTranslationX(0f);
            }
        }
        host.playerSwipeArtworkKey = null;
        playerSwipeTargetSongKey = null;
        playerSwipeArtworkBitmap = null;
        host.playerSwipeArtworkDirection = 0;
        playerSwipeArtworkDx = 0f;
    }

    // ---- Navegación diferida en el reproductor (deslizar / ◀ ▶) ----
    //
    // Cada paso solo muestra título y carátula de la canción de destino; la canción se pone
    // cuando pasan NAV_COMMIT_MS sin otro paso. Así, al pasar varias seguidas, no se cargan (ni
    // suenan) las intermedias. La lista recorrida es "virtual": lo que falta de la secuencia
    // hacia atrás + la cola actual + lo que falta de la secuencia hacia adelante.

    static final long NAV_COMMIT_MS = 400L;
    /** Lista recorrida (null = sin navegación en curso). */
    @Nullable List<Song> navList;
    /** Para cada elemento de {@link #navList}: su posición en {@link #navSeq}, o -1. */
    @Nullable List<Integer> navSeqIdx;
    @Nullable List<Song> navSeq;
    int navIndex = -1;
    /** Tramo de {@link #navList} que es la cola del reproductor (inicio, o -1, y tamaño). */
    int navQStart = -1;
    int navQSize = 0;
    /** Canción mostrada en el reproductor mientras se decide (null = la que suena). */
    @Nullable Song playerNavPreview;
    /** Su carátula ya está puesta: al llegar esa canción no se repite la transición. */
    @Nullable String navShownSongKey;
    boolean playerArtForceReload = false;
    /** La secuencia viene de los resultados online: "Ver más" la alarga. */
    boolean seqFromOnlineSearch = false;
    final Runnable navCommit = this::commitPlayerNav;

    static boolean sameSong(@Nullable Song a, @Nullable Song b) {
        return a != null && b != null && a.favoriteKey().equals(b.favoriteKey());
    }

    /** Arma la lista virtual desde la canción actual. false si no aplica (aleatorio). */
    boolean buildNav() {
        if (host.playerController == null) return false;
        List<Song> seq = host.historyPlayback.seqList;
        List<Song> list = new ArrayList<>();
        List<Integer> idx = new ArrayList<>();
        int at = -1;
        int qStart = -1;
        int qSize = 0;
        if (seq != null && host.historyPlayback.extractingPageUrl != null) {
            // Se extrae una de la secuencia: la cola aún es la de antes; solo la secuencia.
            for (int i = 0; i < seq.size(); i++) {
                list.add(seq.get(i));
                idx.add(i);
                if (at < 0 && host.historyPlayback.extractingPageUrl.equals(seq.get(i).pageUrl)) at = i;
            }
            if (at < 0) return false;
        } else {
            if (host.playerController.isShuffleEnabled()) return false;
            List<Song> q = host.playerController.getQueue();
            int pos = host.playerController.getQueuePosition();
            if (q == null || pos < 0 || pos >= q.size()) return false;
            if (seq != null) {
                int before = host.historyPlayback.seqPrev + (host.historyPlayback.seqPrepending ? 1 : 0);
                for (int i = 0; i <= before && i < seq.size(); i++) {
                    list.add(seq.get(i));
                    idx.add(i);
                }
            }
            qStart = list.size();
            qSize = q.size();
            for (Song s : q) {
                list.add(s);
                idx.add(-1);
            }
            at = qStart + pos;
            if (seq != null && (host.historyPlayback.seqNext >= 0 || host.historyPlayback.seqExtracting)) {
                int after = host.historyPlayback.seqExtracting ? Math.max(0, host.historyPlayback.seqNext - 1) : host.historyPlayback.seqNext;
                for (int i = after; i < seq.size(); i++) {
                    list.add(seq.get(i));
                    idx.add(i);
                }
            }
        }
        navList = list;
        navSeqIdx = idx;
        navSeq = seq;
        navIndex = at;
        navQStart = qStart;
        navQSize = qSize;
        return true;
    }

    static int navNeighbor(@NonNull List<Song> list, int from, int direction) {
        int step = direction < 0 ? 1 : -1;
        int i = from + step;
        while (i >= 0 && i < list.size() && "missing".equals(list.get(i).source)) i += step;
        return i >= 0 && i < list.size() ? i : -1;
    }

    /** Canción a la que llevaría un paso (sin moverse). */
    @Nullable
    Song navPeek(int direction) {
        if (navList == null) {
            if (!buildNav()) return null;
            List<Song> l = navList;
            int i = navNeighbor(l, navIndex, direction);
            resetNav();
            return i >= 0 ? l.get(i) : null;
        }
        int i = navNeighbor(navList, navIndex, direction);
        return i >= 0 ? navList.get(i) : null;
    }

    boolean canBuildNav() {
        if (navList != null) return true;
        boolean ok = buildNav();
        resetNav();
        return ok;
    }

    void resetNav() {
        navList = null;
        navSeqIdx = null;
        navSeq = null;
        navIndex = -1;
        navQStart = -1;
        navQSize = 0;
    }

    boolean navPending() {
        return navList != null || playerNavPreview != null;
    }

    /**
     * Un paso (direction -1 = siguiente, como el deslizado a la izquierda). 1 = se movió,
     * 0 = no hay más (se ignora), -1 = no aplica (usar el paso inmediato de siempre).
     */
    int navStep(int direction, boolean loadArt) {
        if (host.playerController == null) return -1;
        if (navList == null && !buildNav()) return -1;
        List<Song> list = navList;
        int i = navNeighbor(list, navIndex, direction);
        maybeLoadMoreForPlayer(i >= 0 ? i : navIndex);
        if (i < 0) {
            if (playerNavPreview == null) resetNav();
            if (host.onlineMoreLoading && direction < 0 && seqFromOnlineSearch) {
                Notice.makeText(host, R.string.player_loading, Toast.LENGTH_SHORT).show();
            }
            return 0;
        }
        navIndex = i;
        playerNavPreview = list.get(i);
        navShownSongKey = playerNavPreview.favoriteKey();
        showNavPreview(loadArt);
        host.handler.removeCallbacks(navCommit);
        host.handler.postDelayed(navCommit, NAV_COMMIT_MS);
        return 1;
    }

    /** Pide la página siguiente de resultados cuando faltan 3 para el final (solo títulos). */
    void maybeLoadMoreForPlayer(int index) {
        if (!seqFromOnlineSearch || !host.onlineHasMore || host.onlineMoreLoading) return;
        List<Song> list = navList != null ? navList : host.historyPlayback.seqList;
        if (list == null || index < list.size() - 3) return;
        host.onlineSearch.loadMoreOnline();
    }

    void showNavPreview(boolean loadArt) {
        Song song = playerNavPreview;
        if (host.playerOverlay == null || song == null) return;
        TextView title = host.playerOverlay.findViewById(R.id.player_title);
        TextView artist = host.playerOverlay.findViewById(R.id.player_artist);
        if (title != null) title.setText(song.displayTitle());
        if (artist != null) artist.setText(song.displaySubtitle());
        if (loadArt) loadNavArt(song);
        if (playerHandler != null && playerUpdater != null) {
            playerHandler.removeCallbacks(playerUpdater);
            playerHandler.post(playerUpdater);
        }
    }

    /**
     * Sin carátula en el reproductor: a pantalla completa (centerCrop) una nota pequeña centrada;
     * si no, la nota normal dentro del recuadro de la carátula.
     */
    @androidx.annotation.DrawableRes
    int playerPlaceholder() {
        return playerFullArt ? R.drawable.art_placeholder_full : R.drawable.art_placeholder;
    }

    /** Carátula de la canción elegida directamente en la imagen principal (sin deslizado). */
    void loadNavArt(@NonNull Song song) {
        if (host.playerOverlay == null) return;
        clearSwipeArtwork(true);
        String art = com.directomp3.data.CustomCovers.songArt(host, song);
        ImageView main = host.playerOverlay.findViewById(playerFullArt ? R.id.player_art_bg : R.id.player_art);
        if (main != null) {
            ThumbnailLoader.getInstance().load(host, main, art, playerPlaceholder(), 1280);
        }
        ImageView bg = host.playerOverlay.findViewById(R.id.player_art_bg);
        if (!playerFullArt && bg != null && art != null && !art.isEmpty()) {
            ThumbnailLoader.getInstance().loadBlurred(host, bg, art);
        }
    }

    /** Fin del deslizado con navegación pendiente: la carátula nueva queda como la principal. */
    void settleSwipeArtwork() {
        if (host.playerOverlay == null || playerNavPreview == null) return;
        ImageView incoming = host.playerOverlay.findViewById(
                playerFullArt ? R.id.player_art_bg_next : R.id.player_art_next);
        ImageView outgoing = host.playerOverlay.findViewById(
                playerFullArt ? R.id.player_art_bg : R.id.player_art);
        if (incoming == null || outgoing == null || incoming.getVisibility() != View.VISIBLE) return;
        boolean loaded = playerSwipeArtworkBitmap != null;
        incoming.animate().cancel();
        outgoing.animate().cancel();
        outgoing.setImageDrawable(incoming.getDrawable());
        outgoing.setTranslationX(0f);
        incoming.setVisibility(View.GONE);
        incoming.setImageDrawable(null);
        incoming.setTranslationX(0f);
        if (playerDynamic != null && !playerArtTransitionRunning) {
            playerDynamic.animate().cancel();
            playerDynamic.setTranslationX(0f);
        }
        clearSwipeArtwork(false);
        if (!loaded) {
            loadNavArt(playerNavPreview);
        } else if (!playerFullArt) {
            String art = com.directomp3.data.CustomCovers.songArt(host, playerNavPreview);
            ImageView bg = host.playerOverlay.findViewById(R.id.player_art_bg);
            if (bg != null && art != null && !art.isEmpty()) {
                ThumbnailLoader.getInstance().loadBlurred(host, bg, art);
            }
        }
    }

    void commitPlayerNav() {
        host.handler.removeCallbacks(navCommit);
        List<Song> list = navList;
        List<Integer> seqIdx = navSeqIdx;
        List<Song> seq = navSeq;
        int idx = navIndex;
        int qStart = navQStart;
        int qSize = navQSize;
        resetNav();
        if (list == null || seqIdx == null || idx < 0 || idx >= list.size() || host.playerController == null) {
            playerNavPreview = null;
            return;
        }
        Song target = list.get(idx);
        Song current = host.playerController.getCurrentSong();
        if (sameSong(current, target)) {
            // Volvió a la que suena: nada que cargar (y se olvida una extracción en curso).
            if (host.historyPlayback.extractingPageUrl != null) {
                host.onlineSearch.extractGeneration.incrementAndGet();
                host.historyPlayback.extractingPageUrl = null;
            }
            playerNavPreview = null;
            navShownSongKey = null;
            clearPlayerPending();
            return;
        }
        setPlayerPending(s -> sameSong(s, target), target);
        int qi = qStart >= 0 && idx >= qStart && idx < qStart + qSize ? idx - qStart : -1;
        List<Song> q = host.playerController.getQueue();
        if (qi < 0 || q == null || qi >= q.size() || !sameSong(q.get(qi), target)) {
            // Fuera de la cola al armar la lista, o la cola cambió mientras se decidía: si ya
            // está en la cola (extraída entretanto), se salta a ella.
            qi = -1;
            if (q != null) for (int i = 0; i < q.size(); i++) if (sameSong(q.get(i), target)) { qi = i; break; }
        }
        if (qi >= 0) {
            if (host.historyPlayback.extractingPageUrl != null) {
                host.onlineSearch.extractGeneration.incrementAndGet();
                host.historyPlayback.extractingPageUrl = null;
            }
            host.playerController.seekToQueueIndex(qi);
        } else if (seq != null && seqIdx.get(idx) >= 0) {
            boolean fromOnline = seqFromOnlineSearch;
            int si = seqIdx.get(idx);
            if (target.isOnline() && seq == onlineSeqSource) host.onlineAdapter.setActivePosition(si);
            host.historyPlayback.playSequence(seq, si);
            if (fromOnline && host.historyPlayback.seqList != null) {
                seqFromOnlineSearch = true;
                onlineSeqSource = host.historyPlayback.seqList;
            }
        } else {
            playerNavPreview = null;
            clearPlayerPending();
        }
    }

    /** Secuencia de resultados online en uso (para marcar la fila activa). */
    @Nullable List<Song> onlineSeqSource;

    static boolean isTouchInside(@NonNull MotionEvent ev, @Nullable View v) {
        if (v == null || v.getVisibility() != View.VISIBLE) return false;
        android.graphics.Rect r = new android.graphics.Rect();
        v.getGlobalVisibleRect(r);
        return r.contains((int) ev.getRawX(), (int) ev.getRawY());
    }

    /** Fila de la lista del reproductor: título y artista (la que suena ilumina su índice). */
    @NonNull
    static String rowLabel(@NonNull String title, @NonNull String artist) {
        return title + (artist.isEmpty() ? "" : " — " + artist);
    }

    /** Coloca junto al botón una pista con lo que hace (su descripción). */
    void showHintFor(@NonNull View target) {
        if (!com.directomp3.ui.DeviceMode.isTv(host)) return;
        TextView hint = playerHint;
        View root = host.playerOverlay;
        if (hint == null || root == null || hudHidden) return;
        CharSequence text = target.getContentDescription();
        if (target instanceof TextView && ((TextView) target).getText().length() > 0) text = null;
        if (text == null || text.length() == 0) {
            hint.setVisibility(View.INVISIBLE);
            return;
        }
        hint.setText(text);
        hint.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        int[] rootLoc = new int[2];
        int[] loc = new int[2];
        root.getLocationInWindow(rootLoc);
        target.getLocationInWindow(loc);
        float d = host.getResources().getDisplayMetrics().density;
        int x = loc[0] - rootLoc[0] + target.getWidth() / 2 - hint.getMeasuredWidth() / 2;
        if (MainActivity.isInside(target, hudTop)) {
            // Barra superior: justo debajo y centrada en el botón; solo si se sale por la
            // derecha se alinea al borde derecho del ojo. Volver, a su borde izquierdo.
            if (target == playerBack) {
                x = loc[0] - rootLoc[0];
            } else if (playerEye != null) {
                int[] el = new int[2];
                playerEye.getLocationInWindow(el);
                int eyeRight = el[0] - rootLoc[0] + playerEye.getWidth();
                if (x + hint.getMeasuredWidth() > eyeRight) x = eyeRight - hint.getMeasuredWidth();
            }
        }
        // Límite derecho: el de la columna de controles (si la lista está abierta, no la invade).
        int right = root.getWidth();
        View column = hudTop != null && hudTop.getParent() instanceof View ? (View) hudTop.getParent() : null;
        if (column != null && MainActivity.isInside(target, column)) {
            int[] cl = new int[2];
            column.getLocationInWindow(cl);
            right = cl[0] - rootLoc[0] + column.getWidth();
        }
        if (!MainActivity.isInside(target, hudTop)) {
            x = Math.max((int) (8 * d), Math.min(x, right - hint.getMeasuredWidth() - (int) (8 * d)));
        }
        boolean top = MainActivity.isInside(target, hudTop);
        int y = top ? loc[1] - rootLoc[1] + target.getHeight() + (int) (6 * d)
                : loc[1] - rootLoc[1] - hint.getMeasuredHeight() - (int) (6 * d);
        hint.setTranslationX(x);
        hint.setTranslationY(y);
        hint.setAlpha(1f);
        hint.setVisibility(View.VISIBLE);
    }

    // ---- Controles del reproductor que se ocultan solos ----

    boolean hudHidden = false;
    boolean swallowTouch = false;
    /** Carátula a pantalla completa: con los controles inactivos la lista se oculta (invisible). */
    boolean playerFullArt = false;
    @Nullable View playerBack;
    /** La tecla que solo mostró los controles: su ACTION_UP tampoco debe actuar. */
    int swallowKeyUp = -1;
    final Runnable hideHudTask = () -> {
        // No ocultar mientras se arrastra la barra de progreso.
        if (playerSeeking) bumpHud();
        else setHudVisible(false);
    };
    /** Carátula completa: la lista se vuelve invisible tras 5 s sin tocarla. */
    final Runnable listIdleTask = () -> setPlayerListIdle(true);

    /**
     * Opacidad de la lista (y del ojo que la cierra) en reposo: con carátula completa, invisible
     * (antes 20 %); vuelve al navegar por ella. Sin carátula completa, siempre visible.
     */
    float listIdleAlpha() {
        return playerFullArt ? 0f : 1f;
    }

    void setPlayerListIdle(boolean idle) {
        host.handler.removeCallbacks(listIdleTask);
        if (playerListPanel == null) return;
        if (idle && !hudHidden) return;
        float a = idle ? listIdleAlpha() : 1f;
        playerListPanel.animate().alpha(a).setDuration(idle ? 400 : 150).start();
        if (playerEye != null && hudHidden && host.playerListVisible) {
            playerEye.animate().alpha(a).setDuration(idle ? 400 : 150).start();
        }
    }

    /** Se navega en la lista: a opacidad completa y, en reposo, de nuevo invisible. */
    void bumpPlayerList() {
        if (!playerFullArt) return;
        setPlayerListIdle(false);
        if (hudHidden) host.handler.postDelayed(listIdleTask, 5000L);
    }

    /** Hubo interacción en los controles: mostrarlos y reiniciar la cuenta de 5 s. */
    void bumpHud() {
        host.handler.removeCallbacks(hideHudTask);
        if (host.playerOverlay == null) return;
        if (hudHidden) setHudVisible(true);
        // "Alternar" (Configuración › Reproductor): no se ocultan solos.
        if (host.appSettings.isPlayerAutoHide()) host.handler.postDelayed(hideHudTask, 5000L);
    }

    /**
     * Desplazamiento vertical de los avisos. Móvil (contenedor en la raíz, a pantalla completa):
     * con controles, encima de ellos; sin controles, abajo del todo. TV (contenedor sobre la
     * barra): sin controles bajan a su sitio.
     */
    private float noticeOffset(@NonNull View noticeHost, boolean hudVisible) {
        int h = hudControls == null ? 0 : hudControls.getHeight();
        boolean inRoot = noticeHost.getParent() == host.playerOverlay;
        if (inRoot) return hudVisible ? -noticeLift(noticeHost) : 0f;
        return hudVisible ? 0f : h;
    }

    /**
     * Móvil: cuánto sube el aviso para quedar casi pegado encima de los controles. Antes subía
     * su altura entera, que incluye el relleno bajo la barra de navegación, y quedaba a la
     * altura de la carátula.
     */
    private int noticeLift(@NonNull View noticeHost) {
        if (hudControls == null || !(host.playerOverlay instanceof ViewGroup)) return 0;
        android.graphics.Rect r = new android.graphics.Rect(0, 0, hudControls.getWidth(), hudControls.getHeight());
        try {
            ((ViewGroup) host.playerOverlay).offsetDescendantRectToMyCoords(hudControls, r);
        } catch (IllegalArgumentException e) {
            return hudControls.getHeight();
        }
        int gap = Math.round(4 * noticeHost.getResources().getDisplayMetrics().density);
        return Math.max(0, noticeHost.getBottom() - r.top + gap);
    }

    /** Fondo de los controles para que el texto se lea sobre las imágenes (llega bajo la barra de navegación). */
    static final int HUD_BACKDROP = 0xE6000000;
    private boolean hudBackdrop = false;

    @Nullable private View[] hudIcons;

    /**
     * Fondo oscuro tras los controles: con carátula a pantalla completa o mientras hay fotos del
     * artista (incluida su búsqueda). Solo con la carátula, sin transiciones, no hace falta.
     */
    void setHudBackdrop(boolean on) {
        if (hudControls == null || on == hudBackdrop) return;
        hudBackdrop = on;
        if (on) hudControls.setBackgroundColor(HUD_BACKDROP);
        else hudControls.setBackground(null);
    }

    /**
     * Móvil: la barra de estado y los botones de navegación del sistema se ocultan con los
     * controles (sin tocar la pantalla) y vuelven con ellos al primer toque. Deslizar desde el
     * borde también los muestra. Al cerrar el reproductor se restauran ambas.
     */
    private void setNavBarsVisible(boolean visible) {
        if (!edgeToEdge) return;
        android.view.Window w = host.getWindow();
        if (w == null) return;
        androidx.core.view.WindowInsetsControllerCompat ctl =
                androidx.core.view.WindowCompat.getInsetsController(w, w.getDecorView());
        ctl.setSystemBarsBehavior(androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        if (visible) ctl.show(androidx.core.view.WindowInsetsCompat.Type.systemBars());
        else ctl.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars());
    }

    /** Ocultar deja la imagen y la lista; mostrar devuelve barra superior, controles y pista. */
    void setHudVisible(boolean visible) {
        if (host.playerOverlay == null) return;
        if (!visible) host.handler.removeCallbacks(hideHudTask);
        hudHidden = !visible;
        setNavBarsVisible(visible);
        // Oculto = invisible (también con carátula completa; la lista también, en reposo).
        float hiddenAlpha = 0f;
        if (hudControls != null) {
            hudControls.animate().alpha(visible ? 1f : hiddenAlpha).setDuration(visible ? 150 : 400).start();
        }
        // Avisos: con los controles ocultos bajan a su sitio (no se quedan flotando a media altura).
        View noticeHost = host.playerOverlay.findViewById(R.id.notice_host);
        if (noticeHost != null && hudControls != null) {
            noticeHost.animate().translationY(noticeOffset(noticeHost, visible))
                    .setDuration(visible ? 150 : 400).start();
        }
        setPlayerListIdle(!visible);
        if (hudTop instanceof ViewGroup) {
            // Uno a uno: con la lista abierta el ojo tachado sigue visible (es como se cierra).
            ViewGroup top = (ViewGroup) hudTop;
            for (int i = 0; i < top.getChildCount(); i++) {
                View c = top.getChildAt(i);
                boolean keep = c == playerEye && host.playerListVisible;
                float a = visible ? 1f : keep ? listIdleAlpha() : hiddenAlpha;
                c.animate().alpha(a).setDuration(visible ? 150 : 400).start();
            }
        }
        if (playerHint != null) {
            if (visible) {
                View f = host.getCurrentFocus();
                if (f != null && (MainActivity.isInside(f, hudTop) || MainActivity.isInside(f, hudControls))) showHintFor(f);
            } else {
                playerHint.setVisibility(View.INVISIBLE);
            }
        }
    }

    /**
     * Pone las filas en la lista del reproductor. Si es la misma pestaña, actualiza en sitio
     * (no se pierde el foco ni la posición al cambiar de canción).
     */
    void setPlayerRows(@NonNull ListView list, @NonNull List<String> labels, int tabId,
                               int playing) {
        android.widget.ListAdapter current = list.getAdapter();
        if (current instanceof MainActivity.PlayerRows && Integer.valueOf(tabId).equals(list.getTag())) {
            MainActivity.PlayerRows a = (MainActivity.PlayerRows) current;
            a.playing = playing;
            a.setNotifyOnChange(false);
            a.clear();
            a.addAll(labels);
            a.notifyDataSetChanged();
            return;
        }
        list.setTag(tabId);
        MainActivity.PlayerRows rows = playerRows(list, new ArrayList<>(labels));
        rows.playing = playing;
        list.setAdapter(rows);
    }

    MainActivity.PlayerRows playerRows(@NonNull ListView list, @NonNull List<String> labels) {
        return host.new PlayerRows(list, labels);
    }

    // ---- Móvil: reproductor bajo las barras del sistema (estado y navegación transparentes) ----
    private boolean edgeToEdge = false;
    private int savedStatusColor, savedNavColor;
    private boolean savedNavContrast = true;
    private int savedCutoutMode;
    /** Franja translúcida bajo la barra de estado: encima de la imagen, deja leer los íconos. */
    private static final int STATUS_SCRIM = 0x66000000;

    /** Fondos que llegan a los bordes; el resto de capas se separa de las barras con márgenes. */
    private static final int[] FULL_BLEED = {R.id.player_art_bg, R.id.player_art_bg_next,
            R.id.player_dynamic, R.id.player_dim};

    private void enterEdgeToEdge(@NonNull View overlay) {
        android.view.Window w = host.getWindow();
        if (w == null || !(overlay instanceof ViewGroup)) return;
        if (!edgeToEdge) {
            savedStatusColor = w.getStatusBarColor();
            savedNavColor = w.getNavigationBarColor();
            if (android.os.Build.VERSION.SDK_INT >= 29) savedNavContrast = w.isNavigationBarContrastEnforced();
            if (android.os.Build.VERSION.SDK_INT >= 28) savedCutoutMode = w.getAttributes().layoutInDisplayCutoutMode;
        }
        // La imagen ocupa también la zona de la cámara: al ocultar la barra de estado no se
        // desplaza (antes quedaba una franja negra y la imagen bajaba).
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            android.view.WindowManager.LayoutParams a = w.getAttributes();
            a.layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            w.setAttributes(a);
        }
        edgeToEdge = true;
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(w, false);
        w.setStatusBarColor(STATUS_SCRIM);
        w.setNavigationBarColor(android.graphics.Color.TRANSPARENT);
        if (android.os.Build.VERSION.SDK_INT >= 29) w.setNavigationBarContrastEnforced(false);
        androidx.core.view.WindowInsetsControllerCompat ctl =
                androidx.core.view.WindowCompat.getInsetsController(w, w.getDecorView());
        ctl.setAppearanceLightStatusBars(false);
        ctl.setAppearanceLightNavigationBars(false);
        ViewGroup root = (ViewGroup) overlay;
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            // Sin contar si están visibles: al ocultar la navegación nada se mueve.
            androidx.core.graphics.Insets bars = androidx.core.graphics.Insets.max(
                    insets.getInsetsIgnoringVisibility(androidx.core.view.WindowInsetsCompat.Type.systemBars()),
                    insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.displayCutout()));
            View controls = root.findViewById(R.id.player_controls);
            View list = root.findViewById(R.id.player_list_panel);
            for (int i = 0; i < root.getChildCount(); i++) {
                View c = root.getChildAt(i);
                boolean bleed = false;
                for (int id : FULL_BLEED) if (c.getId() == id) { bleed = true; break; }
                if (bleed || !(c.getLayoutParams() instanceof ViewGroup.MarginLayoutParams)) continue;
                ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) c.getLayoutParams();
                int[] base = (int[]) c.getTag(R.id.player_root);
                if (base == null) {
                    base = new int[]{lp.leftMargin, lp.topMargin, lp.rightMargin, lp.bottomMargin};
                    c.setTag(R.id.player_root, base);
                }
                // La columna de los controles llega al borde inferior: su fondo cubre la barra de
                // navegación y el contenido se separa de ella con relleno (abajo).
                boolean toBottom = controls != null && MainActivity.isInside(controls, c);
                lp.setMargins(base[0] + bars.left, base[1] + bars.top, base[2] + bars.right,
                        base[3] + (toBottom ? 0 : bars.bottom));
                c.setLayoutParams(lp);
                if (toBottom) {
                    padBottom(controls, bars.bottom);
                    if (list != null && MainActivity.isInside(list, c)) padBottom(list, bars.bottom);
                }
            }
            return insets;
        });
        androidx.core.view.ViewCompat.requestApplyInsets(root);
    }

    /** Relleno inferior original + {@code extra} (se guarda el original la primera vez). */
    private static void padBottom(@NonNull View v, int extra) {
        Integer base = (Integer) v.getTag(R.id.player_controls);
        if (base == null) {
            base = v.getPaddingBottom();
            v.setTag(R.id.player_controls, base);
        }
        v.setPadding(v.getPaddingLeft(), v.getPaddingTop(), v.getPaddingRight(), base + extra);
    }

    boolean isEdgeToEdge() { return edgeToEdge; }

    private void exitEdgeToEdge() {
        if (!edgeToEdge) return;
        setNavBarsVisible(true);
        edgeToEdge = false;
        hudBackdrop = false;
        android.view.Window w = host.getWindow();
        if (w == null) return;
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(w, true);
        Integer sectionBg = host.sectionNav.shownSectionBg;
        w.setStatusBarColor(sectionBg != null ? sectionBg : savedStatusColor);
        w.setNavigationBarColor(savedNavColor);
        if (android.os.Build.VERSION.SDK_INT >= 29) w.setNavigationBarContrastEnforced(savedNavContrast);
        host.sectionNav.paintNavBar();
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            android.view.WindowManager.LayoutParams a = w.getAttributes();
            a.layoutInDisplayCutoutMode = savedCutoutMode;
            w.setAttributes(a);
        }
    }

    void hidePlayerDialog(boolean returnFocus) {
        View preferredReturnFocus = returnFocus ? host.compactPlayerReturnFocus : null;
        if (returnFocus) host.compactPlayerReturnFocus = null;
        host.handler.removeCallbacks(hideHudTask);
        host.handler.removeCallbacks(listIdleTask);
        final com.directomp3.ui.DynamicCoverView dyn = playerDynamic;
        playerDynamic = null;
        playerAfkLogo = null;
        playerAfkShadow = null;
        playerEndedSince = 0L;
        playerHoldSince = 0L;
        hudTop = null;
        hudControls = null;
        hudIcons = null;
        playerListPanel = null;
        playerHint = null;
        playerEye = null;
        playerSeekForward = null;
        playerDownloadButton = null;
        playerSeeking = false;
        playerListView = null;
        playerTabs = null;
        playerBack = null;
        host.playerToggleList = null;
        host.playerPrevTrack = null;
        host.playerNextTrack = null;
        host.pSwipeMode = 0;
        clearSwipeArtwork(true);
        host.playerArtDirection = 0;
        playerArtTransitionRunning = false;
        host.pSwipeIgnore = false;
        hudHidden = false;
        swallowKeyUp = -1;
        if (playerHandler != null && playerUpdater != null) playerHandler.removeCallbacks(playerUpdater);
        playerHandler = null;
        playerUpdater = null;
        host.playerPending = null;
        navShownSongKey = null;
        host.updateLoader();
        // Primero devolver la pantalla principal y su foco; después quitar la capa. Si se quita
        // con el foco dentro, Android enfoca el primer botón visible del menú y abre esa sección.
        View mainRoot = host.findViewById(R.id.main_root);
        host.sectionNav.swappingList = true;
        try {
            if (mainRoot != null) mainRoot.setVisibility(View.VISIBLE);
            exitEdgeToEdge();
            if (host.playerOverlay != null) {
                View target = preferredReturnFocus;
                if (target == null || !target.isShown()) {
                    target = host.nowPlayingBoxView != null && host.nowPlayingBoxView.getVisibility() == View.VISIBLE
                            ? host.nowPlayingBoxView : host.currentNavButton();
                }
                if (target != null && (returnFocus || host.playerOverlay.hasFocus())) target.requestFocus();
                final View ov = host.playerOverlay;
                final ViewGroup parent = (ViewGroup) ov.getParent();
                if (returnFocus && host.isMobileUi && parent != null && !host.isFinishing()) {
                    if (dyn != null) dyn.freeze();
                    if (ov instanceof ViewGroup) {
                        ((ViewGroup) ov).setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
                    }
                    ov.animate().alpha(1f).translationY(ov.getHeight() + host.sectionNav.dp(24)).setDuration(220).setInterpolator(new android.view.animation.AccelerateInterpolator())
                            .withEndAction(() -> {
                                if (dyn != null) dyn.stop();
                                parent.removeView(ov);
                            })
                            .start();
                } else {
                    if (dyn != null) dyn.stop();
                    if (parent != null) parent.removeView(ov);
                }
                host.playerOverlay = null;
            }
        } finally {
            host.sectionNav.swappingList = false;
        }
    }

    void updatePlayerDialog(TextView title, TextView artist, TextView progress,
                                    ProgressBar progressBar, ImageButton playPause,
                                    ImageButton shuffle, ImageButton repeat,
                                    ImageButton favorite, ImageButton sleep) {
        if (host.playerController == null) return;
        Song current = host.playerController.getCurrentSong();
        Song shown = playerNavPreview != null ? playerNavPreview : current;
        String t = shown != null ? shown.displayTitle() : host.getString(R.string.no_song_playing);
        String a = shown != null ? shown.displaySubtitle() : "";
        if (!t.contentEquals(title.getText())) title.setText(t);
        if (!a.contentEquals(artist.getText())) artist.setText(a);
        boolean playing = host.playerController.isPlaying();
        playPause.setImageResource(playing ? R.drawable.ic_pause : R.drawable.ic_play);
        CharSequence desc = host.getString(playing ? R.string.pause : R.string.play);
        if (!desc.equals(playPause.getContentDescription())) {
            playPause.setContentDescription(desc);
            if (playPause.hasFocus()) showHintFor(playPause);
        }
        shuffle.setActivated(host.playerController.isShuffleEnabled());
        int rm = host.playerController.getRepeatMode();
        repeat.setActivated(rm != Player.REPEAT_MODE_OFF);
        repeat.setImageResource(rm == Player.REPEAT_MODE_ONE ? R.drawable.ic_mdi_repeat_one
                : rm == Player.REPEAT_MODE_ALL ? R.drawable.ic_mdi_repeat : R.drawable.ic_mdi_repeat_off);
        boolean fav = current != null && host.favoritesManager.isFavorite(current);
        if (favorite.isActivated() != fav || favorite.getTag() == null) {
            favorite.setTag(Boolean.TRUE);
            favorite.setActivated(fav);
            favorite.setImageResource(fav ? R.drawable.ic_mdi_star : R.drawable.ic_mdi_star_outline);
            favorite.setImageTintList(fav ? favoriteTint() : ContextCompat.getColorStateList(host, R.color.player_toggle));
        }
        sleep.setActivated(host.sleepAtMs > 0);
        TextView badge = host.playerOverlay == null ? null : host.playerOverlay.findViewById(R.id.p_sleep_badge);
        if (badge != null) {
            long left = host.sleepAtMs - System.currentTimeMillis();
            if (host.sleepAtMs > 0 && left > 0) {
                badge.setText(String.valueOf((left + 59_999L) / 60_000L));
                badge.setVisibility(View.VISIBLE);
            } else {
                badge.setVisibility(View.GONE);
            }
        }
        if (playerDownloadButton != null) {
            if (current != null && current.isOnline() && host.downloadsAvailable()) {
                playerDownloadButton.setVisibility(View.VISIBLE);
                host.rowActions.paintDownloadIcon(playerDownloadButton, DownloadsController.isDownloaded(current.title, current.artist), false);
            } else {
                playerDownloadButton.setVisibility(View.GONE);
            }
        }
        long pos = host.playerController.getCurrentPositionMs();
        long dur = host.playerController.getDurationMs();
        if (dur <= 0 && current != null) dur = current.durationMs;
        if (playerNavPreview != null && !sameSong(playerNavPreview, current)) {
            pos = 0;
            dur = playerNavPreview.durationMs;
        }
        if (!playerSeeking) {
            progress.setText(host.formatTime(pos) + " / " + host.formatTime(dur));
            progressBar.setProgress(dur > 0 ? (int) Math.min(1000, pos * 1000 / dur) : 0);
        }
    }

    /** Estrella activa: amarillo-naranja (también con foco: el foco ya es oscuro). */
    @NonNull
    android.content.res.ColorStateList favoriteTint() {
        return android.content.res.ColorStateList.valueOf(ContextCompat.getColor(host, R.color.favorite));
    }

    @NonNull
    static String joinErrors(@NonNull List<String> errors) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < errors.size(); i++) {
            if (i > 0) sb.append(" · ");
            sb.append(errors.get(i));
        }
        return sb.toString();
    }

    void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) host.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
        if (imm != null && host.onlineQueryInput != null) {
            imm.hideSoftInputFromWindow(host.onlineQueryInput.getWindowToken(), 0);
        }
    }
}
