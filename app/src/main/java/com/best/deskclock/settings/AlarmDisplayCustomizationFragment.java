// SPDX-License-Identifier: GPL-3.0-only

package com.best.deskclock.settings;

import static com.best.deskclock.settings.PreferencesDefaultValues.AMOLED_DARK_MODE;
import static com.best.deskclock.settings.PreferencesKeys.*;

import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.HapticFeedbackConstantsCompat;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.SwitchPreferenceCompat;

import com.best.deskclock.R;
import com.best.deskclock.base.BaseSettingsScreenFragment;
import com.best.deskclock.data.SettingsDAO;
import com.best.deskclock.settings.custompreference.ColorPickerPreference;
import com.best.deskclock.utils.AlarmUtils;
import com.best.deskclock.utils.ThemeUtils;
import com.best.deskclock.utils.Utils;
import com.google.android.material.color.MaterialColors;

import java.util.Calendar;

public class AlarmDisplayCustomizationFragment extends BaseSettingsScreenFragment
    implements Preference.OnPreferenceChangeListener, Preference.OnPreferenceClickListener {

    String[] mAlarmClockStyleValues;
    String mAnalogClock;
    String mMaterialAnalogClock;
    String mDigitalClock;

    ListPreference mAlarmClockStylePref;
    ListPreference mAlarmClockDialPref;
    ListPreference mAlarmClockDialMaterialPref;
    ListPreference mAlarmClockSecondHandPref;
    SwitchPreferenceCompat mDisplaySecondsPref;
    SwitchPreferenceCompat mSwipeActionPref;
    SwitchPreferenceCompat mDisplaySnoozeSelectorPref;
    ColorPickerPreference mBackgroundColorPref;
    ColorPickerPreference mAlarmSecondHandColorPref;
    ColorPickerPreference mAlarmButtonColorPref;
    ColorPickerPreference mSnoozeButtonColorPref;
    ColorPickerPreference mDismissButtonColorPref;
    SwitchPreferenceCompat mDisplayTextShadowPref;
    SwitchPreferenceCompat mDisplayAlarmActionMessagePref;
    SwitchPreferenceCompat mDisplayRingtoneTitlePref;
    Preference mAlarmPreviewPref;

    @Override
    protected String getFragmentTitle() {
        return getString(R.string.display_settings_title);
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        addPreferencesFromResource(R.xml.settings_alarm_display);

        mAlarmClockStylePref = findPreference(KEY_ALARM_CLOCK_STYLE);
        mAlarmClockDialPref = findPreference(KEY_ALARM_CLOCK_DIAL);
        mAlarmClockDialMaterialPref = findPreference(KEY_ALARM_CLOCK_DIAL_MATERIAL);
        mDisplaySecondsPref = findPreference(KEY_DISPLAY_ALARM_SECOND_HAND);
        mAlarmClockSecondHandPref = findPreference(KEY_ALARM_CLOCK_SECOND_HAND);
        mSwipeActionPref = findPreference(KEY_SWIPE_ACTION);
        mDisplaySnoozeSelectorPref = findPreference(KEY_DISPLAY_SNOOZE_SELECTOR);
        mBackgroundColorPref = findPreference(KEY_ALARM_BACKGROUND_COLOR);
        mAlarmSecondHandColorPref = findPreference(KEY_ALARM_SECOND_HAND_COLOR);
        mAlarmButtonColorPref = findPreference(KEY_ALARM_BUTTON_COLOR);
        mSnoozeButtonColorPref = findPreference(KEY_SNOOZE_BUTTON_COLOR);
        mDismissButtonColorPref = findPreference(KEY_DISMISS_BUTTON_COLOR);
        mDisplayTextShadowPref = findPreference(KEY_ALARM_DISPLAY_TEXT_SHADOW);
        mDisplayAlarmActionMessagePref = findPreference(KEY_DISPLAY_ALARM_ACTION_MESSAGE);
        mDisplayRingtoneTitlePref = findPreference(KEY_DISPLAY_RINGTONE_TITLE);
        mAlarmPreviewPref = findPreference(KEY_ALARM_PREVIEW);

        mAlarmClockStyleValues = getResources().getStringArray(R.array.clock_style_values);
        mAnalogClock = mAlarmClockStyleValues[0];
        mMaterialAnalogClock = mAlarmClockStyleValues[1];
        mDigitalClock = mAlarmClockStyleValues[2];

        setupPreferences();
        onRefreshPreferencesState();
    }

    @Override
    public boolean onPreferenceChange(@NonNull Preference pref, @NonNull Object newValue) {
        switch (pref.getKey()) {
            case KEY_ALARM_CLOCK_STYLE -> {
                final int clockIndex = mAlarmClockStylePref.findIndexOfValue((String) newValue);
                mAlarmClockStylePref.setSummary(mAlarmClockStylePref.getEntries()[clockIndex]);
            }

            case KEY_ALARM_CLOCK_DIAL, KEY_ALARM_CLOCK_DIAL_MATERIAL, KEY_ALARM_CLOCK_SECOND_HAND -> {
                final ListPreference preference = (ListPreference) pref;
                final int index = preference.findIndexOfValue((String) newValue);
                preference.setSummary(preference.getEntries()[index]);
            }

            case KEY_DISPLAY_ALARM_SECOND_HAND, KEY_SWIPE_ACTION, KEY_DISPLAY_SNOOZE_SELECTOR,
                 KEY_ALARM_DISPLAY_TEXT_SHADOW, KEY_DISPLAY_RINGTONE_TITLE,
                 KEY_DISPLAY_ALARM_ACTION_MESSAGE ->
                Utils.performHapticFeedback(getView(), isVibrationsEnabled(), HapticFeedbackConstantsCompat.VIRTUAL_KEY);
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
        if (KEY_ALARM_PREVIEW.equals(pref.getKey())) {
            launchPreview();
        }

        return true;
    }

    @Override
    protected boolean isPreferenceVisible(@NonNull Preference pref, @NonNull String key) {
        return switch (key) {
            case KEY_ALARM_CLOCK_DIAL -> mAlarmClockStylePref.getValue().equals(mAnalogClock);
            case KEY_ALARM_CLOCK_DIAL_MATERIAL -> mAlarmClockStylePref.getValue().equals(mMaterialAnalogClock);
            case KEY_ALARM_BACKGROUND_AMOLED_COLOR -> isAmoledMode();
            case KEY_ALARM_BACKGROUND_COLOR -> !isAmoledMode();
            case KEY_ALARM_CLOCK_COLOR -> !mAlarmClockStylePref.getValue().equals(mMaterialAnalogClock);
            case KEY_ALARM_ANALOG_CLOCK_SIZE, KEY_DISPLAY_ALARM_SECOND_HAND -> !mAlarmClockStylePref.getValue().equals(mDigitalClock);
            case KEY_ALARM_CLOCK_SECOND_HAND, KEY_ALARM_SECOND_HAND_COLOR -> mAlarmClockStylePref.getValue().equals(mAnalogClock)
                && mDisplaySecondsPref.isChecked();
            case KEY_SLIDE_ZONE_HEIGHT, KEY_SLIDE_ZONE_COLOR, KEY_ALARM_BUTTON_COLOR -> mSwipeActionPref.isChecked();
            case KEY_SNOOZE_BUTTON_COLOR, KEY_DISMISS_BUTTON_COLOR -> !mSwipeActionPref.isChecked();
            case KEY_SNOOZE_ZONE_COLOR, KEY_SNOOZE_MINUS_BUTTON_COLOR, KEY_SNOOZE_PLUS_BUTTON_COLOR, KEY_SNOOZE_SELECTOR_TEXT_COLOR,
                 KEY_SNOOZE_MINUS_SYMBOL_COLOR, KEY_SNOOZE_PLUS_SYMBOL_COLOR -> mDisplaySnoozeSelectorPref.isChecked();
            case KEY_ALARM_DIGITAL_CLOCK_FONT_SIZE -> mAlarmClockStylePref.getValue().equals(mDigitalClock);
            case KEY_ALARM_SHADOW_COLOR, KEY_ALARM_SHADOW_OFFSET -> mDisplayTextShadowPref.isChecked();
            case KEY_RINGTONE_TITLE_COLOR -> mDisplayRingtoneTitlePref.isChecked();
            default -> super.isPreferenceVisible(pref, key);
        };
    }

    @Override
    protected boolean shouldShowPreviewMenu() {
        return true;
    }

    @Override
    protected void onPreviewMenuClicked() {
        launchPreview();
    }

    @Override
    protected void onRefreshPreferencesState() {
        invalidatePreferencesVisibility();
    }

    private void setupPreferences() {
        mAlarmClockStylePref.setSummary(mAlarmClockStylePref.getEntry());
        mAlarmClockStylePref.setOnPreferenceChangeListener(this);

        mAlarmClockDialPref.setSummary(mAlarmClockDialPref.getEntry());
        mAlarmClockDialPref.setOnPreferenceChangeListener(this);

        mAlarmClockDialMaterialPref.setSummary(mAlarmClockDialMaterialPref.getEntry());
        mAlarmClockDialMaterialPref.setOnPreferenceChangeListener(this);

        String activeAccentColor = ThemeUtils.getActiveAccentColor(
            requireContext(),
            SettingsDAO.isAutoNightAccentColorEnabled(getPrefs()),
            SettingsDAO.getNightAccentColor(getPrefs()),
            SettingsDAO.getAccentColor(getPrefs())
        );
        int defaultBackgroundColor = ThemeUtils.getNightBackgroundColor(requireContext(), activeAccentColor);
        mBackgroundColorPref.setDefaultValue(defaultBackgroundColor);

        mDisplaySecondsPref.setOnPreferenceChangeListener(this);

        mAlarmClockSecondHandPref.setSummary(mAlarmClockSecondHandPref.getEntry());
        mAlarmClockSecondHandPref.setOnPreferenceChangeListener(this);

        mSwipeActionPref.setOnPreferenceChangeListener(this);
        mDisplaySnoozeSelectorPref.setOnPreferenceChangeListener(this);

        int color = MaterialColors.getColor(requireContext(), com.google.android.material.R.attr.colorPrimaryInverse, Color.BLACK);
        mAlarmSecondHandColorPref.setDefaultValue(color);
        mAlarmButtonColorPref.setDefaultValue(color);
        mSnoozeButtonColorPref.setDefaultValue(color);
        mDismissButtonColorPref.setDefaultValue(color);

        mDisplayTextShadowPref.setOnPreferenceChangeListener(this);
        mDisplayAlarmActionMessagePref.setOnPreferenceChangeListener(this);
        mDisplayRingtoneTitlePref.setOnPreferenceChangeListener(this);

        mAlarmPreviewPref.setOnPreferenceClickListener(this);
    }

    private void launchPreview() {
        Intent previewIntent = new Intent(requireContext(), AlarmDisplayPreviewActivity.class);
        Calendar now = Calendar.getInstance();

        previewIntent.putExtra(AlarmUtils.EXTRA_PREVIEW_HOUR, now.get(Calendar.HOUR_OF_DAY));
        previewIntent.putExtra(AlarmUtils.EXTRA_PREVIEW_MINUTE, now.get(Calendar.MINUTE));

        ThemeUtils.startActivityWithTransition(requireContext(), previewIntent, SettingsDAO.isFadeTransitionsEnabled(getPrefs()));
    }

    private boolean isAmoledMode() {
        return ThemeUtils.isNight(getResources()) && SettingsDAO.getDarkMode(getPrefs()).equals(AMOLED_DARK_MODE);
    }

}
