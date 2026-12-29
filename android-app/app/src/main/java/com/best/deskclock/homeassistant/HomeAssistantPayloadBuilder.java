// SPDX-License-Identifier: GPL-3.0-only

package com.best.deskclock.homeassistant;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.best.deskclock.provider.Alarm;
import com.best.deskclock.provider.AlarmInstance;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Calendar;
import java.util.Locale;

/**
 * Builds the Schema v1 JSON snapshot sent to Home Assistant webhooks.
 */
public final class HomeAssistantPayloadBuilder {

    public static final int SCHEMA_VERSION = 1;

    public static final String STATE_DISABLED = "disabled";
    public static final String STATE_SCHEDULED = "scheduled";
    public static final String STATE_UPCOMING = "upcoming";
    public static final String STATE_RINGING = "ringing";
    public static final String STATE_SNOOZED = "snoozed";
    public static final String STATE_MISSED = "missed";

    public static final String EVENT_SCHEDULE_CHANGED = "schedule_changed";
    public static final String EVENT_UPCOMING = "upcoming";
    public static final String EVENT_RINGING = "ringing";
    public static final String EVENT_SNOOZED = "snoozed";
    public static final String EVENT_SKIPPED = "skipped";
    public static final String EVENT_DISMISSED = "dismissed";
    public static final String EVENT_MISSED = "missed";
    public static final String EVENT_TEST = "test";

    private HomeAssistantPayloadBuilder() {
    }

    /**
     * Builds a JSON payload from the current single sleep schedule and its active instance.
     */
    @NonNull
    public static JSONObject buildFromSchedule(
        @Nullable Alarm schedule,
        @Nullable AlarmInstance activeInstance,
        @NonNull String event,
        @NonNull String deviceId,
        @NonNull String deviceName,
        @NonNull String appVersion,
        @NonNull Calendar now
    ) throws JSONException {
        if (schedule == null) {
            return buildPayload(
                false,
                STATE_DISABLED,
                null,
                null,
                null,
                null,
                null,
                null,
                event,
                deviceId,
                deviceName,
                appVersion,
                now
            );
        }

        int instanceState = activeInstance != null ? activeInstance.mAlarmState : AlarmInstance.SILENT_STATE;
        String state = resolveState(schedule.enabled, instanceState);

        Calendar nextWakeup = null;
        Calendar snoozedUntil = null;
        if (schedule.enabled) {
            if (activeInstance != null && (
                activeInstance.mAlarmState == AlarmInstance.FIRED_STATE
                    || activeInstance.mAlarmState == AlarmInstance.SNOOZE_STATE
                    || activeInstance.getAlarmTime().after(now)
            )) {
                nextWakeup = activeInstance.getAlarmTime();
            } else {
                nextWakeup = schedule.getNextAlarmTime(now);
            }

            if (activeInstance != null && activeInstance.mAlarmState == AlarmInstance.SNOOZE_STATE) {
                snoozedUntil = activeInstance.getAlarmTime();
            }
        }

        return buildPayload(
            schedule.enabled,
            state,
            formatHourMinute(schedule.bedtimeHour, schedule.bedtimeMinutes),
            formatHourMinute(schedule.hour, schedule.minutes),
            schedule.getSleepDurationMinutes(),
            schedule.snoozeDuration >= 0 ? schedule.snoozeDuration : null,
            nextWakeup,
            snoozedUntil,
            event,
            deviceId,
            deviceName,
            appVersion,
            now
        );
    }

    /**
     * Pure JSON builder suitable for direct JVM unit testing.
     */
    @NonNull
    public static JSONObject buildPayload(
        boolean enabled,
        @NonNull String state,
        @Nullable String bedtime,
        @Nullable String wakeupTime,
        @Nullable Integer sleepDurationMinutes,
        @Nullable Integer snoozeDurationMinutes,
        @Nullable Calendar nextWakeup,
        @Nullable Calendar snoozedUntil,
        @NonNull String event,
        @NonNull String deviceId,
        @NonNull String deviceName,
        @NonNull String appVersion,
        @NonNull Calendar now
    ) throws JSONException {
        JSONObject json = new JSONObject();
        json.put("schema_version", SCHEMA_VERSION);
        json.put("device_id", deviceId);
        json.put("device_name", deviceName);
        json.put("app_version", appVersion);
        json.put("event", event);
        json.put("timestamp", formatIso8601(now));
        json.put("enabled", enabled);
        json.put("state", enabled ? state : STATE_DISABLED);
        json.put("bedtime", bedtime != null ? bedtime : JSONObject.NULL);
        json.put("wakeup_time", wakeupTime != null ? wakeupTime : JSONObject.NULL);
        json.put("sleep_duration_minutes", sleepDurationMinutes != null ? sleepDurationMinutes : JSONObject.NULL);
        json.put("next_wakeup", (enabled && nextWakeup != null) ? formatIso8601(nextWakeup) : JSONObject.NULL);
        json.put("snoozed_until", (enabled && snoozedUntil != null) ? formatIso8601(snoozedUntil) : JSONObject.NULL);
        json.put("snooze_duration_minutes", snoozeDurationMinutes != null ? snoozeDurationMinutes : JSONObject.NULL);
        return json;
    }

    @NonNull
    public static String resolveState(boolean enabled, int instanceState) {
        if (!enabled) {
            return STATE_DISABLED;
        }
        return switch (instanceState) {
            case AlarmInstance.FIRED_STATE -> STATE_RINGING;
            case AlarmInstance.SNOOZE_STATE -> STATE_SNOOZED;
            case AlarmInstance.NOTIFICATION_STATE -> STATE_UPCOMING;
            case AlarmInstance.MISSED_STATE -> STATE_MISSED;
            default -> STATE_SCHEDULED;
        };
    }

    @NonNull
    public static String formatHourMinute(int hour, int minute) {
        return String.format(Locale.US, "%02d:%02d", hour, minute);
    }

    /**
     * Formats a {@link Calendar} as an ISO-8601 timestamp with explicit numeric offset
     * (e.g. {@code 2026-12-30T07:00:00+01:00}), compatible down to Android API 23.
     */
    @NonNull
    public static String formatIso8601(@NonNull Calendar cal) {
        int year = cal.get(Calendar.YEAR);
        int month = cal.get(Calendar.MONTH) + 1;
        int day = cal.get(Calendar.DAY_OF_MONTH);
        int hour = cal.get(Calendar.HOUR_OF_DAY);
        int minute = cal.get(Calendar.MINUTE);
        int second = cal.get(Calendar.SECOND);

        int offsetMs = cal.getTimeZone().getOffset(cal.getTimeInMillis());
        String offsetStr;
        if (offsetMs == 0) {
            offsetStr = "+00:00";
        } else {
            char sign = offsetMs >= 0 ? '+' : '-';
            int totalMinutes = Math.abs(offsetMs) / 60_000;
            int offsetHours = totalMinutes / 60;
            int offsetMinutes = totalMinutes % 60;
            offsetStr = String.format(Locale.US, "%c%02d:%02d", sign, offsetHours, offsetMinutes);
        }

        return String.format(
            Locale.US,
            "%04d-%02d-%02dT%02d:%02d:%02d%s",
            year, month, day, hour, minute, second, offsetStr
        );
    }
}
