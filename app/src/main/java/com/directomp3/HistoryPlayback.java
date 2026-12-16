package com.directomp3;

import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.directomp3.model.Song;
import com.directomp3.online.OnlineTrack;
import com.directomp3.ui.Notice;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Extraído de {@link MainActivity} (refactorización 15-12-2026): Reproducir el historial en el orden visible.
 * Accede a la actividad mediante {@code host}.
 */
final class HistoryPlayback {

    final MainActivity host;

    HistoryPlayback(MainActivity host) {
        this.host = host;
    }

    /** pageUrl del resultado online que se está extrayendo para reproducir (null si ninguno). */
    @Nullable String extractingPageUrl;

    // ---- Reproducir el historial en el orden visible ----

    /** Colección que se está reproduciendo en orden, o null. */
    @Nullable List<Song> seqList;
    /** Siguiente posición de {@link #seqList} que falta añadir a la cola. */
    int seqNext = -1;
    /** Posición anterior a la cola ya preparada. */
    int seqPrev = -1;
    boolean seqExtracting = false;
    boolean seqPrepending = false;
    boolean seqNextRequested = false;
    boolean seqPreviousRequested = false;
    final AtomicInteger seqGeneration = new AtomicInteger(0);

    void cancelSequence() {
        host.playerScreen.seqFromOnlineSearch = false;
        host.playerScreen.onlineSeqSource = null;
        seqList = null;
        seqNext = -1;
        seqPrev = -1;
        seqExtracting = false;
        seqPrepending = false;
        seqNextRequested = false;
        seqPreviousRequested = false;
        seqGeneration.incrementAndGet();
    }

    void playOnlineSearchSequence(int index) {
        if (index < 0 || index >= host.onlineTracks.size()) return;
        OnlineTrack tapped = host.onlineTracks.get(index);
        // Segundo toque sobre la que ya suena: abre el reproductor (como en las listas locales).
        Song current = host.playerController == null ? null : host.playerController.getCurrentSong();
        if (current != null && tapped.pageUrl.equals(current.pageUrl)) {
            host.playerScreen.showPlayerDialog();
            return;
        }
        // Segundo toque mientras se extrae esa misma: no reinicia la extracción.
        if (tapped.pageUrl.equals(extractingPageUrl)) return;
        List<Song> sequence = new ArrayList<>(host.onlineTracks.size());
        for (OnlineTrack track : host.onlineTracks) {
            sequence.add(host.sectionNav.onlineSavedSong(track.pageUrl, track.title, track.artistOrChannel,
                    track.providerName, track.durationMs, track.thumbnailUrl));
        }
        host.onlineAdapter.setActivePosition(index);
        playSequence(sequence, index);
        if (seqList != null) {
            host.playerScreen.seqFromOnlineSearch = true;
            host.playerScreen.onlineSeqSource = seqList;
        }
    }

    /**
     * Reproduce {@code list[index]} y sigue con las demás en el orden visible. Las locales
     * consecutivas entran a la cola enseguida; cada online se extrae justo antes de hacer falta
     * (sus enlaces caducan). Las canciones borradas se saltan.
     */
    void playSequence(@NonNull List<Song> list, int index) {
        if (index < 0 || index >= list.size() || host.playerController == null) return;
        Song selected = list.get(index);
        if ("missing".equals(selected.source)) {
            cancelSequence();
            List<Song> copy = new ArrayList<>(list);
            final int gen = seqGeneration.get();
            host.sectionNav.playMissingOnline(selected, track -> {
                if (gen != seqGeneration.get()) return;
                copy.set(index, host.sectionNav.onlineSavedSong(track.pageUrl, track.title,
                        track.artistOrChannel, track.providerName, track.durationMs,
                        track.thumbnailUrl));
                playSequence(copy, index);
            });
            return;
        }
        List<Song> copy = new ArrayList<>(list);
        if (selected.isOnline()) {
            host.onlineSearch.onOnlineTrackClicked(-1, host.sectionNav.trackOf(selected));
            seqList = copy;
            seqNext = index + 1;
            seqPrev = index - 1;
            return;
        }
        cancelSequence();
        host.autoplayList = null;
        host.autoplayGeneration.incrementAndGet();
        List<Song> queue = new ArrayList<>();
        int start = index;
        while (start > 0 && !copy.get(start - 1).isOnline()) start--;
        for (int i = start; i < index; i++) {
            Song previous = copy.get(i);
            if (!"missing".equals(previous.source)) queue.add(previous);
        }
        int startQueueIndex = queue.size();
        queue.add(selected);
        int i = index + 1;
        for (; i < copy.size(); i++) {
            Song s = copy.get(i);
            if ("missing".equals(s.source)) continue;
            if (s.isOnline()) break;
            queue.add(s);
        }
        seqList = copy;
        seqNext = i;
        seqPrev = start - 1;
        host.playerController.playQueue(queue, startQueueIndex);
        extendSequence();
        extendSequenceBackward();
        host.historyManager.recordPlay(selected.title, selected.artist, selected.album,
                selected.uri.toString(), selected.uri.toString(), "local", selected.artworkUrl,
                selected.durationMs);
        if (selected.needsMetadataEnrichment()) {
            host.metadataRepository.enrichSongPriority(selected, host::onSongEnriched);
        }
    }

