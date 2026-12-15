// SPDX-License-Identifier: GPL-3.0-only

package com.best.deskclock.settings;

import static com.best.deskclock.settings.PreferencesKeys.KEY_NEXT_ALARM_WIDGET_CUSTOMIZATION;

import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.Preference;

import com.best.deskclock.R;
import com.best.deskclock.base.BaseSettingsScreenFragment;

public class WidgetSettingsFragment extends BaseSettingsScreenFragment implements Preference.OnPreferenceClickListener {

    Preference mNextAlarmWidgetCustomizationPref;

    @Override
    protected String getFragmentTitle() {
        return getString(R.string.widgets_settings);
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        addPreferencesFromResource(R.xml.settings_widgets);

        mNextAlarmWidgetCustomizationPref = findPreference(KEY_NEXT_ALARM_WIDGET_CUSTOMIZATION);

        setupPreferences();

        onRefreshPreferencesState();
    }

    @Override
    public boolean onPreferenceClick(@NonNull Preference pref) {
        if (KEY_NEXT_ALARM_WIDGET_CUSTOMIZATION.equals(pref.getKey())) {
            animateAndShowFragment(new AppWidgetNextAlarmSettingsFragment());
        }

        return true;
    }

    @Override
    protected void onRefreshPreferencesState() {
        invalidatePreferencesVisibility();
    }

    private void setupPreferences() {
        mNextAlarmWidgetCustomizationPref.setOnPreferenceClickListener(this);
    }

}
