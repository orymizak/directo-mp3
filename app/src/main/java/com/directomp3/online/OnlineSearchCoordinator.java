package com.directomp3.online;

import android.content.Context;

import androidx.annotation.NonNull;

import com.directomp3.settings.AppSettings;

import org.schabi.newpipe.extractor.ServiceList;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Coordina búsquedas concurrentes sobre los proveedores online habilitados en {@link AppSettings}.
 */
public class OnlineSearchCoordinator {

    private static final long PROVIDER_TIMEOUT_SECONDS = 15L;

    public static final class SearchOutcome {
        @NonNull
        public final List<OnlineTrack> tracks;
        @NonNull
        public final List<String> errors;
        public final boolean noProvidersEnabled;
        /** Hay más resultados (solo con un proveedor preferido). */
        public boolean hasMore;

        public SearchOutcome(@NonNull List<OnlineTrack> tracks,
                             @NonNull List<String> errors,
                             boolean noProvidersEnabled) {
            this.tracks = Collections.unmodifiableList(tracks);
            this.errors = Collections.unmodifiableList(errors);
            this.noProvidersEnabled = noProvidersEnabled;
        }

        public boolean isTotalFailure() {
            return !noProvidersEnabled && tracks.isEmpty() && !errors.isEmpty();
        }
    }

    private final AppSettings settings;
    private final List<OnlineSearchProvider> allProviders;
    private final ExecutorService executor;
    private final boolean ownsExecutor;

    public OnlineSearchCoordinator(@NonNull Context context) {
        this(new AppSettings(context), createDefaultProviders(), null);
    }

    public OnlineSearchCoordinator(@NonNull AppSettings settings,
                                   @NonNull List<OnlineSearchProvider> providers,
                                   ExecutorService executor) {
        this.settings = settings;
        this.allProviders = new ArrayList<>(providers);
        if (executor != null) {
            this.executor = executor;
            this.ownsExecutor = false;
        } else {
            this.executor = Executors.newFixedThreadPool(3, r -> {
                Thread t = new Thread(r, "directo-mp3-online-search");
                t.setDaemon(true);
                return t;
            });
            this.ownsExecutor = true;
        }
    }

    @NonNull
    public static List<OnlineSearchProvider> createDefaultProviders() {
        List<OnlineSearchProvider> providers = new ArrayList<>(3);
        providers.add(new NewPipeSearchProvider(
                AppSettings.ONLINE_PROVIDER_YOUTUBE, "YouTube", ServiceList.YouTube));
        providers.add(new NewPipeSearchProvider(
                AppSettings.ONLINE_PROVIDER_SOUNDCLOUD, "SoundCloud", ServiceList.SoundCloud));
        providers.add(new NewPipeSearchProvider(
                AppSettings.ONLINE_PROVIDER_BANDCAMP, "Bandcamp", ServiceList.Bandcamp));
        return providers;
    }

