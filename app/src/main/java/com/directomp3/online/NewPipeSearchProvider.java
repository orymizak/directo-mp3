package com.directomp3.online;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.schabi.newpipe.extractor.Image;
import org.schabi.newpipe.extractor.InfoItem;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.search.SearchInfo;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;

import java.util.ArrayList;
import java.util.List;

/**
 * Proveedor de búsqueda online basado en {@link StreamingService} de NewPipe Extractor.
 */
public class NewPipeSearchProvider implements OnlineSearchProvider {

    private static final int MAX_RESULTS_PER_PROVIDER = 40;

    @NonNull
    private final String id;
    @NonNull
    private final String displayName;
    @NonNull
    private final StreamingService service;

    public NewPipeSearchProvider(@NonNull String id,
                                 @NonNull String displayName,
                                 @NonNull StreamingService service) {
        this.id = id;
        this.displayName = displayName;
        this.service = service;
    }

    @NonNull
    @Override
    public String getId() {
        return id;
    }

    @NonNull
    @Override
    public String getDisplayName() {
        return displayName;
    }

    @NonNull
    @Override
    public List<OnlineTrack> search(@NonNull String query) throws Exception {
        String trimmed = query.trim();
        if (trimmed.isEmpty()) {
            return new ArrayList<>();
        }
        NewPipeInit.ensureInitialized();
        org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler handler =
                service.getSearchQHFactory().fromQuery(trimmed);
        SearchInfo searchInfo = SearchInfo.getInfo(service, handler);
        synchronized (this) {
            pageHandler = handler;
            nextPage = searchInfo.getNextPage();
        }
        return toTracks(searchInfo.getRelatedItems());
    }

    private org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler pageHandler;
    private org.schabi.newpipe.extractor.Page nextPage;

    /** ¿Hay otra página para la última búsqueda? */
    public synchronized boolean hasMore() {
        return pageHandler != null && org.schabi.newpipe.extractor.Page.isValid(nextPage);
    }

    /** Siguiente página de la última búsqueda (vacía si no hay más). Bloquea. */
    @NonNull
    public List<OnlineTrack> searchMore() throws Exception {
        org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler handler;
        org.schabi.newpipe.extractor.Page page;
        synchronized (this) {
            handler = pageHandler;
            page = nextPage;
        }
        if (handler == null || !org.schabi.newpipe.extractor.Page.isValid(page)) return new ArrayList<>();
        NewPipeInit.ensureInitialized();
        org.schabi.newpipe.extractor.ListExtractor.InfoItemsPage<InfoItem> more =
                SearchInfo.getMoreItems(service, handler, page);
        synchronized (this) {
            if (pageHandler == handler) nextPage = more.getNextPage();
        }
        return toTracks(more.getItems());
    }

    @NonNull
    private List<OnlineTrack> toTracks(@Nullable List<InfoItem> items) {
        List<OnlineTrack> results = new ArrayList<>();
        if (items == null) {
            return results;
        }
        for (InfoItem item : items) {
            if (Thread.currentThread().isInterrupted()) {
                break;
            }
            if (!(item instanceof StreamInfoItem)) {
                continue;
            }
            StreamInfoItem stream = (StreamInfoItem) item;
            String url = stream.getUrl();
            String name = stream.getName();
            if (url == null || url.trim().isEmpty() || name == null || name.trim().isEmpty()) {
                continue;
            }
            long durationSec = stream.getDuration();
            long durationMs = durationSec > 0L ? durationSec * 1_000L : 0L;
            String thumbnailUrl = pickThumbnail(stream.getThumbnails());
            results.add(new OnlineTrack(
                    id,
                    displayName,
                    name,
                    stream.getUploaderName(),
                    durationMs,
                    thumbnailUrl,
                    url));
            if (results.size() >= MAX_RESULTS_PER_PROVIDER) {
                break;
            }
        }
        return results;
    }

    @Nullable
    static String pickThumbnail(@Nullable List<Image> images) {
        if (images == null || images.isEmpty()) {
            return null;
        }
        // La más grande hasta 1280 px (en YouTube, hq720 = 1280×720, 16:9 y sin barras
        // negras): nítida en pantalla grande; las listas la decodifican reducida.
        String fallback = null;
        String best = null;
        int bestWidth = -1;
        for (Image img : images) {
            if (img == null || img.getUrl() == null) continue;
            String url = img.getUrl().trim();
            if (url.isEmpty()) continue;
            if (url.startsWith("http://")) {
                url = "https://" + url.substring("http://".length());
            }
            if (fallback == null) {
                fallback = url;
            }
            int w = img.getWidth();
            if (w > 0 && w <= 1280 && w > bestWidth) {
                best = url;
                bestWidth = w;
            }
        }
        return best != null ? best : fallback;
    }
}
