// SPDX-License-Identifier: GPL-3.0-only

package com.best.deskclock.alarms;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.best.deskclock.provider.Alarm;
import com.best.deskclock.provider.AlarmInstance;
import com.best.deskclock.utils.LogUtils;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Enforces the "one wakeup per day" invariant across enabled sleep schedules:
 * <ul>
 *     <li>At most one enabled recurring schedule may cover any given weekday. Enabling or saving a
 *         recurring schedule with overlapping weekdays automatically disables conflicting recurring
 *         schedules without modifying their saved weekdays.</li>
 *     <li>At most one enabled one-off / specific-date schedule may target any given calendar date.
 *         Enabling or saving another one-off schedule on the same date disables the previous one.</li>
 *     <li>An enabled one-off / specific-date schedule overrides any enabled recurring schedule on
 *         that exact date without disabling the recurring schedule.</li>
 * </ul>
 */
public final class SleepScheduleConflictResolver {

    public static final class ReconcileResult {
        public final int disabledCount;
        public final boolean rescheduledRepeating;

        public ReconcileResult(int disabledCount, boolean rescheduledRepeating) {
            this.disabledCount = disabledCount;
            this.rescheduledRepeating = rescheduledRepeating;
        }
    }

    private SleepScheduleConflictResolver() {
    }

    /**
     * Returns the target {@code YYYYMMDD} calendar date key for a non-repeating sleep schedule.
     */
    public static int getTargetDateKey(@NonNull Alarm oneOffSchedule, @NonNull Calendar now) {
        return Alarm.toDateKey(oneOffSchedule.getNextAlarmTime(now));
    }

    /**
     * Collects the {@code YYYYMMDD} date keys of all enabled non-repeating schedules.
     */
    @NonNull
    public static Set<Integer> collectOverriddenDateKeys(@NonNull List<Alarm> allAlarms, @NonNull Calendar now) {
        Set<Integer> result = new HashSet<>();
        for (Alarm alarm : allAlarms) {
            if (alarm.enabled && !alarm.daysOfWeek.isRepeating()) {
                result.add(getTargetDateKey(alarm, now));
            }
        }
        return result;
    }

    /**
     * Returns the bitwise OR of weekdays currently claimed by all other enabled repeating schedules.
     */
    public static int getClaimedWeekdayMask(@NonNull List<Alarm> allAlarms, long excludeAlarmId) {
        int mask = 0;
        for (Alarm alarm : allAlarms) {
            if (alarm.id != excludeAlarmId && alarm.enabled && alarm.daysOfWeek.isRepeating()) {
                mask |= alarm.daysOfWeek.getBits();
            }
        }
        return mask;
    }

    /**
     * Returns the {@code YYYYMMDD} date keys currently claimed by all other enabled one-off schedules.
     */
    @NonNull
    public static Set<Integer> getClaimedOneOffDateKeys(@NonNull List<Alarm> allAlarms,
                                                        long excludeAlarmId,
                                                        @NonNull Calendar now) {
        Set<Integer> result = new HashSet<>();
        for (Alarm alarm : allAlarms) {
            if (alarm.id != excludeAlarmId && alarm.enabled && !alarm.daysOfWeek.isRepeating()) {
                result.add(getTargetDateKey(alarm, now));
            }
        }
        return result;
    }

    /**
     * Returns all enabled schedules that directly conflict with {@code activeSchedule} and must be
     * disabled to preserve the "one wakeup per day" invariant.
     */
    @NonNull
    public static List<Alarm> findConflictingSchedulesToDisable(@NonNull Alarm activeSchedule,
                                                                @NonNull List<Alarm> allAlarms,
                                                                @NonNull Calendar now) {
        List<Alarm> conflicts = new ArrayList<>();
        if (!activeSchedule.enabled) {
            return conflicts;
        }

        if (activeSchedule.daysOfWeek.isRepeating()) {
            int activeMask = activeSchedule.daysOfWeek.getBits();
            for (Alarm other : allAlarms) {
                if (other.id != activeSchedule.id
                    && other.enabled
                    && other.daysOfWeek.isRepeating()
                    && (other.daysOfWeek.getBits() & activeMask) != 0) {
                    conflicts.add(other);
                }
            }
        } else {
            int targetDateKey = getTargetDateKey(activeSchedule, now);
            for (Alarm other : allAlarms) {
                if (other.id != activeSchedule.id
                    && other.enabled
                    && !other.daysOfWeek.isRepeating()
                    && getTargetDateKey(other, now) == targetDateKey) {
                    conflicts.add(other);
                }
            }
        }

        return conflicts;
    }

    /**
     * Queries the database for all {@code YYYYMMDD} calendar dates currently claimed by enabled
     * one-off / specific-date schedules.
     */
    @NonNull
    public static Set<Integer> queryOverriddenDateKeys(@NonNull ContentResolver cr, @NonNull Calendar now) {
        String selection = Alarm.ENABLED + " = 1 AND " + Alarm.DAYS_OF_WEEK + " = 0";
        List<Alarm> enabledOneOffs = Alarm.getAlarms(cr, selection);
        return collectOverriddenDateKeys(enabledOneOffs, now);
    }