    /** Cuando la canción actual es la última de la cola, añade las siguientes de la secuencia. */
    void extendSequence() {
        List<Song> list = seqList;
        if (list == null || host.playerController == null || seqExtracting) return;
        if (host.playerController.getQueuePosition() < host.playerController.getQueueSize() - 1) return;
        if (host.playerScreen.seqFromOnlineSearch && (seqNext < 0 || seqNext >= list.size() - 3)) host.playerScreen.maybeLoadMoreForPlayer(list.size());
        int i = seqNext;
        if (i < 0) return; // secuencia terminada hacia adelante (seqList sigue por las anteriores)
        List<Song> locals = new ArrayList<>();
        while (i < list.size()) {
            Song s = list.get(i);
            if ("missing".equals(s.source)) { i++; continue; }
            if (s.isOnline()) break;
            locals.add(s);
            i++;
        }
        if (!locals.isEmpty()) {
            for (Song s : locals) host.playerController.addToQueue(s);
            seqNext = i;
            seekNextSequenceItemIfRequested();
            return;
        }
        if (i >= list.size()) {
            seqNext = -1;
            seqNextRequested = false;
            if (seqPrev < 0 && !seqPrepending) seqList = null;
            return;
        }
        OnlineTrack next = host.sectionNav.trackOf(list.get(i));
        seqNext = i + 1;
        seqExtracting = true;
        final int gen = seqGeneration.get();
        try {
            host.prefetchExecutor.execute(() -> {
                try {
                    Song playable = OnlineSearch.playableOf(next, host.onlineSourceExtractor.extract(next));
                    host.runOnUiThread(() -> {
                        if (host.isFinishing() || host.isDestroyed() || gen != seqGeneration.get()) return;
                        seqExtracting = false;
                        host.playerController.addToQueue(playable);
                        seekNextSequenceItemIfRequested();
                    });
                } catch (Exception e) {
                    host.runOnUiThread(() -> {
                        if (host.isFinishing() || host.isDestroyed() || gen != seqGeneration.get()) return;
                        seqExtracting = false;
                        extendSequence(); // no se pudo: la siguiente
                    });
                }
            });
        } catch (RejectedExecutionException ignored) {
            seqExtracting = false;
        }
    }

    /** Prepara hacia atrás la parte anterior, extrayendo online solo cuando haga falta. */
    void extendSequenceBackward() {
        List<Song> list = seqList;
        if (list == null || host.playerController == null || seqPrepending) return;
        int i = seqPrev;
        List<Song> localSongs = new ArrayList<>();
        while (i >= 0) {
            Song previous = list.get(i);
            if ("missing".equals(previous.source)) {
                i--;
                continue;
            }
            if (previous.isOnline()) break;
            localSongs.add(previous);
            i--;
        }
        Collections.reverse(localSongs);
        if (!localSongs.isEmpty()) {
            host.playerController.addToQueueStart(localSongs);
            seqPrev = i;
            seekPreviousSequenceItemIfRequested();
            if (seqPrev < 0 && seqNext < 0) seqList = null;
            else extendSequenceBackward();
            return;
        }
        if (i < 0) {
            seqPrev = -1;
            seqPreviousRequested = false;
            if (seqNext < 0) seqList = null;
            return;
        }

        Song previous = list.get(i);
        seqPrev = i - 1;
        seqPrepending = true;
        final int gen = seqGeneration.get();
        try {
            host.prefetchExecutor.execute(() -> {
                try {
                    OnlineTrack previousTrack = host.sectionNav.trackOf(previous);
                    Song playable = OnlineSearch.playableOf(previousTrack,
                            host.onlineSourceExtractor.extract(previousTrack));
                    host.runOnUiThread(() -> {
                        if (host.isFinishing() || host.isDestroyed() || gen != seqGeneration.get()) return;
                        seqPrepending = false;
                        host.playerController.addToQueueStart(Collections.singletonList(playable));
                        seekPreviousSequenceItemIfRequested();
                        extendSequenceBackward();
                    });
                } catch (Exception e) {
                    host.runOnUiThread(() -> {
                        if (host.isFinishing() || host.isDestroyed() || gen != seqGeneration.get()) return;
                        seqPrepending = false;
                        Notice.makeText(host, host.getString(R.string.online_extract_error, OnlineSearch.errorText(e)),
                                Toast.LENGTH_LONG).show();
                        extendSequenceBackward();
                    });
                }
            });
        } catch (RejectedExecutionException e) {
            seqPrepending = false;
            Notice.makeText(host, host.getString(R.string.online_extract_error, OnlineSearch.errorText(e)),
                    Toast.LENGTH_LONG).show();
        }
    }

    void seekPreviousSequenceItemIfRequested() {
        if (!seqPreviousRequested) return;
        seqPreviousRequested = false;
        host.playerController.previous();
    }

    void seekNextSequenceItemIfRequested() {
        if (!seqNextRequested) return;
        seqNextRequested = false;
        host.playerController.next();
    }
}
