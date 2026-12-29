// SPDX-License-Identifier: GPL-3.0-only

package com.best.deskclock.homeassistant;

import static com.best.deskclock.settings.PreferencesKeys.KEY_HA_API_KEY;
import static com.best.deskclock.settings.PreferencesKeys.KEY_HA_DEVICE_ID;
import static com.best.deskclock.settings.PreferencesKeys.KEY_HA_DEVICE_NAME;
import static com.best.deskclock.settings.PreferencesKeys.KEY_HA_LAST_SYNC_MESSAGE;
import static com.best.deskclock.settings.PreferencesKeys.KEY_HA_LAST_SYNC_OK;
import static com.best.deskclock.settings.PreferencesKeys.KEY_HA_LAST_SYNC_TIME;
import static com.best.deskclock.settings.PreferencesKeys.KEY_HA_SERVER_ADDRESS;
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
 * Preference helpers and validation for Home Assistant one-way webhook sync.
 */
public final class HomeAssistantSyncConfig {

    private static final String WEBHOOK_PATH_PREFIX = "/api/webhook/";

    private HomeAssistantSyncConfig() {
    }

    public static boolean isSyncEnabled(@NonNull SharedPreferences prefs) {
        return prefs.getBoolean(KEY_HA_SYNC_ENABLED, false);
    }

    public static void setSyncEnabled(@NonNull SharedPreferences prefs, boolean enabled) {
        prefs.edit().putBoolean(KEY_HA_SYNC_ENABLED, enabled).apply();
    }

    @NonNull
    public static String getServerAddress(@NonNull SharedPreferences prefs) {
        migrateLegacyWebhookUrlIfNeeded(prefs);
        String raw = prefs.getString(KEY_HA_SERVER_ADDRESS, "");
        return normalizeServerAddress(raw);
    }

    public static void setServerAddress(@NonNull SharedPreferences prefs, @Nullable String address) {
        String normalized = normalizeServerAddress(address);
        prefs.edit()
            .putString(KEY_HA_SERVER_ADDRESS, normalized)
            .remove(KEY_HA_WEBHOOK_URL)
            .apply();
    }

    @NonNull
    public static String getApiKey(@NonNull SharedPreferences prefs) {
        migrateLegacyWebhookUrlIfNeeded(prefs);
        String raw = prefs.getString(KEY_HA_API_KEY, "");
        return normalizeApiKey(raw);
    }

    public static void setApiKey(@NonNull SharedPreferences prefs, @Nullable String apiKey) {
        String normalized = normalizeApiKey(apiKey);
        prefs.edit()
            .putString(KEY_HA_API_KEY, normalized)
            .remove(KEY_HA_WEBHOOK_URL)
            .apply();
    }

    @NonNull
    public static String getWebhookUrl(@NonNull SharedPreferences prefs) {
        migrateLegacyWebhookUrlIfNeeded(prefs);
        return buildWebhookUrl(
            prefs.getString(KEY_HA_SERVER_ADDRESS, ""),
            prefs.getString(KEY_HA_API_KEY, "")
        );
    }

    public static boolean hasValidConnection(@NonNull SharedPreferences prefs) {
        return isValidServerAddress(getServerAddress(prefs)) && isValidApiKey(getApiKey(prefs));
    }

    public static boolean isConfigured(@NonNull SharedPreferences prefs) {
        return isSyncEnabled(prefs) && hasValidConnection(prefs);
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
    public static String normalizeServerAddress(@Nullable String rawAddress) {
        if (rawAddress == null) {
            return "";
        }
        String trimmed = rawAddress.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    @NonNull
    public static String normalizeApiKey(@Nullable String rawApiKey) {
        if (rawApiKey == null) {
            return "";
        }
        return rawApiKey.trim();
    }

    public static boolean isValidServerAddress(@Nullable String rawAddress) {
        String normalized = normalizeServerAddress(rawAddress);
        if (normalized.isEmpty()) {
            return false;
        }
        try {
            URI uri = new URI(normalized);
            String scheme = uri.getScheme();
            if (scheme == null) {
                return false;
            }
            String lowerScheme = scheme.toLowerCase(Locale.US);
            if (!"http".equals(lowerScheme) && !"https".equals(lowerScheme)) {
                return false;
            }
            if (uri.getQuery() != null || uri.getFragment() != null) {
                return false;
            }
            String host = uri.getHost();
            return host != null && !host.trim().isEmpty();
        } catch (URISyntaxException e) {
            return false;
        }
    }

    public static boolean isValidApiKey(@Nullable String rawApiKey) {
        String trimmed = normalizeApiKey(rawApiKey);
        if (trimmed.isEmpty()) {
            return false;
        }
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (Character.isWhitespace(c) || c == '/' || c == '\\' || c == '?' || c == '#') {
                return false;
            }
        }
        return true;
    }

    @NonNull
    public static String buildWebhookUrl(@Nullable String serverAddress, @Nullable String apiKey) {
        if (!isValidServerAddress(serverAddress) || !isValidApiKey(apiKey)) {
            return "";
        }
        return normalizeServerAddress(serverAddress) + WEBHOOK_PATH_PREFIX + normalizeApiKey(apiKey);
    }

    @NonNull
    public static String maskApiKey(@Nullable String rawApiKey) {
        String trimmed = normalizeApiKey(rawApiKey);
        if (trimmed.isEmpty()) {
            return "";
        }
        if (trimmed.length() <= 4) {
            return "••••";
        }
        return "••••••••" + trimmed.substring(trimmed.length() - 4);
    }

    /**
     * Splits a legacy full webhook URL ({@code https://host/api/webhook/<key>}) into
     * {@code [serverAddress, apiKey]}, or returns {@code null} if it does not match.
     */
    @Nullable
    public static String[] parseLegacyWebhookUrl(@Nullable String rawUrl) {
        if (rawUrl == null) {
            return null;
        }
        String trimmed = rawUrl.trim();
        int idx = trimmed.indexOf(WEBHOOK_PATH_PREFIX);
        if (idx <= 0) {
            return null;
        }
        String address = normalizeServerAddress(trimmed.substring(0, idx));
        String keyPart = trimmed.substring(idx + WEBHOOK_PATH_PREFIX.length());
        while (keyPart.endsWith("/")) {
            keyPart = keyPart.substring(0, keyPart.length() - 1);
        }
        String apiKey = normalizeApiKey(keyPart);
        if (!isValidServerAddress(address) || !isValidApiKey(apiKey)) {
            return null;
        }
        return new String[]{address, apiKey};
    }

    public static boolean isCleartextHttp(@Nullable String rawAddress) {
        String trimmed = normalizeServerAddress(rawAddress);
        return trimmed.toLowerCase(Locale.US).startsWith("http://");
    }

    private static void migrateLegacyWebhookUrlIfNeeded(@NonNull SharedPreferences prefs) {
        String existingAddress = prefs.getString(KEY_HA_SERVER_ADDRESS, "");
        String existingKey = prefs.getString(KEY_HA_API_KEY, "");
        if ((existingAddress != null && !existingAddress.trim().isEmpty())
            || (existingKey != null && !existingKey.trim().isEmpty())) {
            return;
        }
        String legacyUrl = prefs.getString(KEY_HA_WEBHOOK_URL, "");
        String[] parsed = parseLegacyWebhookUrl(legacyUrl);
        if (parsed != null) {
            prefs.edit()
                .putString(KEY_HA_SERVER_ADDRESS, parsed[0])
                .putString(KEY_HA_API_KEY, parsed[1])
                .remove(KEY_HA_WEBHOOK_URL)
                .apply();
        }
    }
}
