/*
 * Copyright (C) 2015 The Android Open Source Project
 * modified
 * SPDX-License-Identifier: Apache-2.0 AND GPL-3.0-only
 */

package com.best.deskclock.data;

import static android.provider.Settings.ACTION_SOUND_SETTINGS;
import static com.best.deskclock.settings.PreferencesDefaultValues.DARK_THEME;
import static com.best.deskclock.settings.PreferencesDefaultValues.LIGHT_THEME;
import static com.best.deskclock.settings.PreferencesDefaultValues.SYSTEM_THEME;
import static com.best.deskclock.settings.PreferencesKeys.KEY_THEME;
import static com.best.deskclock.utils.Utils.enforceMainLooper;
import static com.best.deskclock.utils.Utils.enforceNotMainLooper;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.format.DateFormat;

import androidx.annotation.NonNull;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AppCompatDelegate;

import com.best.deskclock.DeskClockApplication;
import com.best.deskclock.R;

import java.util.Calendar;
import java.util.List;

/**
 * All application-wide data is accessible through this singleton.
 */
public final class DataModel {

    private static final DataModel sDataModel = new DataModel();

    private Handler mHandler;
    private AlarmModel mAlarmModel;
    private SilentSettingsModel mSilentSettingsModel;
    private NotificationModel mNotificationModel;
    private RingtoneModel mRingtoneModel;

    private DataModel() {
    }

    public static DataModel getDataModel() {
        return sDataModel;
    }

    public void init(@NonNull SharedPreferences prefs) {
        Context appContext = DeskClockApplication.getAppContext();

        final String themeValue = prefs.getString(KEY_THEME, SYSTEM_THEME);
        switch (themeValue) {
            case SYSTEM_THEME -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
            case LIGHT_THEME -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO);
            case DARK_THEME -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES);
        }

        mNotificationModel = new NotificationModel();
        mRingtoneModel = new RingtoneModel(appContext, prefs);
        mAlarmModel = new AlarmModel(prefs, mRingtoneModel);
        mSilentSettingsModel = new SilentSettingsModel(appContext, mNotificationModel);
    }

    public void run(@NonNull Runnable runnable) {
        try {
            run(runnable, 0);
        } catch (InterruptedException ignored) {
        }
    }

    public void run(@NonNull Runnable runnable, long waitMillis) throws InterruptedException {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runnable.run();
            return;
        }

        final ExecutedRunnable er = new ExecutedRunnable(runnable);
        getHandler().post(er);

        synchronized (er) {
            if (!er.isExecuted()) {
                er.wait(waitMillis);
            }
        }
    }

    private synchronized Handler getHandler() {
        if (mHandler == null) {
            mHandler = new Handler(Looper.getMainLooper());
        }
        return mHandler;
    }

    public boolean isApplicationInForeground() {
        enforceMainLooper();
        return mNotificationModel.isApplicationInForeground();
    }

    public void setApplicationInForeground(boolean inForeground) {
        enforceMainLooper();

        if (mNotificationModel.isApplicationInForeground() != inForeground) {
            mNotificationModel.setApplicationInForeground(inForeground);
            mSilentSettingsModel.updateSilentState();
        }
    }

    public Uri getDefaultAlarmRingtoneUriFromSettings() {
        enforceMainLooper();
        return mAlarmModel.getDefaultAlarmRingtoneUriFromSettings();
    }

    public Uri getAlarmRingtoneUriFromSettings() {
        enforceMainLooper();
        return mAlarmModel.getAlarmRingtoneUriFromSettings();
    }

    public String getAlarmRingtoneTitle() {
        enforceMainLooper();
        return mAlarmModel.getAlarmRingtoneTitle();
    }

    public void setAlarmRingtoneUriFromSettings(@NonNull Uri uri) {
        enforceMainLooper();
        mAlarmModel.setAlarmRingtoneUriFromSettings(uri);
    }

    public long currentTimeMillis() {
        return System.currentTimeMillis();
    }

    public long elapsedRealtime() {
        return SystemClock.elapsedRealtime();
    }

    public boolean is24HourFormat() {
        return DateFormat.is24HourFormat(DeskClockApplication.getAppContext());
    }

    @NonNull
    public Calendar getCalendar() {
        final Calendar calendar = Calendar.getInstance();
        calendar.setTimeInMillis(currentTimeMillis());
        return calendar;
    }

    public void loadRingtoneTitles() {
        enforceNotMainLooper();
        mRingtoneModel.loadRingtoneTitles();
    }

    public String getRingtoneTitle(@NonNull Uri uri) {
        enforceMainLooper();
        return mRingtoneModel.getRingtoneTitle(uri);
    }

    public Uri customRingtoneToAdd(@NonNull Uri uri, @NonNull String title) {
        enforceMainLooper();
        return mRingtoneModel.customRingtoneToAdd(uri, title);
    }

    public void removeCustomRingtone(@NonNull Uri uri) {
        enforceMainLooper();
        mRingtoneModel.removeCustomRingtone(uri);
    }

    public boolean isCustomRingtoneAlreadyAdded(@NonNull String name, long size) {
        return mRingtoneModel.customRingtoneAlreadyAdded(name, size) != null;
    }

    @NonNull
    public List<CustomRingtone> getCustomRingtones() {
        enforceMainLooper();
        return mRingtoneModel.getCustomRingtones();
    }

    public void addSilentSettingsListener(@NonNull OnSilentSettingsListener silentSettingsListener) {
        enforceMainLooper();
        mSilentSettingsModel.addSilentSettingsListener(silentSettingsListener);
    }

    public void removeSilentSettingsListener(@NonNull OnSilentSettingsListener silentSettingsListener) {
        enforceMainLooper();
        mSilentSettingsModel.removeSilentSettingsListener(silentSettingsListener);
    }

    public enum ClockStyle {ANALOG, ANALOG_MATERIAL, DIGITAL}

    public enum PowerButtonBehavior {NOTHING, SNOOZE, DISMISS, MUTE}

    public enum VolumeButtonBehavior {CHANGE_VOLUME, SNOOZE, DISMISS, MUTE, NOTHING}

    public enum HeadphonesButtonBehavior {NOTHING, SNOOZE, DISMISS, MUTE}

    public enum SilentSetting {
        DO_NOT_DISTURB(R.string.alarms_blocked_by_dnd, 0),
        SILENT_RINGTONE(R.string.silent_default_alarm_ringtone, R.string.change_setting_action);

        private final @StringRes
        int mLabelResId;
        private final @StringRes
        int mActionResId;

        SilentSetting(int labelResId, int actionResId) {
            mLabelResId = labelResId;
            mActionResId = actionResId;
        }

        public @StringRes
        int getLabelResId() {
            return mLabelResId;
        }

        public @StringRes
        int getActionResId() {
            return mActionResId;
        }

        public boolean isActionEnabled() {
            return mActionResId != 0;
        }

        public boolean executeAction(@NonNull Context context) {
            if (this == SILENT_RINGTONE) {
                try {
                    context.startActivity(new Intent(ACTION_SOUND_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    return true;
                } catch (ActivityNotFoundException ex) {
                    return false;
                }
            }

            return true;
        }
    }

    private static class ExecutedRunnable implements Runnable {

        private final Runnable mDelegate;
        private boolean mExecuted;

        private ExecutedRunnable(@NonNull Runnable delegate) {
            this.mDelegate = delegate;
        }

        @Override
        public void run() {
            mDelegate.run();

            synchronized (this) {
                mExecuted = true;
                notifyAll();
            }
        }

        private boolean isExecuted() {
            return mExecuted;
        }
    }
}