    /**
     * Reconciles conflicts and date overrides across all persisted schedules and their
     * {@link AlarmInstance}s. Must be called on a background thread (e.g. DiskIO).
     *
     * @param appContext   application context
     * @param prefs        shared preferences
     * @param changedAlarm the schedule that was just added or updated, or {@code null} after a deletion
     */
    @NonNull
    public static ReconcileResult reconcile(@NonNull Context appContext,
                                            @NonNull SharedPreferences prefs,
                                            @Nullable Alarm changedAlarm) {
        final ContentResolver cr = appContext.getContentResolver();
        final Calendar now = Calendar.getInstance();
        final List<Alarm> allAlarms = Alarm.getAlarms(cr, null);

        int disabledCount = 0;
        if (changedAlarm != null && changedAlarm.enabled) {
            List<Alarm> conflicts = findConflictingSchedulesToDisable(changedAlarm, allAlarms, now);
            for (Alarm conflict : conflicts) {
                LogUtils.i("Disabling conflicting sleep schedule id=" + conflict.id
                    + " due to schedule id=" + changedAlarm.id);
                conflict.enabled = false;
                conflict.updateAlarm(cr);
                AlarmStateManager.deleteAllInstances(appContext, prefs, conflict.id);
                AlarmVisualCache.invalidate(conflict.id);
                disabledCount++;
            }
        }

        final Set<Integer> overriddenDates = collectOverriddenDateKeys(allAlarms, now);
        boolean rescheduledRepeating = syncRepeatingInstances(appContext, prefs, cr, allAlarms, overriddenDates, now);

        AlarmStateManager.updateNextAlarm(appContext);

        return new ReconcileResult(disabledCount, rescheduledRepeating);
    }

    /**
     * Ensures every enabled repeating schedule has its upcoming active {@link AlarmInstance}
     * aligned with {@code overriddenDates} (skipping overridden dates, and restoring dates when an
     * override is removed), while preserving firing, snoozed, and pre-dismissed instances.
     */
    public static boolean syncRepeatingInstances(@NonNull Context appContext,
                                                 @NonNull SharedPreferences prefs,
                                                 @NonNull ContentResolver cr,
                                                 @NonNull List<Alarm> allAlarms,
                                                 @NonNull Set<Integer> overriddenDates,
                                                 @NonNull Calendar now) {
        boolean changedAny = false;

        for (Alarm alarm : allAlarms) {
            if (!alarm.enabled || !alarm.daysOfWeek.isRepeating()) {
                continue;
            }

            List<AlarmInstance> instances = AlarmInstance.getInstancesByAlarmId(cr, alarm.id);
            Set<Integer> preDismissedDates = new HashSet<>();
            List<AlarmInstance> futureScheduled = new ArrayList<>();
            boolean hasActiveFiringOrSnoozed = false;

            for (AlarmInstance instance : instances) {
                if (instance.mAlarmState == AlarmInstance.FIRED_STATE
                    || instance.mAlarmState == AlarmInstance.SNOOZE_STATE) {
                    hasActiveFiringOrSnoozed = true;
                } else if (instance.mAlarmState == AlarmInstance.PREDISMISSED_STATE) {
                    preDismissedDates.add(Alarm.toDateKey(instance.getAlarmTime()));
                } else if (instance.mAlarmState < AlarmInstance.FIRED_STATE) {
                    futureScheduled.add(instance);
                }
            }

            if (hasActiveFiringOrSnoozed) {
                continue;
            }

            Set<Integer> effectiveSkippedDates = new HashSet<>(overriddenDates);
            effectiveSkippedDates.addAll(preDismissedDates);

            Calendar expectedTime = alarm.getNextAlarmTime(now, effectiveSkippedDates);

            boolean alreadyMatches = futureScheduled.size() == 1
                && futureScheduled.get(0).getAlarmTime().getTimeInMillis() == expectedTime.getTimeInMillis();

            if (!alreadyMatches) {
                for (AlarmInstance oldInstance : futureScheduled) {
                    AlarmStateManager.unregisterInstance(appContext, prefs, oldInstance);
                    AlarmInstance.deleteInstance(cr, oldInstance.mId);
                }

                AlarmInstance newInstance = alarm.createInstanceAfter(now, effectiveSkippedDates);
                newInstance.addInstance(cr);
                AlarmStateManager.registerInstance(appContext, prefs, newInstance, false);
                AlarmVisualCache.invalidate(alarm.id);
                changedAny = true;

                LogUtils.i("Synced repeating sleep schedule id=" + alarm.id
                    + " to dateKey=" + Alarm.toDateKey(newInstance.getAlarmTime()));
            }
        }

        return changedAny;
    }
}
