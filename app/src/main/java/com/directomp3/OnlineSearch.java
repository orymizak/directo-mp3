package com.directomp3;

import android.net.Uri;
import android.util.Log;
import android.view.View;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;
import com.directomp3.model.Song;
import com.directomp3.online.ExtractedSource;
import com.directomp3.online.OnlineSearchCoordinator;
import com.directomp3.online.OnlineTrack;
import com.directomp3.ui.Notice;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Extraído de {@link MainActivity} (refactorización 15-12-2026): Búsqueda online.
 * Accede a la actividad mediante {@code host}.
 */
final class OnlineSearch {

    final MainActivity host;

    OnlineSearch(MainActivity host) {
        this.host = host;
    }

    final AtomicInteger extractGeneration = new AtomicInteger(0);
    @Nullable String autoplayPrefetchedUrl = null;

    // ---- Búsqueda online ----
    void showOnlineSearch() {
        if (!host.appSettings.isOnlineSearchEnabled()) {
            Notice.makeText(host, R.string.online_disabled, Toast.LENGTH_SHORT).show();
            return;
        }

        host.sectionNav.enterMode(MainActivity.MODE_ONLINE);
        host.setLoading(false, null);
        renderOnlineState();
    }

    void renderOnlineState() {
        host.sectionNav.updateNavCounts();
        if (host.mode != MainActivity.MODE_ONLINE) return;
        if (!host.onlineTracks.isEmpty()) {
            host.sectionNav.swapAdapter(host.onlineAdapter);
            host.onlineAdapter.setTracks(host.onlineTracks);
            host.listView.setVisibility(View.VISIBLE);
            host.statusText.setVisibility(View.GONE);
            host.countText.setText(host.getString(R.string.online_results_count, host.onlineTracks.size()));
            host.onlineAdapter.setMore(host.onlineHasMore, host.onlineMoreLoading, this::loadMoreOnline);
            return;
        }
        // Sin búsqueda todavía: el historial de búsquedas (si lo hay) en lugar del texto de ayuda.
        if (!host.onlineSearchCompleted && host.sectionSearch.showOnlineRestingHistory()) return;
        host.sectionNav.parkFocusBeforeHidingList();
        host.listView.setVisibility(View.GONE);
        host.countText.setText("");
        host.statusText.setVisibility(View.VISIBLE);
        if (!host.onlineSearchCompleted) {
            host.statusText.setText(R.string.online_search_prompt);
        } else if (host.lastOnlineNoProviders) {
            host.statusText.setText(R.string.online_no_providers);
        } else if (host.lastOnlineError != null) {
            host.statusText.setText(host.getString(R.string.online_search_error, host.lastOnlineError));
        } else {
            host.statusText.setText(host.getString(R.string.online_search_empty, host.lastOnlineQuery));
        }
    }

    void performLocalSearch() {
        String query = host.sectionSearch.inputText();
        host.sectionQuery[host.mode] = query;
        if (!query.isEmpty()) host.searchHistory.add(MainActivity.SECTION_KEYS[host.mode], query);
        host.sectionSearch.rerenderSection();
        host.sectionSearch.updateClearButton();
        host.sectionNav.rememberExpandedSearchState();
        boolean shown = host.listView.getVisibility() == View.VISIBLE;
        if (shown && !host.isMobileUi) host.sectionNav.focusFirstRow();
        // Retroalimentación también en las secciones locales (antes solo la daba Buscar online).
        if (!query.isEmpty()) {
            int n = shown && host.listView.getAdapter() != null ? host.listView.getAdapter().getItemCount() : 0;
            Notice.makeText(host, n == 0 ? host.getString(R.string.online_search_empty, query)
                    : n == 1 ? host.getString(R.string.search_found_one)
                    : host.getString(R.string.search_found, n), Toast.LENGTH_SHORT).show();
        }
    }

