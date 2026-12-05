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
 * Proveedor alternativo mediante la API pública de búsqueda de Deezer (sin autenticación),
 * sujeto a disponibilidad, restricciones regionales y cuotas dinámicas del servicio.
 *
 * <p>Nota: Deezer puede devolver HTTP 200 con un objeto {@code error} en JSON (por ejemplo,
 * {@code code=4} para cuota excedida). Este proveedor traduce dicho error a una
 * {@link HttpStatusException} (429/503) para activar el circuit breaker y respetar la cuota.
 */
public class DeezerProvider implements MetadataProvider {

    public static final String PROVIDER_NAME = "Deezer";

    private static final String SEARCH_URL =
            "https://api.deezer.com/search/track?q=%s&limit=5";
    private static final int DEEZER_ERROR_QUOTA_EXCEEDED = 4;
    private static final double MIN_MATCH_CONFIDENCE = 0.45;
    private static final ProviderRateLimiter DEFAULT_RATE_LIMITER =
            new ProviderRateLimiter(PROVIDER_NAME, 300L, 20, 5_000L);

    private final ProviderRateLimiter rateLimiter;

    public DeezerProvider() {
        this(DEFAULT_RATE_LIMITER);
    }

    public DeezerProvider(@NonNull ProviderRateLimiter rateLimiter) {
        this.rateLimiter = rateLimiter;
    }

    @NonNull
    @Override
    public String getName() {
        return PROVIDER_NAME;
    }

    @Override
    public int getPriority() {
        return 30;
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

        String query = buildQuery(cleanTitle, cleanArtist, cleanAlbum);
        if (query == null) {
            return null;
        }

        String url = String.format(Locale.US, SEARCH_URL, MetadataProvider.urlEncode(query));

        rateLimiter.acquire();
        String response = MetadataProvider.httpGet(
                url, DEFAULT_USER_AGENT, DEFAULT_CONNECT_TIMEOUT_MS, DEFAULT_READ_TIMEOUT_MS);

        JSONObject root = new JSONObject(response);
        if (!root.isNull("error")) {
            JSONObject errorObj = root.optJSONObject("error");
            int code = errorObj != null ? errorObj.optInt("code", 0) : 0;
            String message = errorObj != null
                    ? errorObj.optString("message", "Error en Deezer API")
                    : "Error en Deezer API";
            int mappedStatus = (code == DEEZER_ERROR_QUOTA_EXCEEDED) ? 429 : 503;
            throw new HttpStatusException(
                    mappedStatus,
                    "Deezer error (code=" + code + "): " + message,
                    null,
                    response);
        }

        JSONArray data = root.optJSONArray("data");
        if (data == null || data.length() == 0) {
            return null;
        }

        MetadataResult best = null;
        for (int i = 0; i < data.length(); i++) {
            JSONObject track = data.optJSONObject(i);
            if (track == null) {
                continue;
            }

            String trackTitle = nonEmpty(track.optString("title", null));
            if (trackTitle == null) {
                continue;
            }

            long id = track.optLong("id", 0L);
            long trackDurationSec = track.optLong("duration", 0L);
            long trackDurationMs = trackDurationSec > 0L ? trackDurationSec * 1_000L : 0L;
            int trackPosition = track.optInt("track_position", 0);

            JSONObject artistObj = track.optJSONObject("artist");
            String trackArtist = artistObj != null ? nonEmpty(artistObj.optString("name", null)) : null;

            JSONObject albumObj = track.optJSONObject("album");
            String trackAlbum = albumObj != null ? nonEmpty(albumObj.optString("title", null)) : null;
            String artworkUrl = extractCoverUrl(albumObj);

            double confidence = MetadataProvider.computeMatchConfidence(
                    cleanTitle, cleanArtist, cleanAlbum, durationMs,
                    trackTitle, trackArtist, trackAlbum, trackDurationMs);

            if (confidence < MIN_MATCH_CONFIDENCE) {
                continue;
            }

            MetadataResult candidate = new MetadataResult.Builder()
                    .title(trackTitle)
                    .artist(trackArtist)
                    .album(trackAlbum)
                    .trackNumber(trackPosition)
                    .durationMs(trackDurationMs)
                    .artworkUrl(artworkUrl)
                    .providerName(PROVIDER_NAME)
                    .artworkProviderName(artworkUrl != null ? PROVIDER_NAME : null)
                    .externalId(id > 0L ? String.valueOf(id) : null)
                    .confidence(confidence)
                    .build();

            if (best == null || candidate.getConfidence() > best.getConfidence()) {
                best = candidate;
            }
        }
        return best;
    }

    @Nullable
    private static String buildQuery(@Nullable String title,
                                     @Nullable String artist,
                                     @Nullable String album) {
        List<String> clauses = new ArrayList<>(3);
        if (artist != null) {
            clauses.add("artist:\"" + sanitizeQuotes(artist) + "\"");
        }
        if (title != null) {
            clauses.add("track:\"" + sanitizeQuotes(title) + "\"");
        }
        if (album != null && clauses.isEmpty()) {
            clauses.add("album:\"" + sanitizeQuotes(album) + "\"");
        }
        if (clauses.isEmpty()) {
            return null;
        }
        return MetadataProvider.joinParts(" ", clauses);
    }

    @NonNull
    private static String sanitizeQuotes(@NonNull String value) {
        return value.replace("\"", " ").trim();
    }

    @Nullable
    private static String extractCoverUrl(@Nullable JSONObject albumObj) {
        if (albumObj == null) {
            return null;
        }
        String[] keys = {"cover_xl", "cover_big", "cover_medium", "cover"};
        for (String key : keys) {
            String url = nonEmpty(albumObj.optString(key, null));
            if (url != null) {
                return url.startsWith("http://")
                        ? "https://" + url.substring("http://".length())
                        : url;
            }
        }
        return null;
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
