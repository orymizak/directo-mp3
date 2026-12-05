package com.directomp3.metadata.providers;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.directomp3.metadata.MetadataProvider;
import com.directomp3.metadata.MetadataResult;
import com.directomp3.metadata.ProviderCircuitBreaker;
import com.directomp3.metadata.ProviderRateLimiter;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Proveedor principal de metadatos musicales mediante la API pública de MusicBrainz (WS/2),
 * con resolución de carátulas a través de Cover Art Archive.
 *
 * <p>Condiciones respetadas:
 * <ul>
 *   <li>Máximo 1 solicitud por segundo hacia MusicBrainz y 1 por segundo hacia Cover Art Archive.</li>
 *   <li>Cabecera {@code User-Agent} identificable en todas las peticiones.</li>
 *   <li>Sin autenticación ni envío de audio; únicamente búsqueda textual por título, artista y álbum.</li>
 * </ul>
 */
public class MusicBrainzProvider implements MetadataProvider {

    public static final String PROVIDER_NAME = "MusicBrainz";
    public static final String COVER_ART_PROVIDER_NAME = "CoverArtArchive";
    public static final String USER_AGENT = "DirectoMP3/1.1 (https://github.com/directo-mp3)";

    private static final String RECORDING_SEARCH_URL =
            "https://musicbrainz.org/ws/2/recording/?query=%s&fmt=json&limit=5";
    private static final String COVER_ART_RELEASE_URL =
            "https://coverartarchive.org/release/%s";
    private static final double MIN_MATCH_CONFIDENCE = 0.45;
    private static final int MAX_COVER_RELEASE_ATTEMPTS = 2;

    private static final ProviderRateLimiter DEFAULT_MUSICBRAINZ_LIMITER =
            new ProviderRateLimiter(PROVIDER_NAME, 1_100L, 1, 1_100L);
    private static final ProviderRateLimiter DEFAULT_COVER_ART_LIMITER =
            new ProviderRateLimiter(COVER_ART_PROVIDER_NAME, 1_100L, 1, 1_100L);
    private static final AtomicLong DEFAULT_COVER_ART_SUSPENDED_UNTIL_MS = new AtomicLong(0L);

    private final ProviderRateLimiter musicBrainzLimiter;
    private final ProviderRateLimiter coverArtLimiter;
    private final AtomicLong coverArtSuspendedUntilMs;

    public MusicBrainzProvider() {
        this(DEFAULT_MUSICBRAINZ_LIMITER, DEFAULT_COVER_ART_LIMITER, DEFAULT_COVER_ART_SUSPENDED_UNTIL_MS);
    }

    public MusicBrainzProvider(@NonNull ProviderRateLimiter musicBrainzLimiter,
                               @NonNull ProviderRateLimiter coverArtLimiter) {
        this(musicBrainzLimiter, coverArtLimiter, new AtomicLong(0L));
    }

    private MusicBrainzProvider(@NonNull ProviderRateLimiter musicBrainzLimiter,
                                @NonNull ProviderRateLimiter coverArtLimiter,
                                @NonNull AtomicLong coverArtSuspendedUntilMs) {
        this.musicBrainzLimiter = musicBrainzLimiter;
        this.coverArtLimiter = coverArtLimiter;
        this.coverArtSuspendedUntilMs = coverArtSuspendedUntilMs;
    }

    @NonNull
    @Override
    public String getName() {
        return PROVIDER_NAME;
    }

    @Override
    public int getPriority() {
        return 10;
    }

