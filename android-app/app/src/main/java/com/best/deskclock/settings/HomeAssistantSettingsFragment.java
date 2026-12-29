// SPDX-License-Identifier: GPL-3.0-only

package com.best.deskclock.settings;

import static com.best.deskclock.settings.PreferencesKeys.KEY_HA_API_KEY;
import static com.best.deskclock.settings.PreferencesKeys.KEY_HA_DEVICE_NAME;
import static com.best.deskclock.settings.PreferencesKeys.KEY_HA_SERVER_ADDRESS;
import static com.best.deskclock.settings.PreferencesKeys.KEY_HA_SYNC_ENABLED;
import static com.best.deskclock.settings.PreferencesKeys.KEY_HA_SYNC_NOW;

import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.text.format.DateFormat;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.Preference;
import androidx.preference.SwitchPreferenceCompat;

import com.best.deskclock.R;
import com.best.deskclock.base.BaseSettingsScreenFragment;
import com.best.deskclock.homeassistant.HomeAssistantPayloadBuilder;
import com.best.deskclock.homeassistant.HomeAssistantSyncConfig;
import com.best.deskclock.homeassistant.HomeAssistantSyncManager;
import com.best.deskclock.uicomponents.CustomDialog;
import com.best.deskclock.uicomponents.toast.CustomToast;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.util.Date;

/**
 * Settings screen for configuring one-way Home Assistant webhook sync.
 */
