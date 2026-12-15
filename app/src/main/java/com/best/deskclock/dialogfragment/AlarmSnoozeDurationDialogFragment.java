// SPDX-License-Identifier: GPL-3.0-only

package com.best.deskclock.dialogfragment;

import static androidx.core.util.TypedValueCompat.dpToPx;
import static com.best.deskclock.DeskClockApplication.getDefaultSharedPreferences;
import static com.best.deskclock.settings.PreferencesDefaultValues.ALARM_SNOOZE_DURATION_DISABLED;
import static com.best.deskclock.settings.PreferencesDefaultValues.DEFAULT_ALARM_SNOOZE_DURATION;

import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentManager;

import com.best.deskclock.R;
import com.best.deskclock.data.SettingsDAO;
import com.best.deskclock.databinding.AlarmSnoozeDurationDialogBinding;
import com.best.deskclock.uicomponents.CustomDialog;
import com.best.deskclock.utils.ThemeUtils;
import com.best.deskclock.utils.Utils;
import com.google.android.material.color.MaterialColors;

/**
 * DialogFragment to set a snooze duration in minutes (1 to 120 minutes, or None).
 */
public class AlarmSnoozeDurationDialogFragment extends DialogFragment {

    private static final String TAG = "set_alarm_snooze_duration_dialog";

    public static final int MIN_SNOOZE_MINUTES = 1;
    public static final int MAX_SNOOZE_MINUTES = 120;

    private static final String ALARM_SNOOZE_DURATION = "alarm_snooze_duration_";
    private static final String ARG_PREF_KEY = ALARM_SNOOZE_DURATION + "arg_pref_key";
    private static final String ARG_EDIT_ALARM_MINUTES = ALARM_SNOOZE_DURATION + "arg_edit_alarm_minutes";
    private static final String ARG_SNOOZE_DURATION_NONE = ALARM_SNOOZE_DURATION + "arg_snooze_duration_none";
    public static final String RESULT_PREF_KEY = ALARM_SNOOZE_DURATION + "result_pref_key";
    public static final String REQUEST_KEY = ALARM_SNOOZE_DURATION + "request_key";
    public static final String ALARM_SNOOZE_DURATION_VALUE = ALARM_SNOOZE_DURATION + "value";

    private AlarmSnoozeDurationDialogBinding mBinding;
    private String mPrefKey;
    private Button mOkButton;
    private Button mDefaultButton;
    private Typeface mTypeFace;
    private final TextWatcher mTextWatcher = new TextChangeListener();
    private InputMethodManager mInput;
    private boolean mUpdatingCheckbox = false;

    @NonNull
    public static AlarmSnoozeDurationDialogFragment newInstance(@NonNull String key, int snoozeDuration) {
        Bundle args = createArgs(snoozeDuration);
        args.putString(ARG_PREF_KEY, key);

        AlarmSnoozeDurationDialogFragment frag = new AlarmSnoozeDurationDialogFragment();
        frag.setArguments(args);
        return frag;
    }

    @NonNull
    public static AlarmSnoozeDurationDialogFragment newInstance(int snoozeDuration) {
        AlarmSnoozeDurationDialogFragment fragment = new AlarmSnoozeDurationDialogFragment();
        fragment.setArguments(createArgs(snoozeDuration));
        return fragment;
    }

    private static Bundle createArgs(int snoozeDuration) {
        Bundle args = new Bundle();
        boolean isNone = snoozeDuration == ALARM_SNOOZE_DURATION_DISABLED;
        int minutes = isNone ? 0 : Math.max(MIN_SNOOZE_MINUTES, Math.min(snoozeDuration, MAX_SNOOZE_MINUTES));
        args.putInt(ARG_EDIT_ALARM_MINUTES, minutes);
        args.putBoolean(ARG_SNOOZE_DURATION_NONE, isNone);
        return args;
    }