    @NonNull
    @Override
    public ProviderRateLimiter getRateLimiter() {
        return musicBrainzLimiter;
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

        if (cleanTitle == null && cleanArtist == null && cleanAlbum == null) {
            return null;
        }

        String luceneQuery = buildLuceneQuery(cleanTitle, cleanArtist, cleanAlbum);
        String url = String.format(Locale.US, RECORDING_SEARCH_URL,
                MetadataProvider.urlEncode(luceneQuery));

        musicBrainzLimiter.acquire();
        String response = MetadataProvider.httpGet(
                url, USER_AGENT, DEFAULT_CONNECT_TIMEOUT_MS, DEFAULT_READ_TIMEOUT_MS);

        JSONObject root = new JSONObject(response);
        JSONArray recordings = root.optJSONArray("recordings");
        if (recordings == null || recordings.length() == 0) {
            return null;
        }

        Candidate best = selectBestCandidate(
                recordings, cleanTitle, cleanArtist, cleanAlbum, durationMs);
        if (best == null) {
            return null;
        }

        String artworkUrl = fetchCoverArtForReleases(best.candidateReleaseIds);
        if (artworkUrl != null) {
            return best.result.toBuilder()
                    .artworkUrl(artworkUrl)
                    .artworkProviderName(COVER_ART_PROVIDER_NAME)
                    .build();
        }
        return best.result;
    }

    @Nullable
    private Candidate selectBestCandidate(@NonNull JSONArray recordings,
                                          @Nullable String queryTitle,
                                          @Nullable String queryArtist,
                                          @Nullable String queryAlbum,
                                          long queryDurationMs) {
        Candidate best = null;
        for (int i = 0; i < recordings.length(); i++) {
            JSONObject rec = recordings.optJSONObject(i);
            if (rec == null) {
                continue;
            }

            String mbid = nonEmpty(rec.optString("id", null));
            String recTitle = nonEmpty(rec.optString("title", null));
            long recLengthMs = rec.optLong("length", 0L);
            int mbScore = rec.optInt("score", 0);

            String recArtist = extractArtistCredit(rec.optJSONArray("artist-credit"));
            ReleaseSelection releaseSelection = selectRelease(rec.optJSONArray("releases"), queryAlbum);
            String genre = extractTopTag(rec.optJSONArray("tags"));

            double textConfidence = MetadataProvider.computeMatchConfidence(
                    queryTitle, queryArtist, queryAlbum, queryDurationMs,
                    recTitle, recArtist, releaseSelection.albumTitle, recLengthMs);

            double combinedConfidence = mbScore > 0
                    ? Math.min(1.0, (textConfidence * 0.75) + ((mbScore / 100.0) * 0.25))
                    : textConfidence;

            if (combinedConfidence < MIN_MATCH_CONFIDENCE) {
                continue;
            }

            MetadataResult result = new MetadataResult.Builder()
                    .title(recTitle)
                    .artist(recArtist)
                    .album(releaseSelection.albumTitle)
                    .genre(genre)
                    .releaseYear(releaseSelection.releaseYear)
                    .durationMs(recLengthMs)
                    .externalId(mbid)
                    .releaseId(releaseSelection.primaryReleaseId)
                    .providerName(PROVIDER_NAME)
                    .confidence(combinedConfidence)
                    .build();

            if (best == null || result.getConfidence() > best.result.getConfidence()) {
                best = new Candidate(result, releaseSelection.releaseIds);
            }
        }
        return best;
    }

