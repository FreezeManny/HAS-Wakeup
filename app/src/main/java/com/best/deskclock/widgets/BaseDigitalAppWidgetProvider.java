// SPDX-License-Identifier: GPL-3.0-only

package com.best.deskclock.widgets;

import static android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT;
import static android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH;
import static android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT;
import static android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH;
import static android.content.Intent.ACTION_APPLICATION_LOCALE_CHANGED;
import static android.content.Intent.ACTION_CONFIGURATION_CHANGED;
import static android.content.Intent.ACTION_LOCALE_CHANGED;
import static android.content.Intent.ACTION_TIMEZONE_CHANGED;
import static android.content.Intent.ACTION_TIME_CHANGED;
import static android.util.TypedValue.COMPLEX_UNIT_PX;
import static android.view.View.MeasureSpec.UNSPECIFIED;
import static androidx.core.util.TypedValueCompat.dpToPx;
import static com.best.deskclock.DeskClockApplication.getDefaultSharedPreferences;

import android.annotation.SuppressLint;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.provider.CalendarContract;
import android.util.DisplayMetrics;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.RemoteViews;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.best.deskclock.DeskClock;
import com.best.deskclock.R;
import com.best.deskclock.base.AppExecutors;
import com.best.deskclock.data.SettingsDAO;
import com.best.deskclock.data.WidgetDAO;
import com.best.deskclock.utils.AlarmUtils;
import com.best.deskclock.utils.LogUtils;
import com.best.deskclock.utils.SdkUtils;
import com.best.deskclock.utils.Utils;
import com.best.deskclock.utils.WidgetUtils;

import java.util.Locale;

/**
 * Abstract base class for digital app widget providers.
 * <p>
 * This class encapsulates the shared logic for rendering digital clock/alarm widgets,
 * including layout inflation, size optimization, and view configuration.
 * It supports both portrait and landscape orientations and handles system broadcasts
 * such as time changes and locale updates.
 * </p>
 */
public abstract class BaseDigitalAppWidgetProvider extends AppWidgetProvider {

    private static final LogUtils.Logger LOGGER = new LogUtils.Logger("BaseDgtlWdgtProv");

    private static boolean sReceiversRegistered;

    protected abstract int getLayoutWithShadowId();

    protected abstract int getLayoutWithoutShadowId();

    protected abstract int getSizerLayoutWithShadowId();

    protected abstract int getSizerLayoutWithoutShadowId();

    protected abstract int getWidgetViewId();

    protected abstract int getClockViewId();

    protected abstract int getClockHoursViewId();

    protected abstract int getClockMinutesViewId();

    protected abstract int getTopDateViewId();

    protected abstract int getDateViewId();

    protected abstract int getNextAlarmIconId();

    protected abstract int getNextAlarmViewId();

    protected abstract int getTimeZoneViewId();

    protected abstract int getNoAlarmTitleViewId();

    protected abstract int getLabelIconViewId();

    protected abstract int getNextAlarmTitleViewId();

    protected abstract int getClockCustomViewId();

    protected abstract int getClockHoursCustomViewId();

    protected abstract int getClockMinutesCustomViewId();

    protected abstract int getTopDateCustomViewId();

    protected abstract int getDateCustomViewId();

    protected abstract int getNextAlarmIconCustomId();

    protected abstract int getNextAlarmCustomViewId();

    protected abstract int getTimeZoneCustomViewId();

    protected abstract int getNoAlarmTitleCustomViewId();

    protected abstract int getLabelIconCustomViewId();

    protected abstract int getNextAlarmTitleCustomViewId();

    protected abstract boolean isTextUppercase(@NonNull SharedPreferences prefs);

    protected abstract boolean isTextShadowDisplayed(@NonNull SharedPreferences prefs);

    protected abstract boolean isHorizontalPaddingApplied(@NonNull SharedPreferences prefs);

    protected abstract int getMaxWidgetFontSize(@NonNull SharedPreferences prefs);

    protected abstract float getFontScaleFactor();

    protected abstract String getNextAlarmTime(@NonNull Context context);

    protected abstract void bindDateClickAction(@NonNull RemoteViews rv, @NonNull SharedPreferences prefs,
                                                @NonNull PendingIntent calendarPendingIntent);

