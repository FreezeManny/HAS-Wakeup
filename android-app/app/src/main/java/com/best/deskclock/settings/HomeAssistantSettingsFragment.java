// SPDX-License-Identifier: GPL-3.0-only

package com.best.deskclock.settings;

import static com.best.deskclock.settings.PreferencesKeys.KEY_HA_DEVICE_NAME;
import static com.best.deskclock.settings.PreferencesKeys.KEY_HA_SYNC_ENABLED;
import static com.best.deskclock.settings.PreferencesKeys.KEY_HA_SYNC_NOW;
import static com.best.deskclock.settings.PreferencesKeys.KEY_HA_WEBHOOK_URL;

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
    private Preference mWebhookUrlPref;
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
        mWebhookUrlPref = findPreference(KEY_HA_WEBHOOK_URL);
        mDeviceNamePref = findPreference(KEY_HA_DEVICE_NAME);
        mSyncNowPref = findPreference(KEY_HA_SYNC_NOW);

        if (mSyncEnabledPref != null) {
            mSyncEnabledPref.setOnPreferenceChangeListener(this);
        }
        if (mWebhookUrlPref != null) {
            mWebhookUrlPref.setOnPreferenceClickListener(this);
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
            if (enabled && HomeAssistantSyncConfig.isValidWebhookUrl(HomeAssistantSyncConfig.getWebhookUrl(getPrefs()))) {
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
            case KEY_HA_WEBHOOK_URL -> {
                showWebhookUrlDialog();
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

    private void showWebhookUrlDialog() {
        View dialogView = LayoutInflater.from(requireContext())
            .inflate(R.layout.dialog_ha_text_input, null);
        TextInputLayout inputLayout = dialogView.findViewById(R.id.text_input_layout);
        TextInputEditText editText = dialogView.findViewById(R.id.edit_text);
        TextView helperText = dialogView.findViewById(R.id.helper_text);

        inputLayout.setHint(getString(R.string.ha_webhook_url_hint));
        editText.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        editText.setText(HomeAssistantSyncConfig.getWebhookUrl(getPrefs()));
        editText.setTypeface(getGeneralTypeface());
        if (editText.getText() != null) {
            editText.setSelection(editText.getText().length());
        }

        helperText.setVisibility(View.VISIBLE);
        helperText.setTypeface(getGeneralTypeface());
        helperText.setText(R.string.ha_webhook_url_helper);

        mActiveDialog = CustomDialog.create(
            requireContext(),
            null,
            null,
            getString(R.string.ha_webhook_url_title),
            null,
            dialogView,
            getString(android.R.string.ok),
            (d, which) -> {
                String value = editText.getText() != null ? editText.getText().toString().trim() : "";
                if (!value.isEmpty() && !HomeAssistantSyncConfig.isValidWebhookUrl(value)) {
                    CustomToast.show(requireContext(), getAccentStyle(), getGeneralTypeface(),
                        R.string.ha_webhook_url_invalid);
                    return;
                }
                HomeAssistantSyncConfig.setWebhookUrl(getPrefs(), value);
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
        String url = HomeAssistantSyncConfig.getWebhookUrl(getPrefs());
        if (!HomeAssistantSyncConfig.isValidWebhookUrl(url)) {
            CustomToast.show(requireContext(), getAccentStyle(), getGeneralTypeface(),
                R.string.ha_webhook_url_invalid);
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
        if (mWebhookUrlPref != null) {
            String url = HomeAssistantSyncConfig.getWebhookUrl(getPrefs());
            if (url.isEmpty()) {
                mWebhookUrlPref.setSummary(R.string.ha_webhook_url_not_set);
            } else if (HomeAssistantSyncConfig.isCleartextHttp(url)) {
                mWebhookUrlPref.setSummary(getString(R.string.ha_webhook_url_cleartext_summary, url));
            } else {
                mWebhookUrlPref.setSummary(url);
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