    void performOnlineSearch() {
        if (!host.appSettings.isOnlineSearchEnabled()) {
            Notice.makeText(host, R.string.online_disabled, Toast.LENGTH_SHORT).show();
            return;
        }
        String query = host.sectionSearch.inputText();
        if (query.isEmpty()) {
            Notice.makeText(host, R.string.online_empty_query, Toast.LENGTH_SHORT).show();
            host.onlineQueryInput.requestFocus();
            return;
        }
        host.playerScreen.hideKeyboard();
        host.sectionQuery[MainActivity.MODE_ONLINE] = query;
        host.sectionSearch.updateClearButton();
        host.searchHistory.add(MainActivity.SECTION_KEYS[MainActivity.MODE_ONLINE], query);
        host.lastOnlineQuery = query;
        host.lastOnlineError = null;
        host.lastOnlineNoProviders = false;
        host.onlineSearchCompleted = false;
        host.sectionSearch.updateClearButton();

        final int generation = host.onlineSearchGeneration.incrementAndGet();
        host.setLoading(true, host.getString(R.string.searching_online));
        host.countText.setText("");
        try {
            host.onlineExecutor.execute(() -> {
                OnlineSearchCoordinator.SearchOutcome outcome = host.onlineSearchCoordinator.search(query);
                host.runOnUiThread(() -> {
                    if (host.isFinishing() || host.isDestroyed() || generation != host.onlineSearchGeneration.get()) return;
                    host.onlineSearchCompleted = true;
                    if (host.mode == MainActivity.MODE_ONLINE) host.setLoading(false, null);
                    if (outcome.noProvidersEnabled) {
                        host.onlineTracks = new ArrayList<>();
                        host.lastOnlineNoProviders = true;
                    } else if (outcome.isTotalFailure()) {
                        host.onlineTracks = new ArrayList<>();
                        host.lastOnlineError = PlayerScreen.joinErrors(outcome.errors);
                    } else {
                        host.onlineTracks = new ArrayList<>(outcome.tracks);
                    }
                    host.onlineHasMore = outcome.hasMore;
                    host.onlineMoreLoading = false;
                    host.sectionNav.rememberExpandedSearchState();
                    if (host.mode == MainActivity.MODE_ONLINE) {
                        renderOnlineState();
                        if (!host.onlineTracks.isEmpty()) host.sectionNav.focusFirstRow();
                    }
                });
            });
        } catch (RejectedExecutionException ignored) {
            if (host.mode == MainActivity.MODE_ONLINE) {
                host.setLoading(false, null);
                host.lastOnlineError = host.getString(R.string.scan_error);
                host.onlineSearchCompleted = true;
                renderOnlineState();
                host.sectionNav.rememberExpandedSearchState();
            }
        }
    }

    /** La secuencia del reproductor (resultados online) sigue con los nuevos resultados. */
    void appendToOnlineSequence(@NonNull List<OnlineTrack> fresh) {
        List<Song> seq = host.historyPlayback.seqList;
        if (!host.playerScreen.seqFromOnlineSearch || seq == null || fresh.isEmpty()) return;
        List<Song> grown = new ArrayList<>(seq);
        int oldSize = grown.size();
        List<Song> added = new ArrayList<>();
        for (OnlineTrack t : fresh) {
            added.add(host.sectionNav.onlineSavedSong(t.pageUrl, t.title, t.artistOrChannel, t.providerName,
                    t.durationMs, t.thumbnailUrl));
        }
        grown.addAll(added);
        host.historyPlayback.seqList = grown;
        host.playerScreen.onlineSeqSource = grown;
        if (host.historyPlayback.seqNext < 0 && !host.historyPlayback.seqExtracting) host.historyPlayback.seqNext = oldSize;
        if (host.playerScreen.navList != null && host.playerScreen.navSeq == seq && host.playerScreen.navSeqIdx != null) {
            for (int k = 0; k < added.size(); k++) {
                host.playerScreen.navList.add(added.get(k));
                host.playerScreen.navSeqIdx.add(oldSize + k);
            }
            host.playerScreen.navSeq = grown;
        }
        // La reproducción se había quedado al final: sigue con la primera nueva.
        if (host.playerController != null && host.playerController.isEnded() && host.playerPending == null
                && host.historyPlayback.extractingPageUrl == null && !host.playerScreen.navPending()) {
            host.historyPlayback.seqNextRequested = true;
            host.historyPlayback.extendSequence();
        }
    }