    protected abstract void configureClock(@NonNull RemoteViews rv, @NonNull SharedPreferences prefs);

    protected abstract void configureDate(@NonNull RemoteViews rv, @NonNull Context context, @NonNull SharedPreferences prefs,
                                          @NonNull Locale locale);

    protected abstract void configureNextAlarm(@NonNull RemoteViews rv, @NonNull Context context, @NonNull SharedPreferences prefs,
                                               @NonNull String nextAlarmTime, @NonNull String timeZoneSuffix, @NonNull Locale locale);

    protected abstract void configureNextAlarmTitle(@NonNull RemoteViews rv, @NonNull SharedPreferences prefs,
                                                    @NonNull String nextAlarmTime, @Nullable String nextAlarmTitle, @NonNull Locale locale);

    protected abstract void configureBackground(@NonNull RemoteViews rv, @NonNull Context context, @NonNull SharedPreferences prefs,
                                                @NonNull DisplayMetrics displayMetrics, int widthPx, int heightPx);

    protected abstract void configureSizerClock(@NonNull View sizer, @NonNull SharedPreferences prefs);

    protected abstract void configureSizerDate(@NonNull View sizer, @NonNull Context context, @NonNull SharedPreferences prefs,
                                               @NonNull Locale locale);

    protected abstract void configureSizerNextAlarm(@NonNull View sizer, @NonNull Context context, @NonNull SharedPreferences prefs,
                                                    @NonNull String nextAlarmTime, @NonNull String timeZoneSuffix, @NonNull Locale locale);

    protected abstract void configureSizerNextAlarmTitle(@NonNull View sizer, @NonNull Context context, @NonNull SharedPreferences prefs,
                                                         @NonNull String nextAlarmTime, @NonNull Locale locale);

    protected abstract void configureClockForMeasurement(@NonNull View sizer, @NonNull DigitalWidgetSizes measuredSizes,
                                                         @NonNull SharedPreferences prefs);

    protected abstract void configureDateForMeasurement(@NonNull View sizer, @NonNull DigitalWidgetSizes measuredSizes,
                                                        @NonNull SharedPreferences prefs);

    protected abstract void configureNextAlarmForMeasurement(@NonNull View sizer, @NonNull DigitalWidgetSizes measuredSizes,
                                                             @NonNull SharedPreferences prefs);

    protected abstract void finalizeMeasurement(@NonNull View sizer, @NonNull DigitalWidgetSizes measuredSizes,
                                                @NonNull SharedPreferences prefs);

    /**
     * Rebuild and update the widget for the given instance.
     */
    protected void relayoutWidget(@NonNull Context context, @NonNull AppWidgetManager wm, int widgetId, @NonNull Bundle options) {
        Context appContext = context.getApplicationContext();
        SharedPreferences prefs = getDefaultSharedPreferences(appContext);
        Context localizedContext = Utils.getLocalizedContext(appContext, SettingsDAO.getLanguageCode(prefs));
        Locale appLocale = Utils.getLocaleFromContext(localizedContext);
        DisplayMetrics displayMetrics = appContext.getResources().getDisplayMetrics();

        AppExecutors.getBackgroundPool().execute(() -> {
            final RemoteViews portrait = buildRemoteViewsForOrientation(
                localizedContext, prefs, displayMetrics, wm, appLocale, widgetId, options, true);
            final RemoteViews landscape = buildRemoteViewsForOrientation(
                localizedContext, prefs, displayMetrics, wm, appLocale, widgetId, options, false);

            final RemoteViews widget = new RemoteViews(landscape, portrait);
            wm.updateAppWidget(widgetId, widget);
        });
    }

