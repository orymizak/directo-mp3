package com.directomp3.metadata.providers;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.directomp3.metadata.MetadataProvider;
import com.directomp3.metadata.MetadataResult;
import com.directomp3.metadata.ProviderRateLimiter;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Proveedor alternativo mediante iTunes Search API (pública, sin API key).
 *
 * <p>Condiciones respetadas:
 * <ul>
 *   <li>Límite conservador (~18 solicitudes/minuto, intervalo mínimo de 3.1s) acorde al límite público (~20/min).</li>
 *   <li>Solo extrae metadatos normalizados y URL de carátula; no descarga ni almacena muestras de audio.</li>
 * </ul>
 */
public class ITunesProvider implements MetadataProvider {

    public static final String PROVIDER_NAME = "iTunes";

    private static final String SEARCH_URL =
            "https://itunes.apple.com/search?term=%s&media=music&entity=song&limit=5";
    private static final double MIN_MATCH_CONFIDENCE = 0.45;
    private static final ProviderRateLimiter DEFAULT_RATE_LIMITER =
            new ProviderRateLimiter(PROVIDER_NAME, 3_100L, 18, 60_000L);

    private final ProviderRateLimiter rateLimiter;

    public ITunesProvider() {
        this(DEFAULT_RATE_LIMITER);
    }

    public ITunesProvider(@NonNull ProviderRateLimiter rateLimiter) {
        this.rateLimiter = rateLimiter;
    }

    @NonNull
    @Override
    public String getName() {
        return PROVIDER_NAME;
    }

    @Override
    public int getPriority() {
        return 20;
    }

    @NonNull
    @Override
    public ProviderRateLimiter getRateLimiter() {
        return rateLimiter;
    }

    @Nullable
    @Override
    public MetadataResult search(@Nullable String title,
                                 @Nullable String artist,
                                 @Nullable String album) throws Exception {
        return search(title, artist, album, 0L);
    }

    @Nullable
    @Override
    public MetadataResult search(@Nullable String title,
                                 @Nullable String artist,
                                 @Nullable String album,
                                 long durationMs) throws Exception {
        String cleanTitle = MetadataProvider.sanitizeQueryField(title);
        String cleanArtist = MetadataProvider.sanitizeQueryField(artist);
        String cleanAlbum = MetadataProvider.sanitizeQueryField(album);

        String term = buildSearchTerm(cleanTitle, cleanArtist, cleanAlbum);
        if (term == null) {
            return null;
        }

        String url = String.format(Locale.US, SEARCH_URL, MetadataProvider.urlEncode(term));

        rateLimiter.acquire();
        String response = MetadataProvider.httpGet(
                url, DEFAULT_USER_AGENT, DEFAULT_CONNECT_TIMEOUT_MS, DEFAULT_READ_TIMEOUT_MS);

        JSONObject root = new JSONObject(response);
        JSONArray results = root.optJSONArray("results");
        if (results == null || results.length() == 0) {
            return null;
        }

        MetadataResult best = null;
        for (int i = 0; i < results.length(); i++) {
            JSONObject item = results.optJSONObject(i);
            if (item == null) {
                continue;
            }
            String trackName = nonEmpty(item.optString("trackName", null));
            if (trackName == null) {
                continue;
            }
            String artistName = nonEmpty(item.optString("artistName", null));
            String collectionName = nonEmpty(item.optString("collectionName", null));
            String collectionArtistName = nonEmpty(item.optString("collectionArtistName", null));
            String genre = nonEmpty(item.optString("primaryGenreName", null));
            int year = MetadataProvider.parseYear(item.optString("releaseDate", null));
            int trackNumber = item.optInt("trackNumber", 0);
            long trackTimeMs = item.optLong("trackTimeMillis", 0L);
            long trackId = item.optLong("trackId", 0L);
            String artworkUrl = upscaleArtworkUrl(nonEmpty(item.optString("artworkUrl100", null)));

            double confidence = MetadataProvider.computeMatchConfidence(
                    cleanTitle, cleanArtist, cleanAlbum, durationMs,
                    trackName, artistName, collectionName, trackTimeMs);

            if (confidence < MIN_MATCH_CONFIDENCE) {
                continue;
            }

            MetadataResult candidate = new MetadataResult.Builder()
                    .title(trackName)
                    .artist(artistName)
                    .album(collectionName)
                    .albumArtist(collectionArtistName)
                    .genre(genre)
                    .releaseYear(year)
                    .trackNumber(trackNumber)
                    .durationMs(trackTimeMs)
                    .artworkUrl(artworkUrl)
                    .providerName(PROVIDER_NAME)
                    .artworkProviderName(artworkUrl != null ? PROVIDER_NAME : null)
                    .externalId(trackId > 0L ? String.valueOf(trackId) : null)
                    .confidence(confidence)
                    .build();

            if (best == null || candidate.getConfidence() > best.getConfidence()) {
                best = candidate;
            }
        }
        return best;
    }

    @Nullable
    private static String buildSearchTerm(@Nullable String title,
                                          @Nullable String artist,
                                          @Nullable String album) {
        List<String> parts = new ArrayList<>(3);
        if (artist != null) {
            parts.add(artist);
        }
        if (title != null) {
            parts.add(title);
        }
        if (album != null && parts.size() < 2) {
            parts.add(album);
        }
        if (parts.isEmpty()) {
            return null;
        }
        return MetadataProvider.joinParts(" ", parts);
    }

    @Nullable
    private static String upscaleArtworkUrl(@Nullable String artworkUrl100) {
        if (artworkUrl100 == null) {
            return null;
        }
        String httpsUrl = artworkUrl100.startsWith("http://")
                ? "https://" + artworkUrl100.substring("http://".length())
                : artworkUrl100;
        return httpsUrl.replace("100x100bb", "600x600bb");
    }

    @Nullable
    private static String nonEmpty(@Nullable String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
