// SPDX-License-Identifier: GPL-3.0-only

package com.best.deskclock.alarms;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.best.deskclock.data.Weekdays;
import com.best.deskclock.provider.Alarm;

import org.junit.Test;

import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TimeZone;

public class SleepScheduleConflictResolverTest {

    private static Alarm createSchedule(long id, boolean enabled, int year, int month, int day,
                                        int hour, int minute, Weekdays daysOfWeek) {
        return new Alarm(
            id, enabled, year, month, day, hour, minute,
            true, "default", false, daysOfWeek, "", false, "",
            false, 600, 10, 3, 0, 5, 0, 0L, 0L, "", 0, "off",
            false, "UTC", new long[]{0L}, "", "", false, 23, 0
        );
    }

    private static Calendar utcCalendar(int year, int month, int day, int hour, int minute) {
        Calendar cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        cal.clear();
        cal.set(year, month, day, hour, minute, 0);
        return cal;
    }

    @Test
    public void repeatingSchedules_disablesOverlappingEnabledSchedule_preservesDisabledAndDisjoint() {
        // Thursday Dec 17, 2026 20:00 UTC
        Calendar now = utcCalendar(2026, Calendar.DECEMBER, 17, 20, 0);

        Weekdays monToFri = Weekdays.fromCalendarDays(
            Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY, Calendar.FRIDAY);
        Weekdays satSun = Weekdays.fromCalendarDays(Calendar.SATURDAY, Calendar.SUNDAY);
        Weekdays friToSun = Weekdays.fromCalendarDays(Calendar.FRIDAY, Calendar.SATURDAY, Calendar.SUNDAY);

        Alarm workEnabled = createSchedule(1, true, 2026, Calendar.DECEMBER, 17, 7, 0, monToFri);
        Alarm weekendEnabled = createSchedule(2, true, 2026, Calendar.DECEMBER, 17, 9, 0, satSun);
        Alarm vacationDisabled = createSchedule(3, false, 2026, Calendar.DECEMBER, 17, 8, 30, monToFri);
        Alarm newFriToSun = createSchedule(4, true, 2026, Calendar.DECEMBER, 17, 8, 0, friToSun);

        List<Alarm> all = Arrays.asList(workEnabled, weekendEnabled, vacationDisabled, newFriToSun);

        // Enabling Fri-Sun conflicts with both Mon-Fri (Fri) and Sat-Sun (Sat, Sun), but NOT disabled Vacation.
        List<Alarm> conflicts = SleepScheduleConflictResolver.findConflictingSchedulesToDisable(newFriToSun, all, now);
        assertEquals(2, conflicts.size());
        assertTrue(conflicts.contains(workEnabled));
        assertTrue(conflicts.contains(weekendEnabled));

        // Disjoint Mon-Fri vs Sat-Sun produces zero conflicts.
        List<Alarm> noConflicts = SleepScheduleConflictResolver.findConflictingSchedulesToDisable(
            workEnabled, Arrays.asList(workEnabled, weekendEnabled, vacationDisabled), now);
        assertTrue(noConflicts.isEmpty());
    }

    @Test
    public void oneOffSchedules_disablesSameDateConflict_allowsDifferentDates() {
        // Thursday Dec 17, 2026 20:00 UTC
        Calendar now = utcCalendar(2026, Calendar.DECEMBER, 17, 20, 0);

        Alarm dec18A = createSchedule(1, true, 2026, Calendar.DECEMBER, 18, 8, 0, Weekdays.NONE);
        Alarm dec18B = createSchedule(2, true, 2026, Calendar.DECEMBER, 18, 9, 30, Weekdays.NONE);
        Alarm dec19 = createSchedule(3, true, 2026, Calendar.DECEMBER, 19, 8, 0, Weekdays.NONE);
        Alarm dec18Disabled = createSchedule(4, false, 2026, Calendar.DECEMBER, 18, 6, 0, Weekdays.NONE);

        List<Alarm> all = Arrays.asList(dec18A, dec18B, dec19, dec18Disabled);

        List<Alarm> conflicts = SleepScheduleConflictResolver.findConflictingSchedulesToDisable(dec18B, all, now);
        assertEquals(1, conflicts.size());
        assertEquals(dec18A.id, conflicts.get(0).id);

        List<Alarm> dec19Conflicts = SleepScheduleConflictResolver.findConflictingSchedulesToDisable(dec19, all, now);
        assertTrue(dec19Conflicts.isEmpty());
    }

