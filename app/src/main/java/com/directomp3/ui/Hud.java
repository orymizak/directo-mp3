package com.directomp3.ui;

import android.app.Activity;
import android.util.DisplayMetrics;

import androidx.annotation.NonNull;

import com.directomp3.settings.AppSettings;

/**
 * Tamaño de la interfaz (0,8 / 1 / 1,2). En el teléfono escala todo (dp y sp: texto, íconos,
 * filas y botones), así los íconos siguen al texto. En el TV solo cambia el texto (sp): los
 * anchos fijos en dp (menú lateral, tarjeta de reproducción) no cambian; así está verificado.
 * Llamar en onCreate antes de setContentView.
 */
public final class Hud {

    private Hud() {}

    /** Devuelve la escala aplicada. */
    public static float apply(@NonNull Activity activity) {
        float scale = new AppSettings(activity).getHudScale();
        DisplayMetrics dm = activity.getResources().getDisplayMetrics();
        int baseDpi = DisplayMetrics.DENSITY_DEVICE_STABLE;
        float baseDensity = baseDpi / 160f;
        float fontScale = activity.getResources().getConfiguration().fontScale;
        float density = DeviceMode.isTv(activity) ? baseDensity : baseDensity * scale;
        dm.density = density;
        dm.densityDpi = Math.round(density * 160f);
        dm.scaledDensity = density * fontScale * (DeviceMode.isTv(activity) ? scale : 1f);
        return scale;
    }
}