    /**
     * Compute optimal font and icon sizes offscreen for the given orientation.
     */
    protected RemoteViews buildRemoteViewsForOrientation(@NonNull Context context, @NonNull SharedPreferences prefs,
                                                         @NonNull DisplayMetrics displayMetrics, @NonNull AppWidgetManager wm,
                                                         @NonNull Locale locale, int widgetId, @Nullable Bundle options, boolean portrait) {

        RemoteViews rv = new RemoteViews(context.getPackageName(), isTextShadowDisplayed(prefs)
            ? getLayoutWithShadowId()
            : getLayoutWithoutShadowId());

        // Tapping on the widget opens the app or the calendar (if not on the lock screen).
        if (WidgetUtils.isWidgetClickable(wm, widgetId)) {
            Intent clockIntent = getClockIntent(context);
            PendingIntent clockPendingIntent = PendingIntent.getActivity(context, widgetId, clockIntent, PendingIntent.FLAG_IMMUTABLE);

            rv.setOnClickPendingIntent(getWidgetViewId(), clockPendingIntent);

            Uri calendarUri = CalendarContract.CONTENT_URI.buildUpon().appendPath("time").build();
            Intent calendarIntent = new Intent(Intent.ACTION_VIEW);
            calendarIntent.setData(calendarUri);
            calendarIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);

            PendingIntent calendarPendingIntent = PendingIntent.getActivity(context, 1, calendarIntent, PendingIntent.FLAG_IMMUTABLE);

            bindDateClickAction(rv, prefs, calendarPendingIntent);
        }

        if (options == null) {
            options = wm.getAppWidgetOptions(widgetId);
        }

        final String nextAlarmTime = getNextAlarmTime(context);
        final String timeZoneSuffix = AlarmUtils.getNextAlarmTimeZoneSuffix(context);
        final String nextAlarmTitle = AlarmUtils.getNextAlarmTitle(context);

        configureClock(rv, prefs);
        configureDate(rv, context, prefs, locale);
        configureNextAlarm(rv, context, prefs, nextAlarmTime, timeZoneSuffix, locale);
        configureNextAlarmTitle(rv, prefs, nextAlarmTime, nextAlarmTitle, locale);

        // Fetch the widget size selected by the user.
        final float density = displayMetrics.density;
        final int minWidthPx = (int) (density * options.getInt(OPTION_APPWIDGET_MIN_WIDTH));
        final int minHeightPx = (int) (density * options.getInt(OPTION_APPWIDGET_MIN_HEIGHT));
        final int maxWidthPx = (int) (density * options.getInt(OPTION_APPWIDGET_MAX_WIDTH));
        final int maxHeightPx = (int) (density * options.getInt(OPTION_APPWIDGET_MAX_HEIGHT));
        final int targetWidthPx = portrait ? minWidthPx : maxWidthPx;
        final int targetHeightPx = portrait ? maxHeightPx : minHeightPx;
        final int largestClockFontSizePx = (int) dpToPx(getMaxWidgetFontSize(prefs), displayMetrics);

        // Create a size template that describes the widget bounds.
        final DigitalWidgetSizes template = new DigitalWidgetSizes(targetWidthPx, targetHeightPx, largestClockFontSizePx);
        final DigitalWidgetSizes sizes = optimizeSizes(context, prefs, displayMetrics, template, nextAlarmTime, timeZoneSuffix, locale);
        if (LOGGER.isVerboseLoggable()) {
            LOGGER.v(sizes.toString());
        }

        // Apply the computed sizes to the remote views.
        configureBackground(rv, context, prefs, displayMetrics, targetWidthPx, targetHeightPx);
        configureSizes(rv, sizes);
        configureBitmaps(rv, sizes);