    public static void show(@NonNull FragmentManager manager, @NonNull AlarmSnoozeDurationDialogFragment fragment) {
        Utils.showDialogFragment(manager, fragment, TAG);
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        String minutesStr = mBinding.editMinutes.getText() != null ? mBinding.editMinutes.getText().toString() : "";
        int minutes = 0;
        if (!minutesStr.isEmpty()) {
            try {
                minutes = Integer.parseInt(minutesStr);
            } catch (NumberFormatException ignored) {
                minutes = 0;
            }
        }
        outState.putInt(ARG_EDIT_ALARM_MINUTES, minutes);
        outState.putBoolean(ARG_SNOOZE_DURATION_NONE, mBinding.snoozeDurationNoneCheckbox.isChecked());
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        SharedPreferences prefs = getDefaultSharedPreferences(requireContext());
        mTypeFace = ThemeUtils.loadFont(SettingsDAO.getGeneralFont(prefs));

        Bundle args = requireArguments();
        mPrefKey = args.getString(ARG_PREF_KEY, null);
        int editMinutes = args.getInt(ARG_EDIT_ALARM_MINUTES, DEFAULT_ALARM_SNOOZE_DURATION);
        boolean isNone = args.getBoolean(ARG_SNOOZE_DURATION_NONE, false);

        if (savedInstanceState != null) {
            editMinutes = savedInstanceState.getInt(ARG_EDIT_ALARM_MINUTES, editMinutes);
            isNone = savedInstanceState.getBoolean(ARG_SNOOZE_DURATION_NONE, isNone);
        }

        mInput = (InputMethodManager) requireContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        mBinding = AlarmSnoozeDurationDialogBinding.inflate(getLayoutInflater());

        mBinding.snoozeDurationNoneCheckbox.setTypeface(mTypeFace);
        mBinding.snoozeDurationNoneCheckbox.setChecked(isNone);

        mBinding.editMinutes.setTypeface(mTypeFace);
        if (!isNone) {
            mBinding.editMinutes.setText(String.valueOf(editMinutes));
        }

        updateInputState();

        mBinding.editMinutes.selectAll();
        mBinding.editMinutes.requestFocus();
        mBinding.editMinutes.setInputType(InputType.TYPE_CLASS_NUMBER);
        mBinding.editMinutes.setImeOptions(EditorInfo.IME_ACTION_DONE);
        mBinding.editMinutes.setOnEditorActionListener(new ImeDoneListener());
        mBinding.editMinutes.addTextChangedListener(mTextWatcher);
        mBinding.editMinutes.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus) {
                mBinding.editMinutes.selectAll();
            }
        });

        ThemeUtils.disableAutofill(mBinding.editMinutes);

        mBinding.snoozeDurationNoneCheckbox.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (mUpdatingCheckbox) {
                return;
            }
            mUpdatingCheckbox = true;
            updateInputState();
            updateDialogButtons();
            if (!isChecked) {
                if (mBinding.editMinutes.getText() == null || mBinding.editMinutes.getText().toString().isEmpty()) {
                    mBinding.editMinutes.setText(String.valueOf(DEFAULT_ALARM_SNOOZE_DURATION));
                }
                mBinding.editMinutes.requestFocus();
                mBinding.editMinutes.selectAll();
                if (getDialog() != null) {
                    Utils.showKeyboard(getDialog().getWindow(), mBinding.editMinutes);
                }
            }
            mUpdatingCheckbox = false;
        });

        return CustomDialog.create(
            requireContext(),
            null,
            mPrefKey != null ? null : AppCompatResources.getDrawable(requireContext(), R.drawable.ic_snooze),
            getString(R.string.snooze_duration_title),
            null,
            mBinding.getRoot(),
            getString(android.R.string.ok),
            (d, w) -> setAlarmSnoozeDurationInMinutes(),
            getString(android.R.string.cancel),
            null,
            getString(R.string.label_default),
            (d, w) -> applySnoozeDurationInMinutes(DEFAULT_ALARM_SNOOZE_DURATION),
            alertDialog -> {
                mOkButton = alertDialog.getButton(AlertDialog.BUTTON_POSITIVE);
                mDefaultButton = alertDialog.getButton(AlertDialog.BUTTON_NEUTRAL);
                updateDialogButtons();
            },
            isNone ? CustomDialog.SoftInputMode.NONE : CustomDialog.SoftInputMode.SHOW_KEYBOARD
        );
    }

    @Override
    public void onResume() {
        super.onResume();
        if (!mBinding.snoozeDurationNoneCheckbox.isChecked()) {
            mBinding.editMinutes.requestFocus();
            mBinding.editMinutes.postDelayed(() -> {
                if (getDialog() != null && mBinding != null) {
                    Utils.showKeyboard(getDialog().getWindow(), mBinding.editMinutes);
                }
            }, Utils.UI_SETTLE_SHORT_DELAY_MS);
        }
    }

    @Override
    public void onDismiss(@NonNull DialogInterface dialog) {
        Utils.ignoreNextMenuInvalidation(getActivity());
        super.onDismiss(dialog);
    }

    @Override
    public void onDestroyView() {
        mBinding.editMinutes.setOnEditorActionListener(null);
        mBinding.editMinutes.removeTextChangedListener(mTextWatcher);
        mBinding.editMinutes.setOnFocusChangeListener(null);

        mInput = null;
        mBinding = null;
        mOkButton = null;
        mDefaultButton = null;
        mTypeFace = null;

        super.onDestroyView();
    }

    private void updateInputState() {
        boolean disable = mBinding.snoozeDurationNoneCheckbox.isChecked();

        mBinding.textInputLayoutMinutes.setTypeface(mTypeFace);
        mBinding.textInputLayoutMinutes.setEnabled(!disable);

        if (disable) {
            mBinding.textInputLayoutMinutes.setHelperText(null);
            mBinding.editMinutes.setText("");
        } else {
            mBinding.textInputLayoutMinutes.setHelperText(getString(R.string.alarm_snooze_minutes_warning_box_text));
            TextView minutesHelper = mBinding.textInputLayoutMinutes.findViewById(com.google.android.material.R.id.textinput_helper_text);
            if (minutesHelper != null) {
                minutesHelper.setTypeface(mTypeFace);
            }
        }
    }

    private void updateDialogButtons() {
        if (mBinding == null) {
            return;
        }
        String text = mBinding.editMinutes.getText() != null ? mBinding.editMinutes.getText().toString() : "";
        boolean invalid = isInvalidInput(text);

        if (mOkButton != null) {
            mOkButton.setEnabled(!invalid);
        }
        if (mDefaultButton != null) {
            mDefaultButton.setEnabled(isNotDefault(text));
        }

        if (!mBinding.snoozeDurationNoneCheckbox.isChecked()) {
            int errorColor = ContextCompat.getColor(requireContext(), R.color.colorAlert);
            int defaultColor = MaterialColors.getColor(requireContext(), com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY);
            int primaryColor = MaterialColors.getColor(requireContext(), androidx.appcompat.R.attr.colorPrimary, Color.BLUE);

            mBinding.textInputLayoutMinutes.setHelperTextColor(
                ColorStateList.valueOf(invalid ? errorColor : defaultColor));
            mBinding.textInputLayoutMinutes.setBoxStrokeColor(invalid ? errorColor : primaryColor);
            mBinding.textInputLayoutMinutes.setBoxStrokeWidthFocused(
                (int) dpToPx(invalid ? 2 : 2, getResources().getDisplayMetrics()));
        }
    }

    private boolean isInvalidInput(@NonNull String minutesText) {
        if (mBinding.snoozeDurationNoneCheckbox.isChecked()) {
            return false;
        }
        if (minutesText.isEmpty()) {
            return true;
        }
        try {
            int minutes = Integer.parseInt(minutesText);
            return minutes < MIN_SNOOZE_MINUTES || minutes > MAX_SNOOZE_MINUTES;
        } catch (NumberFormatException e) {
            return true;
        }
    }

    private boolean isNotDefault(@NonNull String minutesText) {
        if (mBinding.snoozeDurationNoneCheckbox.isChecked()) {
            return true;
        }
        try {
            return Integer.parseInt(minutesText) != DEFAULT_ALARM_SNOOZE_DURATION;
        } catch (NumberFormatException e) {
            return true;
        }
    }

    private void setAlarmSnoozeDurationInMinutes() {
        int snoozeDurationInMinutes;
        if (mBinding.snoozeDurationNoneCheckbox.isChecked()) {
            snoozeDurationInMinutes = ALARM_SNOOZE_DURATION_DISABLED;
        } else {
            String text = mBinding.editMinutes.getText() != null ? mBinding.editMinutes.getText().toString() : "";
            snoozeDurationInMinutes = text.isEmpty() ? DEFAULT_ALARM_SNOOZE_DURATION : Integer.parseInt(text);
        }
        applySnoozeDurationInMinutes(snoozeDurationInMinutes);
    }

    private void applySnoozeDurationInMinutes(int snoozeDurationInMinutes) {
        Bundle result = new Bundle();
        result.putInt(ALARM_SNOOZE_DURATION_VALUE, snoozeDurationInMinutes);
        if (mPrefKey != null) {
            result.putString(RESULT_PREF_KEY, mPrefKey);
        }
        getParentFragmentManager().setFragmentResult(REQUEST_KEY, result);
    }

    private class TextChangeListener implements TextWatcher {
        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) {
            updateDialogButtons();
        }

        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {
        }

        @Override
        public void afterTextChanged(Editable editable) {
        }
    }

    private class ImeDoneListener implements TextView.OnEditorActionListener {
        @Override
        public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                String text = mBinding.editMinutes.getText() != null ? mBinding.editMinutes.getText().toString() : "";
                if (!isInvalidInput(text)) {
                    setAlarmSnoozeDurationInMinutes();
                    dismiss();
                } else if (mInput != null) {
                    mInput.hideSoftInputFromWindow(v.getWindowToken(), 0);
                }
                return true;
            }
            return false;
        }
    }
}
