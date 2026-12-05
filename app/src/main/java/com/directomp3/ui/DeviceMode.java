package com.directomp3.ui;

import android.app.Activity;
import android.app.UiModeManager;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Runtime detection of the device UI mode (Android TV vs mobile/tablet)
 * so the single universal APK adapts orientation and behavior per device.
 */
public final class DeviceMode {

    private DeviceMode() {}

    /**
     * Returns true when running on Android TV (UI_MODE_TYPE_TELEVISION).
     */
    public static boolean isTv(@Nullable Context context) {
        if (context == null) {
            return false;
        }
        UiModeManager uiModeManager = (UiModeManager) context.getSystemService(Context.UI_MODE_SERVICE);
        if (uiModeManager != null) {
            return uiModeManager.getCurrentModeType() == Configuration.UI_MODE_TYPE_TELEVISION;
        }
        return (context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_TELEVISION;
    }

    /**
     * Returns true on compact phones (non-TV with smallestScreenWidthDp &lt; 600, e.g. S24).
     */
    public static boolean isCompactPhone(@Nullable Context context) {
        if (context == null || isTv(context)) {
            return false;
        }
        return context.getResources().getConfiguration().smallestScreenWidthDp < 600;
    }

    /**
     * Locks screen orientation to landscape on Android TV and to portrait on
     * mobile/tablet devices (the mobile UI is portrait-only).
     */
    public static void applyOrientation(@NonNull Activity activity) {
        activity.setRequestedOrientation(isTv(activity)
                ? ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
    }
}
