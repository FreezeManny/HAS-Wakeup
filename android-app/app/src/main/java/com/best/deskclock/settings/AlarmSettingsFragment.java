// SPDX-License-Identifier: GPL-3.0-only

package com.best.deskclock.settings;

import static android.app.Activity.RESULT_OK;
import static com.best.deskclock.settings.PreferencesDefaultValues.*;
import static com.best.deskclock.settings.PreferencesKeys.*;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.HapticFeedbackConstantsCompat;
import androidx.fragment.app.FragmentManager;
import androidx.lifecycle.LifecycleOwner;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.SwitchPreferenceCompat;

import com.best.deskclock.R;
import com.best.deskclock.alarms.AlarmUpdateHandler;
import com.best.deskclock.base.AppExecutors;
import com.best.deskclock.base.BaseSettingsScreenFragment;
import com.best.deskclock.data.SettingsDAO;
import com.best.deskclock.dialogfragment.AlarmNotificationReminderDialogFragment;
import com.best.deskclock.dialogfragment.VibrationStartDelayDialogFragment;
import com.best.deskclock.provider.Alarm;
import com.best.deskclock.settings.custompreference.AlarmNotificationReminderPreference;
import com.best.deskclock.settings.custompreference.AlarmVolumePreference;
import com.best.deskclock.settings.custompreference.CustomSliderPreference;
import com.best.deskclock.settings.custompreference.VibrationStartDelayPreference;
import com.best.deskclock.uicomponents.toast.CustomToast;
import com.best.deskclock.utils.DeviceUtils;
import com.best.deskclock.utils.FileUtils;
import com.best.deskclock.utils.RingtoneUtils;
import com.best.deskclock.utils.ThemeUtils;
import com.best.deskclock.utils.Utils;

import java.util.List;