    @Nullable
    private String fetchCoverArtForReleases(@NonNull List<String> releaseIds) {
        long now = System.currentTimeMillis();
        if (releaseIds.isEmpty() || now < coverArtSuspendedUntilMs.get()) {
            return null;
        }

        int attempts = Math.min(MAX_COVER_RELEASE_ATTEMPTS, releaseIds.size());
        for (int i = 0; i < attempts; i++) {
            if (System.currentTimeMillis() < coverArtSuspendedUntilMs.get()) {
                return null;
            }
            String releaseId = releaseIds.get(i);
            String url = String.format(Locale.US, COVER_ART_RELEASE_URL,
                    MetadataProvider.urlEncode(releaseId));
            try {
                coverArtLimiter.acquire();
                String json = MetadataProvider.httpGet(
                        url, USER_AGENT, DEFAULT_CONNECT_TIMEOUT_MS, DEFAULT_READ_TIMEOUT_MS);
                String artwork = parseCoverArtUrl(json);
                if (artwork != null) {
                    return artwork;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            } catch (HttpStatusException e) {
                int code = e.getStatusCode();
                if (code == 404) {
                    // El lanzamiento no tiene portada en Cover Art Archive; probar el siguiente si existe.
                    continue;
                }
                long nowErr = System.currentTimeMillis();
                long retryMs = e.parseRetryAfterMs(nowErr);
                if (code == 403) {
                    suspendCoverArt(nowErr, ProviderCircuitBreaker.SUSPENSION_24_HOURS_MS);
                } else if (code == 429) {
                    long delay = retryMs > 0L ? retryMs : ProviderCircuitBreaker.SUSPENSION_ONE_HOUR_MS;
                    suspendCoverArt(nowErr, delay);
                } else if (code == 503) {
                    long delay = retryMs > 0L ? retryMs : ProviderCircuitBreaker.SUSPENSION_503_TEMPORARY_MS;
                    suspendCoverArt(nowErr, delay);
                }
                return null;
            } catch (Exception ignored) {
                // La falta de portada no invalida los metadatos obtenidos de MusicBrainz.
                return null;
            }
        }
        return null;
    }

    private void suspendCoverArt(long nowMs, long delayMs) {
        if (delayMs <= 0L) {
            return;
        }
        long target = delayMs > Long.MAX_VALUE - nowMs ? Long.MAX_VALUE : nowMs + delayMs;
        coverArtSuspendedUntilMs.accumulateAndGet(target, Math::max);
    }

    @Nullable
    private static String parseCoverArtUrl(@NonNull String json) {
        try {
            JSONObject root = new JSONObject(json);
            JSONArray images = root.optJSONArray("images");
            if (images == null || images.length() == 0) {
                return null;
            }
            JSONObject chosen = null;
            for (int i = 0; i < images.length(); i++) {
                JSONObject img = images.optJSONObject(i);
                if (img == null) {
                    continue;
                }
                if (img.optBoolean("front", false)) {
                    chosen = img;
                    break;
                }
                if (chosen == null) {
                    chosen = img;
                }
            }
            if (chosen == null) {
                return null;
            }
            JSONObject thumbnails = chosen.optJSONObject("thumbnails");
            String candidate = null;
            if (thumbnails != null) {
                candidate = nonEmpty(thumbnails.optString("500", null));
                if (candidate == null) {
                    candidate = nonEmpty(thumbnails.optString("large", null));
                }
                if (candidate == null) {
                    candidate = nonEmpty(thumbnails.optString("250", null));
                }
            }
            if (candidate == null) {
                candidate = nonEmpty(chosen.optString("image", null));
            }
            return upgradeToHttps(candidate);
        } catch (Exception ignored) {
            return null;
        }
    }

    @NonNull
    static String buildLuceneQuery(@Nullable String title,
                                   @Nullable String artist,
                                   @Nullable String album) {
        List<String> clauses = new ArrayList<>(3);
        if (title != null) {
            clauses.add("recording:\"" + escapeLucene(title) + "\"");
        }
        if (artist != null) {
            clauses.add("artist:\"" + escapeLucene(artist) + "\"");
        }
        // Solo exigir álbum si falta el título o el artista; en caso contrario se usa en el ranking.
        if (album != null && (title == null || artist == null)) {
            clauses.add("release:\"" + escapeLucene(album) + "\"");
        }
        return MetadataProvider.joinParts(" AND ", clauses);
    }

    @NonNull
    private static String escapeLucene(@NonNull String input) {
        StringBuilder sb = new StringBuilder(input.length());
        String specials = "+-&|!(){}[]^\"~*?:\\/";
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (specials.indexOf(c) >= 0) {
                sb.append('\\');
            }
            sb.append(c);
        }
        return sb.toString();
    }