    @Test
    public void specificDateOverride_skipsOverriddenDayForRepeatingSchedule_withoutDisablingIt() {
        // Thursday Dec 17, 2026 20:00 UTC
        Calendar now = utcCalendar(2026, Calendar.DECEMBER, 17, 20, 0);

        Weekdays monToFri = Weekdays.fromCalendarDays(
            Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY, Calendar.FRIDAY);

        Alarm monFri = createSchedule(1, true, 2026, Calendar.DECEMBER, 17, 7, 0, monToFri);
        Alarm fridayOverride = createSchedule(2, true, 2026, Calendar.DECEMBER, 18, 9, 0, Weekdays.NONE);
        List<Alarm> all = Arrays.asList(monFri, fridayOverride);

        // Enabling a specific-date override must NOT disable the recurring Mon-Fri schedule.
        List<Alarm> conflicts = SleepScheduleConflictResolver.findConflictingSchedulesToDisable(fridayOverride, all, now);
        assertTrue(conflicts.isEmpty());

        // Collect overridden dates -> contains Friday 2026-12-18 (20261218).
        Set<Integer> overriddenDates = SleepScheduleConflictResolver.collectOverriddenDateKeys(all, now);
        assertEquals(Collections.singleton(20261218), overriddenDates);

        // With Friday overridden, Mon-Fri's next occurrence skips Friday Dec 18 and lands on Monday Dec 21.
        Calendar nextWithOverride = monFri.getNextAlarmTime(now, overriddenDates);
        assertEquals(20261221, Alarm.toDateKey(nextWithOverride));
        assertEquals(7, nextWithOverride.get(Calendar.HOUR_OF_DAY));
        assertEquals(0, nextWithOverride.get(Calendar.MINUTE));

        // Once the Friday override is removed/disabled, Mon-Fri restores Friday Dec 18.
        Calendar nextWithoutOverride = monFri.getNextAlarmTime(now, Collections.emptySet());
        assertEquals(20261218, Alarm.toDateKey(nextWithoutOverride));
    }

    @Test
    public void consecutiveOverrides_acrossYearBoundary_skipCorrectly() {
        // Wednesday Dec 30, 2026 20:00 UTC
        Calendar now = utcCalendar(2026, Calendar.DECEMBER, 30, 20, 0);

        Weekdays everyDay = Weekdays.fromCalendarDays(
            Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY,
            Calendar.THURSDAY, Calendar.FRIDAY, Calendar.SATURDAY, Calendar.SUNDAY);
        Alarm daily = createSchedule(1, true, 2026, Calendar.DECEMBER, 30, 7, 30, everyDay);

        Set<Integer> overridden = new HashSet<>(Arrays.asList(20261231, 20270101));
        Calendar next = daily.getNextAlarmTime(now, overridden);

        assertEquals(20270102, Alarm.toDateKey(next));
        assertEquals(7, next.get(Calendar.HOUR_OF_DAY));
        assertEquals(30, next.get(Calendar.MINUTE));
    }

    @Test
    public void claimedWeekdayMask_excludesSelfAndDisabledSchedules() {
        Weekdays monWed = Weekdays.fromCalendarDays(Calendar.MONDAY, Calendar.WEDNESDAY);
        Weekdays fri = Weekdays.fromCalendarDays(Calendar.FRIDAY);
        Weekdays sun = Weekdays.fromCalendarDays(Calendar.SUNDAY);

        Alarm a = createSchedule(1, true, 2026, Calendar.DECEMBER, 17, 7, 0, monWed);
        Alarm b = createSchedule(2, true, 2026, Calendar.DECEMBER, 17, 7, 0, fri);
        Alarm disabled = createSchedule(3, false, 2026, Calendar.DECEMBER, 17, 7, 0, sun);

        int maskForA = SleepScheduleConflictResolver.getClaimedWeekdayMask(Arrays.asList(a, b, disabled), a.id);
        assertEquals(fri.getBits(), maskForA);
    }
}
