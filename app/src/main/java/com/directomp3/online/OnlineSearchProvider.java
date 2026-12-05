package com.directomp3.online;

import androidx.annotation.NonNull;

import java.util.List;

/**
 * Contrato de búsqueda musical online (separado de extracción y reproducción).
 */
public interface OnlineSearchProvider {
    @NonNull
    String getId();

    @NonNull
    String getDisplayName();

    @NonNull
    List<OnlineTrack> search(@NonNull String query) throws Exception;
}
