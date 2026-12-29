// SPDX-License-Identifier: GPL-3.0-only

package com.best.deskclock.homeassistant;

import static com.best.deskclock.settings.PreferencesKeys.KEY_HA_DEVICE_ID;
import static com.best.deskclock.settings.PreferencesKeys.KEY_HA_DEVICE_NAME;
import static com.best.deskclock.settings.PreferencesKeys.KEY_HA_LAST_SYNC_MESSAGE;
import static com.best.deskclock.settings.PreferencesKeys.KEY_HA_LAST_SYNC_OK;
import static com.best.deskclock.settings.PreferencesKeys.KEY_HA_LAST_SYNC_TIME;
import static com.best.deskclock.settings.PreferencesKeys.KEY_HA_SYNC_ENABLED;
import static com.best.deskclock.settings.PreferencesKeys.KEY_HA_WEBHOOK_URL;

import android.content.SharedPreferences;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.UUID;

/**
 * Preference helpers and URL validation for Home Assistant one-way webhook sync.
 */
public final class HomeAssistantSyncConfig {

    private HomeAssistantSyncConfig() {
    }

    public static boolean isSyncEnabled(@NonNull SharedPreferences prefs) {
        return prefs.getBoolean(KEY_HA_SYNC_ENABLED, false);
    }

    public static void setSyncEnabled(@NonNull SharedPreferences prefs, boolean enabled) {
        prefs.edit().putBoolean(KEY_HA_SYNC_ENABLED, enabled).apply();
    }

    @NonNull
    public static String getWebhookUrl(@NonNull SharedPreferences prefs) {
        String raw = prefs.getString(KEY_HA_WEBHOOK_URL, "");
        return raw == null ? "" : raw.trim();
    }

    public static void setWebhookUrl(@NonNull SharedPreferences prefs, @Nullable String url) {
        String normalized = normalizeUrl(url);
        prefs.edit().putString(KEY_HA_WEBHOOK_URL, normalized).apply();
    }

    public static boolean isConfigured(@NonNull SharedPreferences prefs) {
        return isSyncEnabled(prefs) && isValidWebhookUrl(getWebhookUrl(prefs));
    }

    @NonNull
    public static String getDeviceName(@NonNull SharedPreferences prefs) {
        String stored = prefs.getString(KEY_HA_DEVICE_NAME, "");
        if (stored != null && !stored.trim().isEmpty()) {
            return stored.trim();
        }
        String model = Build.MODEL;
        if (model != null && !model.trim().isEmpty()) {
            return model.trim();
        }
        return "Android";
    }

    public static void setDeviceName(@NonNull SharedPreferences prefs, @Nullable String name) {
        String trimmed = name == null ? "" : name.trim();
        prefs.edit().putString(KEY_HA_DEVICE_NAME, trimmed).apply();
    }

    @NonNull
    public static synchronized String getOrCreateDeviceId(@NonNull SharedPreferences prefs) {
        String existing = prefs.getString(KEY_HA_DEVICE_ID, null);
        if (existing != null && !existing.trim().isEmpty()) {
            return existing.trim();
        }
        String generated = UUID.randomUUID().toString();
        prefs.edit().putString(KEY_HA_DEVICE_ID, generated).apply();
        return generated;
    }

    public static void recordSyncResult(@NonNull SharedPreferences prefs, long timestampMs,
                                        boolean success, @NonNull String message) {
        prefs.edit()
            .putLong(KEY_HA_LAST_SYNC_TIME, timestampMs)
            .putBoolean(KEY_HA_LAST_SYNC_OK, success)
            .putString(KEY_HA_LAST_SYNC_MESSAGE, message)
            .apply();
    }

    public static long getLastSyncTime(@NonNull SharedPreferences prefs) {
        return prefs.getLong(KEY_HA_LAST_SYNC_TIME, 0L);
    }

    public static boolean isLastSyncOk(@NonNull SharedPreferences prefs) {
        return prefs.getBoolean(KEY_HA_LAST_SYNC_OK, false);
    }

    @NonNull
    public static String getLastSyncMessage(@NonNull SharedPreferences prefs) {
        String message = prefs.getString(KEY_HA_LAST_SYNC_MESSAGE, "");
        return message == null ? "" : message;
    }

    @NonNull
    public static String normalizeUrl(@Nullable String rawUrl) {
        if (rawUrl == null) {
            return "";
        }
        return rawUrl.trim();
    }

    public static boolean isValidWebhookUrl(@Nullable String rawUrl) {
        String trimmed = normalizeUrl(rawUrl);
        if (trimmed.isEmpty()) {
            return false;
        }
        try {
            URI uri = new URI(trimmed);
            String scheme = uri.getScheme();
            if (scheme == null) {
                return false;
            }
            String lowerScheme = scheme.toLowerCase(Locale.US);
            if (!"http".equals(lowerScheme) && !"https".equals(lowerScheme)) {
                return false;
            }
            String host = uri.getHost();
            return host != null && !host.trim().isEmpty();
        } catch (URISyntaxException e) {
            return false;
        }
    }

    public static boolean isCleartextHttp(@Nullable String rawUrl) {
        String trimmed = normalizeUrl(rawUrl);
        return trimmed.toLowerCase(Locale.US).startsWith("http://");
    }
}
