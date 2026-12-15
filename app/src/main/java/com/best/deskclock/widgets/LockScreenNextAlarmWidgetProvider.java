// SPDX-License-Identifier: GPL-3.0-only

package com.best.deskclock.widgets;

import static android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH;
import static android.content.Intent.ACTION_APPLICATION_LOCALE_CHANGED;
import static android.content.Intent.ACTION_LOCALE_CHANGED;
import static android.content.Intent.ACTION_MY_PACKAGE_REPLACED;
import static android.content.Intent.ACTION_TIMEZONE_CHANGED;
import static android.content.Intent.ACTION_TIME_CHANGED;
import static android.view.View.GONE;
import static android.view.View.VISIBLE;
import static com.best.deskclock.DeskClockApplication.getDefaultSharedPreferences;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.util.ArrayMap;
import android.util.SizeF;
import android.util.TypedValue;
import android.widget.RemoteViews;

import androidx.annotation.Keep;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.best.deskclock.DeskClock;
import com.best.deskclock.R;
import com.best.deskclock.base.AppExecutors;
import com.best.deskclock.data.SettingsDAO;
import com.best.deskclock.provider.AlarmInstance;
import com.best.deskclock.utils.AlarmUtils;
import com.best.deskclock.utils.DeviceUtils;
import com.best.deskclock.utils.FormattedTextUtils;
import com.best.deskclock.utils.LogUtils;
import com.best.deskclock.utils.Utils;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * Compact next-wakeup widget designed for Samsung lock screens (via Good Lock LockStar / keyguard)
 * and small 1x1 or 2x1 home screen slots.
 * <p>
 * Renders a translucent frosted pill with the wakeup icon and the next scheduled wakeup time
 * (or "Off" when disabled), automatically switching between a stacked 1x1 badge and a horizontal
 * 2x1 pill depending on the widget bounds.
 */
public class LockScreenNextAlarmWidgetProvider extends AppWidgetProvider {

    private static final int ACTIVE_TEXT_COLOR = 0xFFFFFFFF;
    private static final int INACTIVE_TEXT_COLOR = 0x99FFFFFF;
    private static final int ACTIVE_ICON_ALPHA = 255;
    private static final int INACTIVE_ICON_ALPHA = 153;
    private static final int WIDE_MIN_WIDTH_DP = 100;

    @Override
    public void onReceive(@NonNull Context context, @NonNull Intent intent) {
        super.onReceive(context, intent);

        final String action = intent.getAction();
        if (action == null) {
            return;
        }

        switch (action) {
            case AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED:
            case AlarmUtils.ACTION_NEXT_ALARM_CHANGED_BY_CLOCK:
            case ACTION_TIME_CHANGED:
            case ACTION_TIMEZONE_CHANGED:
            case ACTION_LOCALE_CHANGED:
            case ACTION_APPLICATION_LOCALE_CHANGED:
            case ACTION_MY_PACKAGE_REPLACED:
                final Context appContext = context.getApplicationContext();
                final PendingResult pendingResult = goAsync();
                AppExecutors.getDiskIO().execute(() -> {
                    try {
                        updateAllInstancesSync(appContext);
                    } finally {
                        pendingResult.finish();
                    }
                });
                break;
            default:
                break;
        }
    }

    @Override
    public void onUpdate(@NonNull Context context, @NonNull AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        if (appWidgetIds == null || appWidgetIds.length == 0) {
            return;
        }
        final Context appContext = context.getApplicationContext();
        final int[] idsCopy = appWidgetIds.clone();
        final PendingResult pendingResult = goAsync();
        AppExecutors.getDiskIO().execute(() -> {
            try {
                for (int widgetId : idsCopy) {
                    updateWidgetSync(appContext, appWidgetManager, widgetId,
                        appWidgetManager.getAppWidgetOptions(widgetId));
                }
            } finally {
                pendingResult.finish();
            }
        });
    }