public class AlarmSettingsFragment extends BaseSettingsScreenFragment
    implements Preference.OnPreferenceChangeListener, Preference.OnPreferenceClickListener {

    private AudioManager mAudioManager;

    private final AudioDeviceCallback mAudioDeviceCallback = new AudioDeviceCallback() {
        @Override
        public void onAudioDevicesAdded(@NonNull AudioDeviceInfo[] addedDevices) {
            super.onAudioDevicesAdded(addedDevices);
            if (!isAdded()) {
                return;
            }

            mAlarmVolumePref.stopRingtonePreview();

            for (AudioDeviceInfo device : addedDevices) {
                if (RingtoneUtils.isExternalAudioDevice(device)) {
                    refreshExternalAudioDeviceState();
                }
            }
        }

        @Override
        public void onAudioDevicesRemoved(@NonNull AudioDeviceInfo[] removedDevices) {
            super.onAudioDevicesRemoved(removedDevices);
            if (!isAdded()) {
                return;
            }

            mExternalAudioDeviceVolumePref.stopRingtonePreviewForExternalAudioDevices();

            for (AudioDeviceInfo device : removedDevices) {
                if (RingtoneUtils.isExternalAudioDevice(device)) {
                    refreshExternalAudioDeviceState();
                    break;
                }
            }
        }
    };

    private boolean mHasExternalAudioDeviceConnected;
    private boolean mHasVibrator;
    private boolean mHasAccelerometer;
    private boolean mHasProximitySensor;
    private String mActionNothing;

    private AlarmUpdateHandler mAlarmUpdateHandler;

    Preference mAlarmDisplayCustomizationPref;
    Preference mAlarmFontPref;
    AlarmVolumePreference mAlarmVolumePref;
    SwitchPreferenceCompat mAdvancedAudioPlaybackPref;
    SwitchPreferenceCompat mAutoRoutingToExternalAudioDevicePref;
    SwitchPreferenceCompat mSystemMediaVolumePref;
    CustomSliderPreference mExternalAudioDeviceVolumePref;
    VibrationStartDelayPreference mVibrationStartDelayPref;
    SwitchPreferenceCompat mEnableSnoozedOrDismissedAlarmVibrationsPref;
    ListPreference mVolumeButtonsPref;
    ListPreference mPowerButtonPref;
    ListPreference mHeadphonesButtonPref;
    ListPreference mFlipActionPref;
    ListPreference mShakeActionPref;
    SwitchPreferenceCompat mAlarmProximitySensorPref;
    SwitchPreferenceCompat mDisplayLowAlarmVolumeWarningPref;

    private final ActivityResultLauncher<Intent> fontPickerLauncher =
        registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            if (isAdded() && mIsSearchMode) {
                blockSearchResetForAWhile();
            }

            if (result.getResultCode() != RESULT_OK) {
                return;
            }

            Intent intent = result.getData();
            final Uri sourceUri = intent == null ? null : intent.getData();
            if (sourceUri == null) {
                return;
            }

            final Context appContext = requireContext().getApplicationContext();
            final int style = getAccentStyle();
            final Typeface font = getGeneralTypeface();
            final SharedPreferences prefs = getPrefs();

            appContext.getContentResolver().takePersistableUriPermission(sourceUri, Intent.FLAG_GRANT_READ_URI_PERMISSION);

            String safeTitle = FileUtils.toSafeFileName(FILE_ALARM_FONT);
            String oldFontPath = prefs.getString(KEY_ALARM_FONT, null);

            AppExecutors.getBackgroundPool().execute(() -> {
                FileUtils.clearFile(oldFontPath);
                ThemeUtils.removeFontFromCache(oldFontPath);

                Uri copiedUri = FileUtils.copyFileToDeviceProtectedStorage(appContext, sourceUri, safeTitle);

                if (copiedUri != null) {
                    prefs.edit().putString(KEY_ALARM_FONT, copiedUri.getPath()).apply();
                }

                AppExecutors.getMainThread().post(() -> {
                    if (copiedUri != null) {
                        CustomToast.show(appContext, style, font, R.string.custom_font_toast_message_selected);
                    } else {
                        CustomToast.show(appContext, style, font, R.string.font_message_error);
                    }

                    if (!isAdded() || mAlarmFontPref == null) {
                        return;
                    }

                    if (copiedUri != null) {
                        mAlarmFontPref.setTitle(getString(R.string.custom_font_title_variant));
                    } else {
                        mAlarmFontPref.setTitle(getString(R.string.custom_font_title));
                    }
                });
            });
        });

    @Override
    protected String getFragmentTitle() {
        return getString(R.string.alarm_settings);
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        final Context appContext = requireContext().getApplicationContext();
        mAudioManager = appContext.getSystemService(AudioManager.class);
        SensorManager sensorManager = appContext.getSystemService(SensorManager.class);
        mAlarmUpdateHandler = new AlarmUpdateHandler(
            requireContext(), getPrefs(), getGeneralTypeface(), null, null, isVibrationsEnabled());

        mHasVibrator = DeviceUtils.hasVibrator(appContext);
        mHasAccelerometer = sensorManager != null && sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null;
        mHasProximitySensor = sensorManager != null && sensorManager.getDefaultSensor(Sensor.TYPE_PROXIMITY) != null;
        mActionNothing = getResources().getStringArray(R.array.side_button_setting_values)[3];

        addPreferencesFromResource(R.xml.settings_alarm);

        mAlarmDisplayCustomizationPref = findPreference(KEY_ALARM_DISPLAY_CUSTOMIZATION);
        mAlarmFontPref = findPreference(KEY_ALARM_FONT);
        mAlarmVolumePref = findPreference(KEY_ALARM_VOLUME_SETTING);
        mAdvancedAudioPlaybackPref = findPreference(KEY_ADVANCED_AUDIO_PLAYBACK);
        mAutoRoutingToExternalAudioDevicePref = findPreference(KEY_AUTO_ROUTING_TO_EXTERNAL_AUDIO_DEVICE);
        mSystemMediaVolumePref = findPreference(KEY_SYSTEM_MEDIA_VOLUME);
        mExternalAudioDeviceVolumePref = findPreference(KEY_EXTERNAL_AUDIO_DEVICE_VOLUME);
        mVibrationStartDelayPref = findPreference(KEY_VIBRATION_START_DELAY);
        mEnableSnoozedOrDismissedAlarmVibrationsPref = findPreference(KEY_ENABLE_SNOOZED_OR_DISMISSED_ALARM_VIBRATIONS);
        mVolumeButtonsPref = findPreference(KEY_VOLUME_BUTTONS);
        mPowerButtonPref = findPreference(KEY_POWER_BUTTON);
        mHeadphonesButtonPref = findPreference(KEY_HEADPHONES_BUTTON);
        mFlipActionPref = findPreference(KEY_FLIP_ACTION);
        mShakeActionPref = findPreference(KEY_SHAKE_ACTION);
        mAlarmProximitySensorPref = findPreference(KEY_ENABLE_ALARM_PROXIMITY_SENSOR);
        mDisplayLowAlarmVolumeWarningPref = findPreference(KEY_DISPLAY_LOW_ALARM_VOLUME_WARNING);

        setupPreferences();
        onRefreshPreferencesState();
    }

    @Override
    public void onStart() {
        super.onStart();

        if (mAudioManager != null) {
            mAudioManager.registerAudioDeviceCallback(mAudioDeviceCallback, null);
        }
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        setupFragmentResultListeners();
    }

    @Override
    public void onResume() {
        super.onResume();

        restoreCustomFileDialogIfNeeded(KEY_ALARM_FONT, mAlarmFontPref, fontPickerLauncher, null);
    }

    @Override
    public void onStop() {
        stopRingtonePreview();

        if (mAudioManager != null) {
            mAudioManager.unregisterAudioDeviceCallback(mAudioDeviceCallback);
        }

        super.onStop();
    }

    @Override
    public void onDestroy() {
        mAlarmUpdateHandler = null;

        super.onDestroy();
    }

    @Override
    public boolean onPreferenceChange(@NonNull Preference pref, @NonNull Object newValue) {
        switch (pref.getKey()) {
            case KEY_DISPLAY_LOW_ALARM_VOLUME_WARNING, KEY_ENABLE_SNOOZED_OR_DISMISSED_ALARM_VIBRATIONS,
                 KEY_ENABLE_ALARM_PROXIMITY_SENSOR ->
                Utils.performHapticFeedback(getView(), isVibrationsEnabled(), HapticFeedbackConstantsCompat.VIRTUAL_KEY);

            case KEY_ADVANCED_AUDIO_PLAYBACK, KEY_AUTO_ROUTING_TO_EXTERNAL_AUDIO_DEVICE, KEY_SYSTEM_MEDIA_VOLUME -> {
                stopRingtonePreview();
                Utils.performHapticFeedback(getView(), isVibrationsEnabled(), HapticFeedbackConstantsCompat.VIRTUAL_KEY);

                if (getView() != null) {
                    getView().post(() -> {
                        if (isAdded()) {
                            refreshExternalAudioDeviceState();
                        }
                    });
                }
            }

            case KEY_VOLUME_BUTTONS, KEY_POWER_BUTTON, KEY_HEADPHONES_BUTTON, KEY_FLIP_ACTION -> {
                final ListPreference preference = (ListPreference) pref;
                final int index = preference.findIndexOfValue((String) newValue);
                preference.setSummary(preference.getEntries()[index]);
            }

            case KEY_SHAKE_ACTION -> {
                final int index = mShakeActionPref.findIndexOfValue((String) newValue);
                mShakeActionPref.setSummary(mShakeActionPref.getEntries()[index]);
            }
        }

        blockSearchResetForAWhile();

        if (getView() != null) {
            getView().post(() -> {
                if (isAdded()) {
                    invalidatePreferencesVisibility();
                }
            });
        }

        return true;
    }

    @Override
    public boolean onPreferenceClick(@NonNull Preference pref) {
        switch (pref.getKey()) {
            case KEY_ALARM_DISPLAY_CUSTOMIZATION -> animateAndShowFragment(new AlarmDisplayCustomizationFragment());

            case KEY_ALARM_FONT -> selectCustomFile(mAlarmFontPref, fontPickerLauncher, SettingsDAO.getAlarmFont(getPrefs()),
                KEY_ALARM_FONT, true, false, null);
        }

        return true;
    }

    @Override
    public void onDisplayPreferenceDialog(@NonNull Preference pref) {
        if (pref instanceof VibrationStartDelayPreference vibrationStartDelayPreference) {
            int currentValue = vibrationStartDelayPreference.getVibrationStartDelay();
            VibrationStartDelayDialogFragment dialogFragment = VibrationStartDelayDialogFragment.newInstance(pref.getKey(), currentValue,
                currentValue == DEFAULT_VIBRATION_START_DELAY);
            VibrationStartDelayDialogFragment.show(getParentFragmentManager(), dialogFragment);
        } else if (pref instanceof AlarmNotificationReminderPreference alarmNotificationReminderPreference) {
            int currentValue = alarmNotificationReminderPreference.getAlarmNotificationReminderTime();
            AlarmNotificationReminderDialogFragment dialogFragment =
                AlarmNotificationReminderDialogFragment.newInstance(pref.getKey(), currentValue);
            AlarmNotificationReminderDialogFragment.show(getParentFragmentManager(), dialogFragment);
        } else {
            super.onDisplayPreferenceDialog(pref);
        }
    }

    @Override
    protected boolean isPreferenceVisible(@NonNull Preference pref, @NonNull String key) {
        return switch (key) {
            case KEY_AUTO_ROUTING_TO_EXTERNAL_AUDIO_DEVICE -> mAdvancedAudioPlaybackPref.isChecked();

            case KEY_SYSTEM_MEDIA_VOLUME, KEY_HEADPHONES_BUTTON -> mAdvancedAudioPlaybackPref.isChecked()
                && mAutoRoutingToExternalAudioDevicePref.isChecked();

            case KEY_EXTERNAL_AUDIO_DEVICE_VOLUME -> mAdvancedAudioPlaybackPref.isChecked()
                && mAutoRoutingToExternalAudioDevicePref.isChecked()
                && !mSystemMediaVolumePref.isChecked();

            case KEY_ALARM_VIBRATION_CATEGORY -> mHasVibrator;

            case KEY_FLIP_ACTION, KEY_SHAKE_ACTION -> mHasAccelerometer;

            case KEY_SHAKE_INTENSITY -> mHasAccelerometer && !mShakeActionPref.getValue().equals(mActionNothing);

            case KEY_ENABLE_ALARM_PROXIMITY_SENSOR -> mHasProximitySensor;

            default -> super.isPreferenceVisible(pref, key);
        };
    }

    @Override
    protected void onRefreshPreferencesState() {
        refreshExternalAudioDeviceState();
        invalidatePreferencesVisibility();
    }

    private void refreshExternalAudioDeviceState() {
        mHasExternalAudioDeviceConnected = RingtoneUtils.hasExternalAudioDeviceConnected(
            requireContext(), SettingsDAO.isAutoRoutingToExternalAudioDevice(getPrefs())
        );

        mAlarmVolumePref.setEnabled(!mHasExternalAudioDeviceConnected);
        mExternalAudioDeviceVolumePref.setEnabled(mHasExternalAudioDeviceConnected);

        if (mHasExternalAudioDeviceConnected) {
            mAlarmVolumePref.setTitle(R.string.disconnect_external_audio_device_title);
            mExternalAudioDeviceVolumePref.setTitle(R.string.external_audio_device_volume_title);
        } else {
            mAlarmVolumePref.setTitle(R.string.alarm_volume_title);
            mExternalAudioDeviceVolumePref.setTitle(R.string.connect_external_audio_device_title);
        }
    }

    private void setupPreferences() {
        mAlarmDisplayCustomizationPref.setOnPreferenceClickListener(this);

        mAlarmFontPref.setTitle(getString(SettingsDAO.getAlarmFont(getPrefs()) == null
            ? R.string.custom_font_title
            : R.string.custom_font_title_variant));
        mAlarmFontPref.setOnPreferenceClickListener(this);

        mAdvancedAudioPlaybackPref.setOnPreferenceChangeListener(this);

        mAutoRoutingToExternalAudioDevicePref.setOnPreferenceChangeListener(this);

        mSystemMediaVolumePref.setOnPreferenceChangeListener(this);

        mEnableSnoozedOrDismissedAlarmVibrationsPref.setOnPreferenceChangeListener(this);

        mVolumeButtonsPref.setOnPreferenceChangeListener(this);
        mVolumeButtonsPref.setSummary(mVolumeButtonsPref.getEntry());

        mPowerButtonPref.setOnPreferenceChangeListener(this);
        mPowerButtonPref.setSummary(mPowerButtonPref.getEntry());

        mHeadphonesButtonPref.setOnPreferenceChangeListener(this);
        mHeadphonesButtonPref.setSummary(mHeadphonesButtonPref.getEntry());

        if (!mHasAccelerometer) {
            mFlipActionPref.setValue(DEFAULT_SHAKE_ACTION);
            mShakeActionPref.setValue(DEFAULT_SHAKE_ACTION);
        } else {
            mFlipActionPref.setSummary(mFlipActionPref.getEntry());
            mFlipActionPref.setOnPreferenceChangeListener(this);
            mShakeActionPref.setSummary(mShakeActionPref.getEntry());
            mShakeActionPref.setOnPreferenceChangeListener(this);
        }

        mAlarmProximitySensorPref.setOnPreferenceChangeListener(this);
        mDisplayLowAlarmVolumeWarningPref.setOnPreferenceChangeListener(this);
    }

    private void setupFragmentResultListeners() {
        final FragmentManager parentFragmentManager = getParentFragmentManager();
        final LifecycleOwner viewLifecycleOwner = getViewLifecycleOwner();
        final Context appContext = requireContext().getApplicationContext();
        final ContentResolver cr = appContext.getContentResolver();

        parentFragmentManager.setFragmentResultListener(VibrationStartDelayDialogFragment.REQUEST_KEY, viewLifecycleOwner,
            (requestKey, bundle) -> {
                String key = bundle.getString(VibrationStartDelayDialogFragment.RESULT_PREF_KEY);
                int newValue = bundle.getInt(VibrationStartDelayDialogFragment.VIBRATION_DELAY_VALUE);

                if (key != null) {
                    VibrationStartDelayPreference pref = findPreference(key);
                    if (pref != null) {
                        pref.setVibrationStartDelay(newValue);
                    }
                }
            });

        parentFragmentManager.setFragmentResultListener(AlarmNotificationReminderDialogFragment.REQUEST_KEY, viewLifecycleOwner,
            (requestKey, bundle) -> {
                String key = bundle.getString(AlarmNotificationReminderDialogFragment.RESULT_PREF_KEY);
                int newValue = bundle.getInt(AlarmNotificationReminderDialogFragment.ALARM_NOTIFICATION_REMINDER_VALUE);

                if (key != null) {
                    AlarmNotificationReminderPreference pref = findPreference(key);
                    if (pref != null) {
                        pref.setAlarmNotificationReminderTime(newValue);

                        AppExecutors.getDiskIO().execute(() -> {
                            List<Alarm> currentAlarms = Alarm.getAlarms(cr, null);
                            for (Alarm alarm : currentAlarms) {
                                if (alarm.enabled) {
                                    mAlarmUpdateHandler.asyncUpdateAlarm(alarm, false, false);
                                }
                            }
                        });
                    }
                }
            });
    }

    private void stopRingtonePreview() {
        if (mHasExternalAudioDeviceConnected) {
            mExternalAudioDeviceVolumePref.stopRingtonePreviewForExternalAudioDevices();
        } else {
            mAlarmVolumePref.stopRingtonePreview();
        }
    }

}
