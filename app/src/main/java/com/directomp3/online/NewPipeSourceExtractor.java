package com.directomp3.online;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.schabi.newpipe.extractor.MediaFormat;
import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.stream.AudioStream;
import org.schabi.newpipe.extractor.stream.DeliveryMethod;
import org.schabi.newpipe.extractor.stream.StreamInfo;
import org.schabi.newpipe.extractor.stream.VideoStream;

import java.io.IOException;
import java.util.List;

/**
 * Extractor de fuentes de audio reproducibles usando NewPipe Extractor.
 */
public class NewPipeSourceExtractor implements OnlineSourceExtractor {

    @NonNull
    @Override
    public ExtractedSource extract(@NonNull OnlineTrack track) throws Exception {
        NewPipeInit.ensureInitialized();
        StreamingService service = NewPipeInit.resolveService(track.providerId);
        if (service == null) {
            service = NewPipe.getServiceByUrl(track.pageUrl);
        }
        StreamInfo info = StreamInfo.getInfo(service, track.pageUrl);
        return selectBestAudioSource(
                info.getAudioStreams(),
                info.getHlsUrl(),
                info.getDashMpdUrl(),
                info.getVideoStreams());
    }

    @NonNull
    static ExtractedSource selectBestAudioSource(@Nullable List<AudioStream> audioStreams,
                                                 @Nullable String hlsUrl,
                                                 @Nullable String dashMpdUrl,
                                                 @Nullable List<VideoStream> videoStreams)
            throws IOException {
        AudioStream bestAudio = null;
        int bestScore = Integer.MIN_VALUE;

        if (audioStreams != null) {
            for (AudioStream stream : audioStreams) {
                if (stream == null || !stream.isUrl()) continue;
                String content = stream.getContent();
                if (content == null || content.trim().isEmpty()) continue;

                int score = scoreAudioStream(stream);
                if (score > bestScore) {
                    bestScore = score;
                    bestAudio = stream;
                }
            }
        }

        if (bestAudio != null) {
            MediaFormat format = bestAudio.getFormat();
            DeliveryMethod delivery = bestAudio.getDeliveryMethod();
            return new ExtractedSource(
                    bestAudio.getContent().trim(),
                    format != null ? format.getName() : "AUDIO",
                    Math.max(0, bestAudio.getAverageBitrate()),
                    delivery != null ? delivery.name() : "PROGRESSIVE_HTTP");
        }

        if (hlsUrl != null && !hlsUrl.trim().isEmpty()) {
            return new ExtractedSource(hlsUrl.trim(), "HLS", 0, DeliveryMethod.HLS.name());
        }

        if (dashMpdUrl != null && !dashMpdUrl.trim().isEmpty()) {
            return new ExtractedSource(dashMpdUrl.trim(), "DASH", 0, DeliveryMethod.DASH.name());
        }

        if (videoStreams != null) {
            VideoStream fallbackVideo = null;
            for (VideoStream vs : videoStreams) {
                if (vs == null || !vs.isUrl()) continue;
                String content = vs.getContent();
                if (content == null || content.trim().isEmpty()) continue;
                if (vs.getDeliveryMethod() == DeliveryMethod.PROGRESSIVE_HTTP) {
                    fallbackVideo = vs;
                    break;
                }
                if (fallbackVideo == null) {
                    fallbackVideo = vs;
                }
            }
            if (fallbackVideo != null) {
                MediaFormat format = fallbackVideo.getFormat();
                DeliveryMethod delivery = fallbackVideo.getDeliveryMethod();
                return new ExtractedSource(
                        fallbackVideo.getContent().trim(),
                        format != null ? format.getName() : "VIDEO",
                        0,
                        delivery != null ? delivery.name() : "PROGRESSIVE_HTTP");
            }
        }

        throw new IOException("No se encontró ninguna fuente de audio reproducible");
    }

    static int scoreAudioStream(@NonNull AudioStream stream) {
        int score = 0;
        DeliveryMethod delivery = stream.getDeliveryMethod();
        if (delivery == DeliveryMethod.PROGRESSIVE_HTTP) {
            score += 10_000;
        } else if (delivery == DeliveryMethod.HLS) {
            score += 5_000;
        } else if (delivery == DeliveryMethod.DASH) {
            score += 2_000;
        } else if (delivery == DeliveryMethod.TORRENT) {
            score -= 10_000;
        }

        MediaFormat format = stream.getFormat();
        if (format == MediaFormat.M4A || format == MediaFormat.MP3) {
            score += 1_500;
        } else if (format == MediaFormat.WEBMA_OPUS
                || format == MediaFormat.WEBMA
                || format == MediaFormat.OPUS
                || format == MediaFormat.OGG) {
            score += 1_000;
        } else if (format != null) {
            score += 500;
        }

        int bitrate = stream.getAverageBitrate();
        if (bitrate > 0) {
            // Preferir calidad sólida sin desperdiciar ancho de banda en TV de 2 GB RAM.
            score += Math.min(bitrate, 256);
        }
        return score;
    }
}