    /** "Ver más": siguiente página del proveedor preferido, añadida al final de la lista. */
    void loadMoreOnline() {
        if (host.onlineMoreLoading || !host.onlineHasMore) return;
        host.onlineMoreLoading = true;
        host.onlineAdapter.setMore(true, true, this::loadMoreOnline);
        final int generation = host.onlineSearchGeneration.get();
        // Cada página de YouTube trae pocos resultados útiles (canales/listas se descartan y
        // muchos se repiten): se piden páginas seguidas hasta reunir 20 nuevos (máx. 4).
        final java.util.Set<String> seen = new java.util.HashSet<>();
        for (OnlineTrack t : host.onlineTracks) seen.add(t.pageUrl);
        try {
            host.onlineExecutor.execute(() -> {
                List<OnlineTrack> fresh = new ArrayList<>();
                boolean hasMore = true;
                for (int page = 0; page < 4 && hasMore && fresh.size() < 20; page++) {
                    if (generation != host.onlineSearchGeneration.get()) return;
                    OnlineSearchCoordinator.SearchOutcome more = host.onlineSearchCoordinator.searchMore();
                    for (OnlineTrack t : more.tracks) if (seen.add(t.pageUrl)) fresh.add(t);
                    hasMore = more.hasMore && !more.tracks.isEmpty();
                }
                final boolean anyMore = hasMore;
                host.runOnUiThread(() -> {
                    if (host.isFinishing() || host.isDestroyed() || generation != host.onlineSearchGeneration.get()) return;
                    host.onlineMoreLoading = false;
                    host.onlineHasMore = anyMore && !fresh.isEmpty();
                    if (fresh.isEmpty()) {
                        Notice.makeText(host, R.string.online_more_none, Toast.LENGTH_SHORT).show();
                    }
                    List<OnlineTrack> grown = new ArrayList<>(host.onlineTracks);
                    grown.addAll(fresh);
                    host.onlineTracks = grown;
                    if (host.autoplayList != null) host.autoplayList = new ArrayList<>(grown);
                    appendToOnlineSequence(fresh);
                    if (host.mode == MainActivity.MODE_ONLINE && host.listView.getAdapter() == host.onlineAdapter) {
                        int oldCount = grown.size() - fresh.size();
                        // Si "Ver más" tiene el foco, pasarlo a la última fila antes de quitar la
                        // fila (si no, Android lo manda al menú y cambia de sección).
                        View f = host.getCurrentFocus();
                        boolean moreFocused = f != null && f.getParent() == host.listView
                                && host.listView.getChildAdapterPosition(f) == oldCount;
                        if (moreFocused) {
                            RecyclerView.ViewHolder last = host.listView.findViewHolderForAdapterPosition(oldCount - 1);
                            if (last != null) last.itemView.requestFocus();
                        }
                        host.onlineAdapter.appendTracks(fresh);
                        host.onlineAdapter.setMore(host.onlineHasMore, false, this::loadMoreOnline);
                        host.countText.setText(host.getString(R.string.online_results_count, host.onlineTracks.size()));
                        if (moreFocused && !fresh.isEmpty()) {
                            host.listView.post(() -> {
                                RecyclerView.ViewHolder first = host.listView.findViewHolderForAdapterPosition(oldCount);
                                if (first != null) first.itemView.requestFocus();
                            });
                        }
                    }
                });
            });
        } catch (RejectedExecutionException ignored) {
            host.onlineMoreLoading = false;
        }
    }