    @NonNull
    public SearchOutcome search(@NonNull String query) {
        List<OnlineSearchProvider> enabled = new ArrayList<>();
        for (OnlineSearchProvider provider : allProviders) {
            if (settings.isOnlineProviderEnabled(provider.getId())) {
                enabled.add(provider);
            }
        }
        if (enabled.isEmpty()) {
            return new SearchOutcome(Collections.emptyList(), Collections.emptyList(), true);
        }
        // Con proveedor preferido: solo ese, con "Ver más". Con "ninguno": todos mezclados.
        pagingProvider = null;
        String preferred = settings.getPreferredOnlineProvider();
        for (OnlineSearchProvider p : enabled) {
            if (p.getId().equalsIgnoreCase(preferred)) {
                List<String> errs = new ArrayList<>();
                List<OnlineTrack> list = new ArrayList<>();
                try {
                    list.addAll(executor.submit(() -> p.search(query))
                            .get(PROVIDER_TIMEOUT_SECONDS, TimeUnit.SECONDS));
                } catch (Exception e) {
                    String msg = e.getCause() != null ? e.getCause().getMessage() : e.getMessage();
                    errs.add(p.getDisplayName() + ": "
                            + (msg == null || msg.trim().isEmpty() ? e.getClass().getSimpleName() : msg));
                }
                SearchOutcome out = new SearchOutcome(list, errs, false);
                if (p instanceof NewPipeSearchProvider && ((NewPipeSearchProvider) p).hasMore()) {
                    pagingProvider = (NewPipeSearchProvider) p;
                    out.hasMore = true;
                }
                return out;
            }
        }

        Map<OnlineSearchProvider, Future<List<OnlineTrack>>> futures = new LinkedHashMap<>();
        for (OnlineSearchProvider provider : enabled) {
            Callable<List<OnlineTrack>> task = () -> provider.search(query);
            futures.put(provider, executor.submit(task));
        }

        List<List<OnlineTrack>> perProviderResults = new ArrayList<>();
        List<String> errors = new ArrayList<>();

        for (Map.Entry<OnlineSearchProvider, Future<List<OnlineTrack>>> entry : futures.entrySet()) {
            OnlineSearchProvider provider = entry.getKey();
            Future<List<OnlineTrack>> future = entry.getValue();
            try {
                List<OnlineTrack> list = future.get(PROVIDER_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                if (list != null && !list.isEmpty()) {
                    perProviderResults.add(list);
                }
            } catch (Exception e) {
                future.cancel(true);
                String msg = e.getCause() != null ? e.getCause().getMessage() : e.getMessage();
                errors.add(provider.getDisplayName() + ": "
                        + (msg == null || msg.trim().isEmpty() ? e.getClass().getSimpleName() : msg));
            }
        }

        List<OnlineTrack> merged = interleaveResults(perProviderResults);
        merged = dedupeByTitleArtist(merged, settings.getPreferredOnlineProvider());
        return new SearchOutcome(merged, errors, false);
    }

    private volatile NewPipeSearchProvider pagingProvider;

    /** Más resultados del proveedor preferido. Bloquea: llamar desde un hilo de fondo. */
    @NonNull
    public SearchOutcome searchMore() {
        NewPipeSearchProvider p = pagingProvider;
        if (p == null) return new SearchOutcome(new ArrayList<>(), new ArrayList<>(), false);
        List<String> errs = new ArrayList<>();
        List<OnlineTrack> list = new ArrayList<>();
        try {
            list.addAll(p.searchMore());
        } catch (Exception e) {
            errs.add(p.getDisplayName() + ": " + e.getClass().getSimpleName());
        }
        SearchOutcome out = new SearchOutcome(list, errs, false);
        out.hasMore = p.hasMore();
        return out;
    }

    /**
     * Busca la misma canción en los demás proveedores activos (los primeros resultados de
     * cada uno). Bloquea: llamar desde un hilo de fondo.
     */
    @NonNull
    public List<OnlineTrack> searchOtherProviders(@NonNull String query, @NonNull String excludeProviderId,
                                                  int perProvider) {
        Map<OnlineSearchProvider, Future<List<OnlineTrack>>> futures = new LinkedHashMap<>();
        for (OnlineSearchProvider provider : allProviders) {
            if (provider.getId().equalsIgnoreCase(excludeProviderId)) continue;
            if (!settings.isOnlineProviderEnabled(provider.getId())) continue;
            futures.put(provider, executor.submit(() -> provider.search(query)));
        }
        List<OnlineTrack> out = new ArrayList<>();
        for (Map.Entry<OnlineSearchProvider, Future<List<OnlineTrack>>> e : futures.entrySet()) {
            try {
                List<OnlineTrack> list = e.getValue().get(PROVIDER_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                if (list == null) continue;
                for (int i = 0; i < list.size() && i < perProvider; i++) out.add(list.get(i));
            } catch (Exception ex) {
                e.getValue().cancel(true);
            }
        }
        return out;
    }

    @NonNull
    static List<OnlineTrack> dedupeByTitleArtist(@NonNull List<OnlineTrack> tracks,
                                                @NonNull String preferredProviderId) {
        // Priority: preferred provider first.
        List<OnlineTrack> ordered = new ArrayList<>(tracks);
        ordered.sort((a, b) -> {
            boolean aPref = preferredProviderId.equalsIgnoreCase(a.providerId);
            boolean bPref = preferredProviderId.equalsIgnoreCase(b.providerId);
            if (aPref != bPref) return aPref ? -1 : 1;
            return 0;
        });
        Map<String, OnlineTrack> byKey = new LinkedHashMap<>();
        for (OnlineTrack t : ordered) {
            String key = normalizeKey(t.title, t.artistOrChannel);
            if (!byKey.containsKey(key)) {
                byKey.put(key, t);
            }
        }
        return new ArrayList<>(byKey.values());
    }

    private static String normalizeKey(@NonNull String title, @NonNull String artist) {
        return (title + "|" + artist).toLowerCase().replaceAll("\\s+", " ").trim();
    }

    @NonNull
    static List<OnlineTrack> interleaveResults(@NonNull List<List<OnlineTrack>> lists) {
        List<OnlineTrack> merged = new ArrayList<>();
        int max = 0;
        for (List<OnlineTrack> list : lists) {
            if (list.size() > max) {
                max = list.size();
            }
        }
        for (int i = 0; i < max; i++) {
            for (List<OnlineTrack> list : lists) {
                if (i < list.size()) {
                    merged.add(list.get(i));
                }
            }
        }
        return merged;
    }

    public void shutdown() {
        if (ownsExecutor) {
            executor.shutdownNow();
        }
    }
}
