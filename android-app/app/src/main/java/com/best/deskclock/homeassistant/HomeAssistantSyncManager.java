// SPDX-License-Identifier: GPL-3.0-only

package com.best.deskclock.homeassistant;

import static com.best.deskclock.DeskClockApplication.getDefaultSharedPreferences;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.PowerManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.work.BackoffPolicy;
import androidx.work.Constraints;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;

import com.best.deskclock.BuildConfig;
import com.best.deskclock.base.AlarmAlertWakeLock;
import com.best.deskclock.base.AppExecutors;
import com.best.deskclock.provider.Alarm;
import com.best.deskclock.provider.AlarmInstance;
import com.best.deskclock.utils.DeviceUtils;
import com.best.deskclock.utils.LogUtils;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Calendar;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Coordinates one-way state pushes from HomeSleep to Home Assistant.
 *
 * <p>Rapid {@code schedule_changed} edits are debounced by 400 ms, while discrete lifecycle
 * events ({@code upcoming}, {@code ringing}, {@code snoozed}, {@code skipped}, {@code dismissed},
 * {@code missed}) are dispatched immediately with a short bounded WakeLock and retry.
 * Failed pushes enqueue a {@link HomeAssistantSyncWorker} via WorkManager so the latest state
 * lands as soon as connectivity returns.</p>
 */
public final class HomeAssistantSyncManager {

    private static final String UNIQUE_RETRY_WORK_NAME = "homesleep_ha_sync_retry";
    private static final long SCHEDULE_DEBOUNCE_MS = 400L;
    private static final long URGENT_RETRY_DELAY_MS = 1_500L;
    private static final long WAKELOCK_TIMEOUT_MS = 12_000L;

    private static final ScheduledExecutorService sNetworkExecutor =
        Executors.newSingleThreadScheduledExecutor(r -> new Thread(r, "HomeSleep-HA-Sync"));

    private static final AtomicReference<ScheduledFuture<?>> sPendingDebouncedPush =
        new AtomicReference<>();

    public interface SyncCallback {
        void onComplete(@NonNull HomeAssistantWebhookClient.SyncResult result);
    }

    private HomeAssistantSyncManager() {
    }

    /**
     * Triggers an asynchronous state push if Home Assistant sync is enabled and configured.
     */
    public static void notifyStateChanged(@NonNull Context context, @NonNull String event) {
        final Context appContext = context.getApplicationContext();
        final SharedPreferences prefs = getDefaultSharedPreferences(appContext);
        if (!HomeAssistantSyncConfig.isConfigured(prefs)) {
            return;
        }

        final boolean urgent = !HomeAssistantPayloadBuilder.EVENT_SCHEDULE_CHANGED.equals(event);

        // Cancel any superseded debounced schedule_changed task.
        ScheduledFuture<?> previous = sPendingDebouncedPush.getAndSet(null);
        if (previous != null) {
            previous.cancel(false);
        }

        if (!urgent) {
            ScheduledFuture<?> future = sNetworkExecutor.schedule(
                () -> readAndPush(appContext, event, false, null),
                SCHEDULE_DEBOUNCE_MS,
                TimeUnit.MILLISECONDS
            );
            sPendingDebouncedPush.set(future);
            return;
        }

        // Urgent lifecycle event: hold a bounded WakeLock across the DB read + HTTP push.
        final PowerManager.WakeLock wl = AlarmAlertWakeLock.createPartialWakeLock(appContext);
        try {
            wl.acquire(WAKELOCK_TIMEOUT_MS);
        } catch (RuntimeException ignored) {
        }

        AppExecutors.getDiskIO().execute(() -> {
            final String payloadJson = buildCurrentPayloadJson(appContext, prefs, event);
            if (payloadJson == null) {
                releaseQuietly(wl);
                return;
            }
            sNetworkExecutor.execute(() -> {
                try {
                    HomeAssistantWebhookClient.SyncResult result = pushWithRetry(appContext, prefs, payloadJson, true);
                    handlePushOutcome(appContext, prefs, result);
                } finally {
                    releaseQuietly(wl);
                }
            });
        });
    }

    /**
     * Executes an immediate manual sync (e.g., from Settings "Sync now") and returns the result on the main thread.
     */
    public static void syncNow(@NonNull Context context, @NonNull String event, @Nullable SyncCallback callback) {
        final Context appContext = context.getApplicationContext();
        final SharedPreferences prefs = getDefaultSharedPreferences(appContext);
        final String url = HomeAssistantSyncConfig.getWebhookUrl(prefs);

        if (!HomeAssistantSyncConfig.isValidWebhookUrl(url)) {
            HomeAssistantWebhookClient.SyncResult invalid = new HomeAssistantWebhookClient.SyncResult(
                false, 0, false, "Invalid webhook URL");
            HomeAssistantSyncConfig.recordSyncResult(prefs, System.currentTimeMillis(), false, invalid.message);
            if (callback != null) {
                AppExecutors.getMainThread().post(() -> callback.onComplete(invalid));
            }
            return;
        }

        AppExecutors.getDiskIO().execute(() -> {
            final String payloadJson = buildCurrentPayloadJson(appContext, prefs, event);
            if (payloadJson == null) {
                HomeAssistantWebhookClient.SyncResult err = new HomeAssistantWebhookClient.SyncResult(
                    false, 0, false, "Failed to serialize state");
                if (callback != null) {
                    AppExecutors.getMainThread().post(() -> callback.onComplete(err));
                }
                return;
            }

            sNetworkExecutor.execute(() -> {
                HomeAssistantWebhookClient.SyncResult result = pushWithRetry(appContext, prefs, payloadJson, false);
                handlePushOutcome(appContext, prefs, result);
                if (callback != null) {
                    AppExecutors.getMainThread().post(() -> callback.onComplete(result));
                }
            });
        });
    }