    @Nullable
    private static String extractArtistCredit(@Nullable JSONArray artistCredit) {
        if (artistCredit == null || artistCredit.length() == 0) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < artistCredit.length(); i++) {
            JSONObject entry = artistCredit.optJSONObject(i);
            if (entry == null) {
                continue;
            }
            String name = nonEmpty(entry.optString("name", null));
            if (name == null) {
                JSONObject artistObj = entry.optJSONObject("artist");
                if (artistObj != null) {
                    name = nonEmpty(artistObj.optString("name", null));
                }
            }
            if (name != null) {
                sb.append(name);
                sb.append(entry.optString("joinphrase", ""));
            }
        }
        String combined = sb.toString().trim();
        return combined.isEmpty() ? null : combined;
    }

    @NonNull
    private static ReleaseSelection selectRelease(@Nullable JSONArray releases,
                                                  @Nullable String queryAlbum) {
        ReleaseSelection selection = new ReleaseSelection();
        if (releases == null || releases.length() == 0) {
            return selection;
        }

        String normQueryAlbum = MetadataProvider.normalizeText(queryAlbum);
        JSONObject bestRelease = null;
        int bestRank = Integer.MIN_VALUE;

        for (int i = 0; i < releases.length(); i++) {
            JSONObject rel = releases.optJSONObject(i);
            if (rel == null) {
                continue;
            }
            String id = nonEmpty(rel.optString("id", null));
            if (id != null && !selection.releaseIds.contains(id)) {
                selection.releaseIds.add(id);
            }

            int rank = 0;
            String status = rel.optString("status", "");
            if ("Official".equalsIgnoreCase(status)) {
                rank += 10;
            }
            String relTitle = nonEmpty(rel.optString("title", null));
            if (relTitle != null && !normQueryAlbum.isEmpty()
                    && MetadataProvider.normalizeText(relTitle).equals(normQueryAlbum)) {
                rank += 15;
            }
            if (MetadataProvider.parseYear(rel.optString("date", null)) > 0) {
                rank += 5;
            }
            if (rank > bestRank) {
                bestRank = rank;
                bestRelease = rel;
            }
        }

        if (bestRelease != null) {
            selection.primaryReleaseId = nonEmpty(bestRelease.optString("id", null));
            selection.albumTitle = nonEmpty(bestRelease.optString("title", null));
            selection.releaseYear = MetadataProvider.parseYear(bestRelease.optString("date", null));
            if (selection.primaryReleaseId != null) {
                selection.releaseIds.remove(selection.primaryReleaseId);
                selection.releaseIds.add(0, selection.primaryReleaseId);
            }
        }
        return selection;
    }

    @Nullable
    private static String extractTopTag(@Nullable JSONArray tags) {
        if (tags == null || tags.length() == 0) {
            return null;
        }
        String bestTag = null;
        int bestCount = -1;
        for (int i = 0; i < tags.length(); i++) {
            JSONObject tag = tags.optJSONObject(i);
            if (tag == null) {
                continue;
            }
            int count = tag.optInt("count", 0);
            String name = nonEmpty(tag.optString("name", null));
            if (name != null && count > bestCount) {
                bestCount = count;
                bestTag = name;
            }
        }
        return bestTag;
    }

    @Nullable
    private static String upgradeToHttps(@Nullable String url) {
        if (url == null) {
            return null;
        }
        if (url.startsWith("http://")) {
            return "https://" + url.substring("http://".length());
        }
        return url;
    }

    @Nullable
    private static String nonEmpty(@Nullable String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static final class ReleaseSelection {
        String primaryReleaseId;
        String albumTitle;
        int releaseYear;
        final List<String> releaseIds = new ArrayList<>();
    }

    private static final class Candidate {
        final MetadataResult result;
        final List<String> candidateReleaseIds;

        Candidate(MetadataResult result, List<String> candidateReleaseIds) {
            this.result = result;
            this.candidateReleaseIds = candidateReleaseIds;
        }
    }
}
