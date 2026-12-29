// SPDX-License-Identifier: GPL-3.0-only

package com.best.deskclock.homeassistant;

import static com.best.deskclock.DeskClockApplication.getDefaultSharedPreferences;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.best.deskclock.utils.LogUtils;

/**
 * WorkManager fallback worker that pushes the latest HomeSleep schedule snapshot
 * to Home Assistant once network connectivity is restored after a failed push.
 */
public final class HomeAssistantSyncWorker extends Worker {

    public HomeAssistantSyncWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {
        Context appContext = getApplicationContext();
        SharedPreferences prefs = getDefaultSharedPreferences(appContext);

        if (!HomeAssistantSyncConfig.isConfigured(prefs)) {
            return Result.success();
        }

        String payloadJson = HomeAssistantSyncManager.buildCurrentPayloadJson(
            appContext,
            prefs,
            HomeAssistantPayloadBuilder.EVENT_SCHEDULE_CHANGED
        );
        if (payloadJson == null) {
            return Result.failure();
        }

        HomeAssistantWebhookClient.SyncResult result =
            HomeAssistantSyncManager.pushWithRetry(appContext, prefs, payloadJson, false);

        HomeAssistantSyncConfig.recordSyncResult(
            prefs,
            System.currentTimeMillis(),
            result.success,
            result.message
        );

        if (result.success) {
            LogUtils.i("HomeAssistantSyncWorker succeeded: %s", result.message);
            return Result.success();
        }

        LogUtils.w("HomeAssistantSyncWorker failed (retryable=%b): %s", result.retryable, result.message);
        return result.retryable ? Result.retry() : Result.failure();
    }
}
