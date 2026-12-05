package com.directomp3.online;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.directomp3.settings.AppSettings;

import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.ServiceList;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.localization.ContentCountry;
import org.schabi.newpipe.extractor.localization.Localization;

import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;

/**
 * Inicialización única y segura de NewPipe Extractor con cliente OkHttp compartido.
 */
public final class NewPipeInit {

    private static volatile boolean initialized = false;
    private static volatile OkHttpClient sharedClient;

    private NewPipeInit() {
    }

    public static void ensureInitialized() {
        if (initialized) {
            return;
        }
        synchronized (NewPipeInit.class) {
            if (initialized) {
                return;
            }
            OkHttpClient client = getSharedClient();
            NewPipe.init(
                    new OkHttpDownloader(client),
                    Localization.DEFAULT,
                    ContentCountry.DEFAULT);
            initialized = true;
        }
    }

    @NonNull
    public static OkHttpClient getSharedClient() {
        if (sharedClient == null) {
            synchronized (NewPipeInit.class) {
                if (sharedClient == null) {
                    sharedClient = new OkHttpClient.Builder()
                            .connectTimeout(10, TimeUnit.SECONDS)
                            .readTimeout(15, TimeUnit.SECONDS)
                            .writeTimeout(15, TimeUnit.SECONDS)
                            .followRedirects(true)
                            .followSslRedirects(true)
                            .build();
                }
            }
        }
        return sharedClient;
    }

    @Nullable
    public static StreamingService resolveService(@NonNull String providerId) {
        if (AppSettings.ONLINE_PROVIDER_YOUTUBE.equalsIgnoreCase(providerId)) {
            return ServiceList.YouTube;
        }
        if (AppSettings.ONLINE_PROVIDER_SOUNDCLOUD.equalsIgnoreCase(providerId)) {
            return ServiceList.SoundCloud;
        }
        if (AppSettings.ONLINE_PROVIDER_BANDCAMP.equalsIgnoreCase(providerId)) {
            return ServiceList.Bandcamp;
        }
        return null;
    }
}