    @Override
    public void onAppWidgetOptionsChanged(@NonNull Context context, @NonNull AppWidgetManager appWidgetManager,
                                          int appWidgetId, @NonNull Bundle newOptions) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions);
        final Context appContext = context.getApplicationContext();
        final PendingResult pendingResult = goAsync();
        AppExecutors.getDiskIO().execute(() -> {
            try {
                updateWidgetSync(appContext, appWidgetManager, appWidgetId, newOptions);
            } finally {
                pendingResult.finish();
            }
        });
    }

    @Keep
    public static void updateAppWidget(@NonNull Context context, @NonNull AppWidgetManager wm, int widgetId) {
        final Context appContext = context.getApplicationContext();
        AppExecutors.getDiskIO().execute(() ->
            updateWidgetSync(appContext, wm, widgetId, wm.getAppWidgetOptions(widgetId)));
    }

    private static void updateAllInstancesSync(@NonNull Context appContext) {
        if (!DeviceUtils.isUserUnlocked(Utils.getSafeStorageContext(appContext))) {
            return;
        }
        final AppWidgetManager wm = AppWidgetManager.getInstance(appContext);
        if (wm == null) {
            return;
        }
        final ComponentName provider = new ComponentName(appContext, LockScreenNextAlarmWidgetProvider.class);
        final int[] widgetIds = wm.getAppWidgetIds(provider);
        if (widgetIds == null || widgetIds.length == 0) {
            return;
        }
        for (int widgetId : widgetIds) {
            updateWidgetSync(appContext, wm, widgetId, wm.getAppWidgetOptions(widgetId));
        }
    }

    private static void updateWidgetSync(@NonNull Context appContext, @NonNull AppWidgetManager wm,
                                         int widgetId, @Nullable Bundle options) {
        if (!DeviceUtils.isUserUnlocked(Utils.getSafeStorageContext(appContext))) {
            return;
        }
        try {
            final SharedPreferences prefs = getDefaultSharedPreferences(appContext);
            final Context localizedContext = Utils.getLocalizedContext(appContext, SettingsDAO.getLanguageCode(prefs));
            final AlarmState state = queryNextAlarmState(appContext, localizedContext);

            final RemoteViews compactViews = buildRemoteViews(
                appContext, localizedContext, widgetId, R.layout.appwidget_lockscreen_next_alarm, false, state);
            final RemoteViews wideViews = buildRemoteViews(
                appContext, localizedContext, widgetId, R.layout.appwidget_lockscreen_next_alarm_wide, true, state);

            final RemoteViews resultViews;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Map<SizeF, RemoteViews> viewMapping = new ArrayMap<>(2);
                viewMapping.put(new SizeF(56f, 56f), compactViews);
                viewMapping.put(new SizeF(110f, 56f), wideViews);
                resultViews = new RemoteViews(viewMapping);
            } else {
                int minWidthDp = options != null ? options.getInt(OPTION_APPWIDGET_MIN_WIDTH, 0) : 0;
                resultViews = minWidthDp >= WIDE_MIN_WIDTH_DP ? wideViews : compactViews;
            }

            wm.updateAppWidget(widgetId, resultViews);
        } catch (Exception e) {
            LogUtils.e("Error updating LockScreenNextAlarmWidgetProvider", e);
        }
    }

    @NonNull
    private static RemoteViews buildRemoteViews(@NonNull Context appContext, @NonNull Context localizedContext,
                                                int widgetId, int layoutId, boolean isWide, @NonNull AlarmState state) {
        final RemoteViews rv = new RemoteViews(appContext.getPackageName(), layoutId);

        final int textColor = state.hasAlarm ? ACTIVE_TEXT_COLOR : INACTIVE_TEXT_COLOR;
        final int iconAlpha = state.hasAlarm ? ACTIVE_ICON_ALPHA : INACTIVE_ICON_ALPHA;

        rv.setTextViewText(R.id.lockscreen_alarm_time, state.timeText);
        rv.setTextColor(R.id.lockscreen_alarm_time, textColor);
        rv.setInt(R.id.lockscreen_alarm_icon, "setImageAlpha", iconAlpha);

        if (isWide) {
            final float timeSizeSp = state.timeText.length() > 5 ? 15f : 16f;
            rv.setTextViewTextSize(R.id.lockscreen_alarm_time, TypedValue.COMPLEX_UNIT_SP, timeSizeSp);
            if (!TextUtils.isEmpty(state.subText)) {
                rv.setViewVisibility(R.id.lockscreen_alarm_subtext, VISIBLE);
                rv.setTextViewText(R.id.lockscreen_alarm_subtext, state.subText);
            } else {
                rv.setViewVisibility(R.id.lockscreen_alarm_subtext, GONE);
            }
        } else {
            final float timeSizeSp = state.timeText.length() > 5 ? 10.5f : 13f;
            rv.setTextViewTextSize(R.id.lockscreen_alarm_time, TypedValue.COMPLEX_UNIT_SP, timeSizeSp);
        }

        final String contentDescription = state.hasAlarm
            ? localizedContext.getString(R.string.lockscreen_widget_content_description_alarm, state.timeText)
            : localizedContext.getString(R.string.lockscreen_widget_content_description_off);
        rv.setContentDescription(R.id.lockscreen_widget_root, contentDescription);

        final Intent launchIntent = new Intent(appContext, DeskClock.class);
        launchIntent.setAction(DeskClock.ACTION_SHOW_ALARMS_FROM_NEXT_ALARM_WIDGET);
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        final PendingIntent pendingIntent = PendingIntent.getActivity(
            appContext,
            widgetId,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        rv.setOnClickPendingIntent(R.id.lockscreen_widget_root, pendingIntent);

        return rv;
    }

    @NonNull
    private static AlarmState queryNextAlarmState(@NonNull Context appContext, @NonNull Context localizedContext) {
        final AlarmInstance instance = AlarmInstance.getNextFiringAlarm(appContext);
        if (instance == null) {
            return new AlarmState(false, localizedContext.getString(R.string.lockscreen_widget_off), null);
        }

        final TimeZone timeZone = instance.getTimeZone();
        final Calendar alarmCalendar = Calendar.getInstance(timeZone);
        alarmCalendar.setTimeInMillis(instance.getAlarmTime().getTimeInMillis());

        final java.text.DateFormat timeFormat = DateFormat.getTimeFormat(localizedContext);
        timeFormat.setTimeZone(timeZone);
        final String timeText = timeFormat.format(alarmCalendar.getTime());

        String subText = null;
        if (instance.mAlarmState == AlarmInstance.SNOOZE_STATE) {
            subText = localizedContext.getString(R.string.lockscreen_widget_snoozed);
        } else {
            final Calendar now = Calendar.getInstance(timeZone);
            final Calendar tomorrow = (Calendar) now.clone();
            tomorrow.add(Calendar.DAY_OF_YEAR, 1);
            if (!AlarmUtils.isSameDayAndTimeZone(alarmCalendar, now)
                && !AlarmUtils.isSameDayAndTimeZone(alarmCalendar, tomorrow)) {
                final Locale locale = Utils.getLocaleFromContext(localizedContext);
                final SimpleDateFormat dayFormat = new SimpleDateFormat("EEE", locale);
                dayFormat.setTimeZone(timeZone);
                subText = FormattedTextUtils.capitalizeFirstLetter(dayFormat.format(alarmCalendar.getTime()), locale);
            }
        }

        return new AlarmState(true, timeText, subText);
    }

    private static final class AlarmState {
        final boolean hasAlarm;
        @NonNull
        final String timeText;
        @Nullable
        final String subText;

        AlarmState(boolean hasAlarm, @NonNull String timeText, @Nullable String subText) {
            this.hasAlarm = hasAlarm;
            this.timeText = timeText;
            this.subText = subText;
        }
    }
}