    @NonNull
    static Song playableOf(@NonNull OnlineTrack track, @NonNull ExtractedSource source) {
        return new Song(track.pageUrl.hashCode(), track.title, track.artistOrChannel, track.providerName,
                track.durationMs, Uri.parse(source.streamUrl), "online", track.thumbnailUrl, track.pageUrl);
    }

    /** Extrae el audio en segundo plano y entrega la canción reproducible en el hilo principal. */
    void extractThen(@NonNull OnlineTrack track, @NonNull Consumer<Song> then) {
        Notice extracting = Notice.makeText(host, R.string.extracting_audio, Toast.LENGTH_LONG).sticky();
        extracting.show();
        host.setCardBusy(true);
        try {
            host.onlineExecutor.execute(() -> {
                try {
                    Song playable = playableOf(track, host.onlineSourceExtractor.extract(track));
                    host.runOnUiThread(() -> {
                        extracting.dismiss();
                        host.setCardBusy(false);
                        if (host.isFinishing() || host.isDestroyed()) return;
                        then.accept(playable);
                    });
                } catch (Exception e) {
                    host.runOnUiThread(() -> {
                        extracting.dismiss();
                        host.setCardBusy(false);
                        if (host.isFinishing() || host.isDestroyed()) return;
                        Notice.makeText(host, host.getString(R.string.online_extract_error, errorText(e)),
                                Toast.LENGTH_LONG).show();
                    });
                }
            });
        } catch (RejectedExecutionException ignored) { }
    }

    @NonNull
    static String errorText(@NonNull Exception e) {
        android.util.Log.w("DirectoOnline", "online error", e);
        String detail = e.getMessage();
        return detail == null || detail.trim().isEmpty() ? e.getClass().getSimpleName() : detail;
    }

    /**
     * Reproduce un resultado online. Si viene de la lista de resultados (position ≥ 0), al
     * terminar sigue con el siguiente resultado (se prepara por adelantado en la cola).
     */
    void onOnlineTrackClicked(int position, @NonNull OnlineTrack track) {
        final int generation = extractGeneration.incrementAndGet();
        host.historyPlayback.extractingPageUrl = track.pageUrl;
        host.historyPlayback.cancelSequence();
        if (position >= 0) host.onlineAdapter.setActivePosition(position);
        Notice extracting = Notice.makeText(host, R.string.extracting_audio, Toast.LENGTH_LONG).sticky();
        extracting.show();
        host.setCardBusy(true);
        if (position >= 0 && position < host.onlineTracks.size()
                && host.onlineTracks.get(position).pageUrl.equals(track.pageUrl)) {
            host.autoplayList = new ArrayList<>(host.onlineTracks);
            host.autoplayIndex = position;
        } else {
            host.autoplayList = null;
            host.autoplayIndex = -1;
        }
        autoplayPrefetchedUrl = null;
        host.autoplayGeneration.incrementAndGet();

        try {
            host.onlineExecutor.execute(() -> {
                try {
                    Song playable = playableOf(track, host.onlineSourceExtractor.extract(track));
                    host.runOnUiThread(() -> {
                        extracting.dismiss();
                        host.setCardBusy(false);
                        if (host.isFinishing() || host.isDestroyed() || generation != extractGeneration.get()) return;
                        host.historyPlayback.extractingPageUrl = null;
                        if (host.playerController != null) {
                            host.playerController.playQueue(Collections.singletonList(playable), 0);
                        }
                        host.historyPlayback.extendSequence();
                        host.historyPlayback.extendSequenceBackward();
                        host.historyManager.recordPlay(playable.title, playable.artist, playable.album,
                                playable.uri.toString(), track.pageUrl, track.providerName,
                                track.thumbnailUrl, track.durationMs);
                        prefetchNextResult();
                    });
                } catch (Exception e) {
                    host.runOnUiThread(() -> {
                        if (host.isFinishing() || host.isDestroyed() || generation != extractGeneration.get()) return;
                        host.historyPlayback.extractingPageUrl = null;
                        extracting.dismiss();
                        host.setCardBusy(false);
                        host.onlineAdapter.setActivePosition(-1);
                        host.playerScreen.clearPlayerPending();
                        host.historyPlayback.cancelSequence();
                        Notice.makeText(host, host.getString(R.string.online_extract_error, errorText(e)),
                                Toast.LENGTH_LONG).show();
                    });
                }
            });
        } catch (RejectedExecutionException ignored) {
            host.historyPlayback.extractingPageUrl = null;
            host.onlineAdapter.setActivePosition(-1);
        }
    }