        return rv;
    }

    @NonNull
    protected Intent getClockIntent(@NonNull Context context) {
        return new Intent(context, DeskClock.class);
    }

    protected void configureSizes(@NonNull RemoteViews rv, @NonNull DigitalWidgetSizes sizes) {
        safeSetTextSize(rv, getClockViewId(), sizes.mWidgetFontSizePx);
        safeSetTextSize(rv, getClockHoursViewId(), sizes.mWidgetFontSizePx);
        safeSetTextSize(rv, getClockMinutesViewId(), sizes.mWidgetFontSizePx);
        safeSetTextSize(rv, getTopDateViewId(), sizes.mFontSizePx);
        safeSetTextSize(rv, getDateViewId(), sizes.mFontSizePx);
        safeSetTextSize(rv, getNextAlarmViewId(), sizes.mFontSizePx);
        safeSetTextSize(rv, getTimeZoneViewId(), sizes.mTimeZoneFontSizePx);
        safeSetTextSize(rv, getNoAlarmTitleViewId(), sizes.mFontSizePx);
        safeSetTextSize(rv, getNextAlarmTitleViewId(), sizes.mFontSizePx);

        safeSetTextSize(rv, getClockCustomViewId(), sizes.mWidgetFontSizePx);
        safeSetTextSize(rv, getClockHoursCustomViewId(), sizes.mWidgetFontSizePx);
        safeSetTextSize(rv, getClockMinutesCustomViewId(), sizes.mWidgetFontSizePx);
        safeSetTextSize(rv, getTopDateCustomViewId(), sizes.mFontSizePx);
        safeSetTextSize(rv, getDateCustomViewId(), sizes.mFontSizePx);
        safeSetTextSize(rv, getNextAlarmCustomViewId(), sizes.mFontSizePx);
        safeSetTextSize(rv, getTimeZoneCustomViewId(), sizes.mTimeZoneFontSizePx);
        safeSetTextSize(rv, getNoAlarmTitleCustomViewId(), sizes.mFontSizePx);
        safeSetTextSize(rv, getNextAlarmTitleCustomViewId(), sizes.mFontSizePx);
    }

    protected void configureBitmaps(@NonNull RemoteViews rv, @NonNull DigitalWidgetSizes sizes) {
        safeSetImageBitmap(rv, getNextAlarmIconId(), sizes.mIconBitmap);
        safeSetImageBitmap(rv, getNextAlarmIconCustomId(), sizes.mIconBitmap);
        safeSetImageBitmap(rv, getLabelIconViewId(), sizes.mLabelBitmap);
        safeSetImageBitmap(rv, getLabelIconCustomViewId(), sizes.mLabelBitmap);
    }

    protected void safeSetTextSize(@NonNull RemoteViews rv, int viewId, float sizePx) {
        if (viewId != 0) {
            rv.setTextViewTextSize(viewId, COMPLEX_UNIT_PX, sizePx);
        }
    }

    protected void safeSetImageBitmap(@NonNull RemoteViews rv, int viewId, Bitmap bitmap) {
        if (viewId != 0 && bitmap != null) {
            rv.setImageViewBitmap(viewId, bitmap);
        }
    }

    /**
     * Inflate an offscreen copy of the widget views. Binary search through the range of sizes until
     * the optimal sizes that fit within the widget bounds are located.
     */
    protected DigitalWidgetSizes optimizeSizes(@NonNull Context context, @NonNull SharedPreferences prefs,
                                               @NonNull DisplayMetrics displayMetrics, @NonNull DigitalWidgetSizes template,
                                               @NonNull String nextAlarmTime, @NonNull String timeZoneSuffix, @NonNull Locale locale) {

        LayoutInflater inflater = LayoutInflater.from(context);
        @SuppressLint("InflateParams")
        View sizer = inflater.inflate(isTextShadowDisplayed(prefs)
            ? getSizerLayoutWithShadowId()
            : getSizerLayoutWithoutShadowId(), null);

        int horizontalPadding = (int) dpToPx(isHorizontalPaddingApplied(prefs) ? 20 : 0, displayMetrics);
        sizer.setPadding(horizontalPadding, 0, horizontalPadding, 0);

        configureSizerClock(sizer, prefs);
        configureSizerDate(sizer, context, prefs, locale);
        configureSizerNextAlarm(sizer, context, prefs, nextAlarmTime, timeZoneSuffix, locale);
        configureSizerNextAlarmTitle(sizer, context, prefs, nextAlarmTime, locale);

        // Measure the widget at the largest possible size.
        DigitalWidgetSizes high = measure(template, template.getLargestFontSizePx(), sizer, prefs);
        if (!high.hasViolations()) {
            return high;
        }

        // Measure the widget at the smallest possible size.
        DigitalWidgetSizes low = measure(template, template.getSmallestFontSizePx(), sizer, prefs);
        if (low.hasViolations()) {
            return low;
        }

        // Binary search between the smallest and largest sizes until an optimum size is found.
        while (low.getWidgetFontSizePx() != high.getWidgetFontSizePx()) {
            int midFontSize = (low.getWidgetFontSizePx() + high.getWidgetFontSizePx()) / 2;
            if (midFontSize == low.getWidgetFontSizePx()) return low;

            DigitalWidgetSizes midSize = measure(template, midFontSize, sizer, prefs);
            if (midSize.hasViolations()) {
                high = midSize;
            } else {
                low = midSize;
            }
        }

        return low;
    }

    /**
     * Compute all font and icon sizes based on the given {@code widgetFontSize} and apply them to
     * the offscreen {@code sizer} view. Measure the {@code sizer} view and return the resulting
     * size measurements.
     */
    protected DigitalWidgetSizes measure(@NonNull DigitalWidgetSizes template, int widgetFontSize, @NonNull View sizer,
                                         @NonNull SharedPreferences prefs) {

        DigitalWidgetSizes measuredSizes = template.newSize();
        measuredSizes.setWidgetFontSizePx(widgetFontSize, getFontScaleFactor());

        configureClockForMeasurement(sizer, measuredSizes, prefs);
        configureDateForMeasurement(sizer, measuredSizes, prefs);
        configureNextAlarmForMeasurement(sizer, measuredSizes, prefs);

        int widthSize = View.MeasureSpec.getSize(measuredSizes.mTargetWidthPx);
        int heightSize = View.MeasureSpec.getSize(measuredSizes.mTargetHeightPx);
        int widthMeasureSpec = View.MeasureSpec.makeMeasureSpec(widthSize, UNSPECIFIED);
        int heightMeasureSpec = View.MeasureSpec.makeMeasureSpec(heightSize, UNSPECIFIED);

        sizer.measure(widthMeasureSpec, heightMeasureSpec);
        sizer.layout(0, 0, sizer.getMeasuredWidth(), sizer.getMeasuredHeight());

        measuredSizes.mMeasuredWidthPx = sizer.getMeasuredWidth();
        measuredSizes.mMeasuredHeightPx = sizer.getMeasuredHeight();

        finalizeMeasurement(sizer, measuredSizes, prefs);

        return measuredSizes;
    }

    @Override
    public void onReceive(@NonNull Context context, @NonNull Intent intent) {
        LogUtils.i(getClass().getSimpleName() + " - onReceive: " + intent);

        super.onReceive(context, intent);

        final AppWidgetManager wm = AppWidgetManager.getInstance(context);
        if (wm == null) {
            return;
        }

        final ComponentName provider = new ComponentName(context, getClass());
        final int[] widgetIds = wm.getAppWidgetIds(provider);

        final String action = intent.getAction();
        if (action != null) {
            switch (action) {
                case ACTION_CONFIGURATION_CHANGED:
                case ACTION_LOCALE_CHANGED:
                case ACTION_APPLICATION_LOCALE_CHANGED:
                case ACTION_TIME_CHANGED:
                case ACTION_TIMEZONE_CHANGED:
                    for (int widgetId : widgetIds) {
                        relayoutWidget(context, wm, widgetId, wm.getAppWidgetOptions(widgetId));
                    }
            }
        }

        int widgetCount = widgetIds.length;
        int delta = WidgetDAO.updateWidgetCount(getDefaultSharedPreferences(context), getClass(), widgetCount);

        WidgetUtils.updateWidgetCount(delta, R.string.category_digital_widget);
    }

    /**
     * Called when widgets must provide remote views.
     */
    @Override
    public void onUpdate(@NonNull Context context, @NonNull AppWidgetManager wm, int[] widgetIds) {
        super.onUpdate(context, wm, widgetIds);

        registerReceivers(context, this);

        for (int widgetId : widgetIds) {
            relayoutWidget(context, wm, widgetId, wm.getAppWidgetOptions(widgetId));
        }
    }

    /**
     * Called when the app widget changes sizes.
     */
    @Override
    public void onAppWidgetOptionsChanged(@NonNull Context context, @NonNull AppWidgetManager wm, int widgetId, @NonNull Bundle options) {
        super.onAppWidgetOptionsChanged(context, wm, widgetId, options);

        relayoutWidget(context, AppWidgetManager.getInstance(context), widgetId, options);
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    private static void registerReceivers(@NonNull Context context, @NonNull BroadcastReceiver receiver) {
        if (sReceiversRegistered) return;
        IntentFilter intentFilter = new IntentFilter();
        intentFilter.addAction(ACTION_CONFIGURATION_CHANGED);

        if (SdkUtils.isAtLeastAndroid13()) {
            context.getApplicationContext().registerReceiver(receiver, intentFilter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            context.getApplicationContext().registerReceiver(receiver, intentFilter);
        }
        sReceiversRegistered = true;
    }

}
