// SPDX-License-Identifier: GPL-3.0-only

package com.best.deskclock.homeassistant;

import androidx.annotation.NonNull;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Lightweight HTTP/HTTPS JSON POST client for Home Assistant webhooks.
 */
public final class HomeAssistantWebhookClient {

    private static final int CONNECT_TIMEOUT_MS = 4_000;
    private static final int READ_TIMEOUT_MS = 5_000;

    private HomeAssistantWebhookClient() {
    }

    public static final class SyncResult {
        public final boolean success;
        public final int statusCode;
        public final boolean retryable;
        @NonNull
        public final String message;

        public SyncResult(boolean success, int statusCode, boolean retryable, @NonNull String message) {
            this.success = success;
            this.statusCode = statusCode;
            this.retryable = retryable;
            this.message = message;
        }
    }

    @NonNull
    public static SyncResult postJson(@NonNull String urlString, @NonNull String jsonBody,
                                      @NonNull String userAgent) {
        HttpURLConnection connection = null;
        try {
            URL url = new URL(urlString);
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("User-Agent", userAgent);

            byte[] payloadBytes = jsonBody.getBytes(StandardCharsets.UTF_8);
            connection.setFixedLengthStreamingMode(payloadBytes.length);

            try (OutputStream out = connection.getOutputStream()) {
                out.write(payloadBytes);
                out.flush();
            }

            int statusCode = connection.getResponseCode();
            if (statusCode >= 200 && statusCode < 300) {
                drainQuietly(connection.getInputStream());
                return new SyncResult(true, statusCode, false, "HTTP " + statusCode);
            }

            String errBody = readSnippetQuietly(connection.getErrorStream());
            String detail = errBody.isEmpty() ? ("HTTP " + statusCode) : ("HTTP " + statusCode + ": " + errBody);
            boolean retryable = statusCode >= 500 || statusCode == 408 || statusCode == 429;
            return new SyncResult(false, statusCode, retryable, detail);
        } catch (IOException | RuntimeException e) {
            String msg = e.getMessage();
            if (msg == null || msg.trim().isEmpty()) {
                msg = e.getClass().getSimpleName();
            }
            return new SyncResult(false, 0, true, msg);
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static void drainQuietly(InputStream stream) {
        if (stream == null) {
            return;
        }
        try (InputStream s = stream) {
            byte[] buf = new byte[512];
            //noinspection StatementWithEmptyBody
            while (s.read(buf) != -1) {
            }
        } catch (IOException ignored) {
        }
    }

    @NonNull
    private static String readSnippetQuietly(InputStream stream) {
        if (stream == null) {
            return "";
        }
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null && sb.length() < 160) {
                if (sb.length() > 0) {
                    sb.append(' ');
                }
                sb.append(line.trim());
            }
            String result = sb.toString().trim();
            return result.length() > 160 ? result.substring(0, 160) : result;
        } catch (IOException ignored) {
            return "";
        }
    }
}