    /** Añade a la cola el siguiente resultado online, para que la reproducción continúe sola. */
    void prefetchNextResult() {
        List<OnlineTrack> list = host.autoplayList;
        if (list == null || host.playerController == null) return;
        int next = host.autoplayIndex + 1;
        if (next >= list.size()) return;
        // Ya hay algo después de la canción actual: no hace falta.
        if (host.playerController.getQueuePosition() < host.playerController.getQueueSize() - 1) return;
        OnlineTrack nextTrack = list.get(next);
        if (nextTrack.pageUrl.equals(autoplayPrefetchedUrl)) return;
        autoplayPrefetchedUrl = nextTrack.pageUrl;
        final int gen = host.autoplayGeneration.get();
        try {
            host.prefetchExecutor.execute(() -> {
                try {
                    Song playable = playableOf(nextTrack, host.onlineSourceExtractor.extract(nextTrack));
                    host.runOnUiThread(() -> {
                        if (host.isFinishing() || host.isDestroyed() || gen != host.autoplayGeneration.get()) return;
                        host.playerController.addToQueue(playable);
                    });
                } catch (Exception e) {
                    host.runOnUiThread(() -> {
                        if (gen != host.autoplayGeneration.get()) return;
                        // No se pudo preparar: saltar al siguiente resultado.
                        host.autoplayIndex = next;
                        autoplayPrefetchedUrl = null;
                        prefetchNextResult();
                    });
                }
            });
        } catch (RejectedExecutionException ignored) { }
    }

    /** Al pasar a la siguiente canción de los resultados: marcarla, guardarla y preparar la otra. */
    void onCurrentSongChanged(@Nullable Song current) {
        host.historyPlayback.extendSequence();
        host.historyPlayback.extendSequenceBackward();
        if (host.mode == MainActivity.MODE_ONLINE && current != null && current.pageUrl != null) {
            for (int i = 0; i < host.onlineTracks.size(); i++) {
                if (host.onlineTracks.get(i).pageUrl.equals(current.pageUrl)) {
                    host.onlineAdapter.setActivePosition(i);
                    break;
                }
            }
        }
        List<OnlineTrack> list = host.autoplayList;
        if (current == null || list == null || current.pageUrl == null) return;
        for (int i = host.autoplayIndex + 1; i < list.size(); i++) {
            if (list.get(i).pageUrl.equals(current.pageUrl)) {
                host.autoplayIndex = i;
                if (host.mode == MainActivity.MODE_ONLINE && host.onlineTracks == list) host.onlineAdapter.setActivePosition(i);
                else if (host.mode == MainActivity.MODE_ONLINE && i < host.onlineTracks.size()
                        && host.onlineTracks.get(i).pageUrl.equals(current.pageUrl)) {
                    host.onlineAdapter.setActivePosition(i);
                }
                host.historyManager.recordPlay(current.title, current.artist, current.album,
                        current.uri.toString(), current.pageUrl, current.album,
                        current.artworkUrl, current.durationMs);
                prefetchNextResult();
                return;
            }
        }
    }
}