    private static void readAndPush(@NonNull Context appContext, @NonNull String event,
                                    boolean quickRetry, @Nullable SyncCallback callback) {
        final SharedPreferences prefs = getDefaultSharedPreferences(appContext);
        if (!HomeAssistantSyncConfig.isConfigured(prefs)) {
            return;
        }
        AppExecutors.getDiskIO().execute(() -> {
            final String payloadJson = buildCurrentPayloadJson(appContext, prefs, event);
            if (payloadJson == null) {
                return;
            }
            sNetworkExecutor.execute(() -> {
                HomeAssistantWebhookClient.SyncResult result = pushWithRetry(appContext, prefs, payloadJson, quickRetry);
                handlePushOutcome(appContext, prefs, result);
                if (callback != null) {
                    AppExecutors.getMainThread().post(() -> callback.onComplete(result));
                }
            });
        });
    }

    /**
     * Reads the single primary sleep schedule and its active instance on the caller's thread
     * and returns the serialized Schema v1 JSON string.
     */
    @Nullable
    static String buildCurrentPayloadJson(@NonNull Context context, @NonNull SharedPreferences prefs,
                                          @NonNull String event) {
        try {
            ContentResolver cr = context.getContentResolver();
            Alarm primary = findPrimarySchedule(cr);
            AlarmInstance activeInstance = primary != null
                ? resolveActiveInstance(cr, primary.id)
                : null;

            Calendar now = primary != null
                ? Calendar.getInstance(primary.getTimeZone())
                : Calendar.getInstance();

            String deviceId = HomeAssistantSyncConfig.getOrCreateDeviceId(prefs);
            String deviceName = HomeAssistantSyncConfig.getDeviceName(prefs);

            JSONObject json = HomeAssistantPayloadBuilder.buildFromSchedule(
                primary,
                activeInstance,
                event,
                deviceId,
                deviceName,
                BuildConfig.VERSION_NAME,
                now
            );
            return json.toString();
        } catch (JSONException | RuntimeException e) {
            LogUtils.e("Failed to build Home Assistant sync payload", e);
            return null;
        }
    }

    @Nullable
    private static Alarm findPrimarySchedule(@NonNull ContentResolver cr) {
        List<Alarm> alarms = Alarm.getAlarms(cr, null);
        if (alarms.isEmpty()) {
            return null;
        }
        Alarm primary = alarms.get(0);
        for (Alarm alarm : alarms) {
            if (!primary.enabled && alarm.enabled) {
                primary = alarm;
            }
        }
        return primary;
    }

    @Nullable
    private static AlarmInstance resolveActiveInstance(@NonNull ContentResolver cr, long alarmId) {
        // Prefer an actively firing or snoozed instance first.
        AlarmInstance firedOrSnoozed = AlarmInstance.getFiredOrSnoozedInstanceForAlarm(cr, alarmId);
        if (firedOrSnoozed != null) {
            return firedOrSnoozed;
        }
        return AlarmInstance.getNextActiveInstanceByAlarmId(cr, alarmId);
    }

    @NonNull
    static HomeAssistantWebhookClient.SyncResult pushWithRetry(
        @NonNull Context context,
        @NonNull SharedPreferences prefs,
        @NonNull String payloadJson,
        boolean quickRetry
    ) {
        String url = HomeAssistantSyncConfig.getWebhookUrl(prefs);
        String userAgent = "HomeSleep/" + BuildConfig.VERSION_NAME;

        HomeAssistantWebhookClient.SyncResult result =
            HomeAssistantWebhookClient.postJson(url, payloadJson, userAgent);

        if (!result.success && result.retryable && quickRetry) {
            try {
                Thread.sleep(URGENT_RETRY_DELAY_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return result;
            }
            result = HomeAssistantWebhookClient.postJson(url, payloadJson, userAgent);
        }

        return result;
    }

    private static void handlePushOutcome(@NonNull Context appContext, @NonNull SharedPreferences prefs,
                                          @NonNull HomeAssistantWebhookClient.SyncResult result) {
        HomeAssistantSyncConfig.recordSyncResult(
            prefs,
            System.currentTimeMillis(),
            result.success,
            result.message
        );

        if (result.success) {
            LogUtils.i("Home Assistant sync succeeded: %s", result.message);
            cancelRetryWorker(appContext);
        } else {
            LogUtils.w("Home Assistant sync failed: %s", result.message);
            if (result.retryable && HomeAssistantSyncConfig.isConfigured(prefs)) {
                enqueueRetryWorker(appContext);
            }
        }
    }

    private static void enqueueRetryWorker(@NonNull Context appContext) {
        if (!DeviceUtils.isUserUnlocked(appContext)) {
            return;
        }
        try {
            Constraints constraints = new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build();

            OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(HomeAssistantSyncWorker.class)
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build();

            WorkManager.getInstance(appContext).enqueueUniqueWork(
                UNIQUE_RETRY_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            );
        } catch (RuntimeException e) {
            LogUtils.w("Could not enqueue HomeAssistantSyncWorker: %s", e.getMessage());
        }
    }

    private static void cancelRetryWorker(@NonNull Context appContext) {
        if (!DeviceUtils.isUserUnlocked(appContext)) {
            return;
        }
        try {
            WorkManager.getInstance(appContext).cancelUniqueWork(UNIQUE_RETRY_WORK_NAME);
        } catch (RuntimeException ignored) {
        }
    }

    private static void releaseQuietly(@NonNull PowerManager.WakeLock wl) {
        try {
            if (wl.isHeld()) {
                wl.release();
            }
        } catch (RuntimeException ignored) {
        }
    }
}