public class HomeAssistantSettingsFragment extends BaseSettingsScreenFragment
    implements Preference.OnPreferenceClickListener, Preference.OnPreferenceChangeListener {

    private SwitchPreferenceCompat mSyncEnabledPref;
    private Preference mServerAddressPref;
    private Preference mApiKeyPref;
    private Preference mDeviceNamePref;
    private Preference mSyncNowPref;

    private boolean mSyncInProgress = false;

    @Override
    protected String getFragmentTitle() {
        return getString(R.string.ha_settings_title);
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        addPreferencesFromResource(R.xml.settings_home_assistant);

        mSyncEnabledPref = findPreference(KEY_HA_SYNC_ENABLED);
        mServerAddressPref = findPreference(KEY_HA_SERVER_ADDRESS);
        mApiKeyPref = findPreference(KEY_HA_API_KEY);
        mDeviceNamePref = findPreference(KEY_HA_DEVICE_NAME);
        mSyncNowPref = findPreference(KEY_HA_SYNC_NOW);

        if (mSyncEnabledPref != null) {
            mSyncEnabledPref.setOnPreferenceChangeListener(this);
        }
        if (mServerAddressPref != null) {
            mServerAddressPref.setOnPreferenceClickListener(this);
        }
        if (mApiKeyPref != null) {
            mApiKeyPref.setOnPreferenceClickListener(this);
        }
        if (mDeviceNamePref != null) {
            mDeviceNamePref.setOnPreferenceClickListener(this);
        }
        if (mSyncNowPref != null) {
            mSyncNowPref.setOnPreferenceClickListener(this);
        }

        refreshSummaries();
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshSummaries();
    }

    @Override
    public boolean onPreferenceChange(@NonNull Preference preference, Object newValue) {
        if (KEY_HA_SYNC_ENABLED.equals(preference.getKey())) {
            boolean enabled = Boolean.TRUE.equals(newValue);
            HomeAssistantSyncConfig.setSyncEnabled(getPrefs(), enabled);
            if (enabled && HomeAssistantSyncConfig.hasValidConnection(getPrefs())) {
                HomeAssistantSyncManager.notifyStateChanged(
                    requireContext(),
                    HomeAssistantPayloadBuilder.EVENT_SCHEDULE_CHANGED
                );
            }
            refreshSummaries();
            return true;
        }
        return false;
    }

    @Override
    public boolean onPreferenceClick(@NonNull Preference preference) {
        switch (preference.getKey()) {
            case KEY_HA_SERVER_ADDRESS -> {
                showServerAddressDialog();
                return true;
            }
            case KEY_HA_API_KEY -> {
                showApiKeyDialog();
                return true;
            }
            case KEY_HA_DEVICE_NAME -> {
                showDeviceNameDialog();
                return true;
            }
            case KEY_HA_SYNC_NOW -> {
                triggerManualSync();
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    private void showServerAddressDialog() {
        View dialogView = LayoutInflater.from(requireContext())
            .inflate(R.layout.dialog_ha_text_input, null);
        TextInputLayout inputLayout = dialogView.findViewById(R.id.text_input_layout);
        TextInputEditText editText = dialogView.findViewById(R.id.edit_text);
        TextView helperText = dialogView.findViewById(R.id.helper_text);

        inputLayout.setHint(getString(R.string.ha_server_address_hint));
        editText.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        editText.setText(HomeAssistantSyncConfig.getServerAddress(getPrefs()));
        editText.setTypeface(getGeneralTypeface());
        if (editText.getText() != null) {
            editText.setSelection(editText.getText().length());
        }

        helperText.setVisibility(View.VISIBLE);
        helperText.setTypeface(getGeneralTypeface());
        helperText.setText(R.string.ha_server_address_helper);

        mActiveDialog = CustomDialog.create(
            requireContext(),
            null,
            null,
            getString(R.string.ha_server_address_title),
            null,
            dialogView,
            getString(android.R.string.ok),
            (d, which) -> {
                String value = editText.getText() != null ? editText.getText().toString().trim() : "";
                if (!value.isEmpty() && !HomeAssistantSyncConfig.isValidServerAddress(value)) {
                    CustomToast.show(requireContext(), getAccentStyle(), getGeneralTypeface(),
                        R.string.ha_server_address_invalid);
                    return;
                }
                HomeAssistantSyncConfig.setServerAddress(getPrefs(), value);
                refreshSummaries();
                if (HomeAssistantSyncConfig.isConfigured(getPrefs())) {
                    HomeAssistantSyncManager.notifyStateChanged(
                        requireContext(),
                        HomeAssistantPayloadBuilder.EVENT_SCHEDULE_CHANGED
                    );
                }
            },
            getString(android.R.string.cancel),
            null,
            null,
            null,
            null,
            CustomDialog.SoftInputMode.SHOW_KEYBOARD
        );
        mActiveDialog.show();
    }

    private void showApiKeyDialog() {
        View dialogView = LayoutInflater.from(requireContext())
            .inflate(R.layout.dialog_ha_text_input, null);
        TextInputLayout inputLayout = dialogView.findViewById(R.id.text_input_layout);
        TextInputEditText editText = dialogView.findViewById(R.id.edit_text);
        TextView helperText = dialogView.findViewById(R.id.helper_text);

        inputLayout.setHint(getString(R.string.ha_api_key_hint));
        editText.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        editText.setText(HomeAssistantSyncConfig.getApiKey(getPrefs()));
        editText.setTypeface(getGeneralTypeface());
        if (editText.getText() != null) {
            editText.setSelection(editText.getText().length());
        }

        helperText.setVisibility(View.VISIBLE);
        helperText.setTypeface(getGeneralTypeface());
        helperText.setText(R.string.ha_api_key_helper);

        mActiveDialog = CustomDialog.create(
            requireContext(),
            null,
            null,
            getString(R.string.ha_api_key_title),
            null,
            dialogView,
            getString(android.R.string.ok),
            (d, which) -> {
                String value = editText.getText() != null ? editText.getText().toString().trim() : "";
                if (!value.isEmpty() && !HomeAssistantSyncConfig.isValidApiKey(value)) {
                    CustomToast.show(requireContext(), getAccentStyle(), getGeneralTypeface(),
                        R.string.ha_api_key_invalid);
                    return;
                }
                HomeAssistantSyncConfig.setApiKey(getPrefs(), value);
                refreshSummaries();
                if (HomeAssistantSyncConfig.isConfigured(getPrefs())) {
                    HomeAssistantSyncManager.notifyStateChanged(
                        requireContext(),
                        HomeAssistantPayloadBuilder.EVENT_SCHEDULE_CHANGED
                    );
                }
            },
            getString(android.R.string.cancel),
            null,
            null,
            null,
            null,
            CustomDialog.SoftInputMode.SHOW_KEYBOARD
        );
        mActiveDialog.show();
    }

    private void showDeviceNameDialog() {
        View dialogView = LayoutInflater.from(requireContext())
            .inflate(R.layout.dialog_ha_text_input, null);
        TextInputLayout inputLayout = dialogView.findViewById(R.id.text_input_layout);
        TextInputEditText editText = dialogView.findViewById(R.id.edit_text);

        inputLayout.setHint(Build.MODEL != null && !Build.MODEL.isEmpty() ? Build.MODEL : "Android");
        editText.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        editText.setText(HomeAssistantSyncConfig.getDeviceName(getPrefs()));
        editText.setTypeface(getGeneralTypeface());
        if (editText.getText() != null) {
            editText.setSelection(editText.getText().length());
        }

        mActiveDialog = CustomDialog.create(
            requireContext(),
            null,
            null,
            getString(R.string.ha_device_name_title),
            null,
            dialogView,
            getString(android.R.string.ok),
            (d, which) -> {
                String value = editText.getText() != null ? editText.getText().toString().trim() : "";
                HomeAssistantSyncConfig.setDeviceName(getPrefs(), value);
                refreshSummaries();
                if (HomeAssistantSyncConfig.isConfigured(getPrefs())) {
                    HomeAssistantSyncManager.notifyStateChanged(
                        requireContext(),
                        HomeAssistantPayloadBuilder.EVENT_SCHEDULE_CHANGED
                    );
                }
            },
            getString(android.R.string.cancel),
            null,
            null,
            null,
            null,
            CustomDialog.SoftInputMode.SHOW_KEYBOARD
        );
        mActiveDialog.show();
    }

    private void triggerManualSync() {
        if (mSyncInProgress) {
            return;
        }
        if (!HomeAssistantSyncConfig.hasValidConnection(getPrefs())) {
            CustomToast.show(requireContext(), getAccentStyle(), getGeneralTypeface(),
                R.string.ha_config_incomplete);
            return;
        }

        mSyncInProgress = true;
        if (mSyncNowPref != null) {
            mSyncNowPref.setSummary(R.string.ha_sync_in_progress);
        }

        HomeAssistantSyncManager.syncNow(requireContext(), HomeAssistantPayloadBuilder.EVENT_TEST, result -> {
            mSyncInProgress = false;
            if (!isAdded()) {
                return;
            }
            refreshSummaries();
            int toastRes = result.success ? R.string.ha_sync_toast_success : R.string.ha_sync_toast_failed;
            CustomToast.show(requireContext(), getAccentStyle(), getGeneralTypeface(), toastRes);
        });
    }

    private void refreshSummaries() {
        if (mServerAddressPref != null) {
            String address = HomeAssistantSyncConfig.getServerAddress(getPrefs());
            if (address.isEmpty()) {
                mServerAddressPref.setSummary(R.string.ha_server_address_not_set);
            } else if (HomeAssistantSyncConfig.isCleartextHttp(address)) {
                mServerAddressPref.setSummary(getString(R.string.ha_server_address_cleartext_summary, address));
            } else {
                mServerAddressPref.setSummary(address);
            }
        }

        if (mApiKeyPref != null) {
            String apiKey = HomeAssistantSyncConfig.getApiKey(getPrefs());
            if (apiKey.isEmpty()) {
                mApiKeyPref.setSummary(R.string.ha_api_key_not_set);
            } else {
                mApiKeyPref.setSummary(HomeAssistantSyncConfig.maskApiKey(apiKey));
            }
        }

        if (mDeviceNamePref != null) {
            mDeviceNamePref.setSummary(HomeAssistantSyncConfig.getDeviceName(getPrefs()));
        }

        if (mSyncNowPref != null && !mSyncInProgress) {
            long lastTime = HomeAssistantSyncConfig.getLastSyncTime(getPrefs());
            if (lastTime <= 0L) {
                mSyncNowPref.setSummary(R.string.ha_sync_status_never);
            } else {
                String formattedTime = DateFormat.getTimeFormat(requireContext()).format(new Date(lastTime));
                String detail = HomeAssistantSyncConfig.getLastSyncMessage(getPrefs());
                if (HomeAssistantSyncConfig.isLastSyncOk(getPrefs())) {
                    mSyncNowPref.setSummary(getString(R.string.ha_sync_status_success, formattedTime, detail));
                } else {
                    mSyncNowPref.setSummary(getString(R.string.ha_sync_status_failed, formattedTime, detail));
                }
            }
        }
    }
}
