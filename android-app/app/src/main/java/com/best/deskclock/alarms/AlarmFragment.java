/*
 * Copyright (C) 2007 The Android Open Source Project
 * modified
 * SPDX-License-Identifier: Apache-2.0 AND GPL-3.0-only
 */

package com.best.deskclock.alarms;

import static android.media.AudioManager.STREAM_ALARM;
import static android.view.View.GONE;
import static android.view.View.VISIBLE;
import static com.best.deskclock.settings.PreferencesDefaultValues.DEFAULT_ALARM_BACKGROUND_IMAGE;
import static com.best.deskclock.settings.PreferencesDefaultValues.SPINNER_TIME_PICKER_STYLE;
import static com.best.deskclock.uidata.UiDataModel.Tab.ALARMS;

import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.view.HapticFeedbackConstantsCompat;
import androidx.fragment.app.Fragment;
import androidx.loader.app.LoaderManager;
import androidx.loader.content.Loader;

import com.best.deskclock.DeskClock;
import com.best.deskclock.R;
import com.best.deskclock.base.AppExecutors;
import com.best.deskclock.base.DeskClockFragment;
import com.best.deskclock.data.SettingsDAO;
import com.best.deskclock.data.Weekdays;
import com.best.deskclock.databinding.AlarmFragmentBinding;
import com.best.deskclock.dialogfragment.AlarmVolumeDialogFragment;
import com.best.deskclock.dialogfragment.MaterialTimePickerDialogFragment;
import com.best.deskclock.dialogfragment.SpinnerTimePickerDialogFragment;
import com.best.deskclock.events.Events;
import com.best.deskclock.provider.Alarm;
import com.best.deskclock.provider.AlarmInstance;
import com.best.deskclock.uicomponents.CustomDialog;
import com.best.deskclock.uicomponents.SleepScheduleDialView;
import com.best.deskclock.uicomponents.toast.ToastManager;
import com.best.deskclock.uidata.UiConfig;
import com.best.deskclock.utils.AlarmUtils;
import com.best.deskclock.utils.CategoryUtils;
import com.best.deskclock.utils.RingtoneUtils;
import com.best.deskclock.utils.SdkUtils;
import com.best.deskclock.utils.ThemeUtils;
import com.best.deskclock.utils.Utils;
import com.google.android.material.timepicker.MaterialTimePicker;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 * Main screen showing a single circular sleep schedule with its on/off switch, repeat weekdays,
 * optional specific date, and wake-up alarm options.
 */
public final class AlarmFragment extends DeskClockFragment
    implements LoaderManager.LoaderCallbacks<Cursor>, ScrollHandler {

    // Kept for external intent compatibility (AlarmNotifications / HandleApiCalls)
    public static final String ALARM_CREATE_NEW_INTENT_EXTRA = "deskclock.create.new";
    public static final String SCROLL_TO_ALARM_INTENT_EXTRA = "deskclock.scroll.to.alarm";

    private static final String TAG_TIME_PICKER = "single_schedule_time_picker";
    private static final String KEY_EDITING_BEDTIME = "editing_bedtime";
    private static final Weekdays EVERY_DAY = Weekdays.fromBits(0x7F);

    private AlarmFragmentBinding mBinding;
    private AlarmUpdateHandler mAlarmUpdateHandler;
    private Loader<Cursor> mCursorLoader;

    @Nullable
    private Alarm mSchedule;
    @Nullable
    private AlarmInstance mCurrentInstance;
    @Nullable
    private AlertDialog mSkipConfirmDialog;

    private boolean mCreatingDefaultSchedule = false;
    private boolean mIsDraggingDial = false;
    private boolean mDialDirty = false;
    private boolean mEditingBedtime = false;

    private Typeface mAlarmFont;
    private boolean mIs24HourFormat;
    private boolean mIsLowAlarmVolumeWarningEnabled;
    private String mMaterialTimePickerStyle;

    private final Handler mVolumeHandler = new Handler(Looper.getMainLooper());
    private final Runnable mVolumeRunnable = this::updateHeaderState;

    private final BroadcastReceiver mVolumeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (RingtoneUtils.VOLUME_CHANGED_ACTION.equals(intent.getAction())) {
                mVolumeHandler.removeCallbacks(mVolumeRunnable);
                mVolumeHandler.postDelayed(mVolumeRunnable, 50);
            }
        }
    };

    private final Runnable mNextAlarmUpdater = new Runnable() {
        @Override
        public void run() {
            if (!isAdded() || mBinding == null || mSchedule == null || !mSchedule.enabled) {
                return;
            }
            bindScheduleStatus();
        }
    };

    private final Runnable mMidnightUpdater = () -> {
        if (isAdded() && mBinding != null && mSchedule != null) {
            bindScheduleStatus();
        }
    };

    public AlarmFragment() {
        super(ALARMS);
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            mEditingBedtime = savedInstanceState.getBoolean(KEY_EDITING_BEDTIME, false);
        }
        refreshSettings();
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        mBinding = AlarmFragmentBinding.inflate(inflater, container, false);

        mAlarmUpdateHandler = new AlarmUpdateHandler(
            requireContext(), getPrefs(), getGeneralTypeface(), this, mBinding.getRoot(), isVibrationsEnabled());

        getUiDataModel().addMidnightCallback(mMidnightUpdater, 100);

        return mBinding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        ThemeUtils.applyFontToTextViews(mBinding.getRoot(), getGeneralTypeface());

        mBinding.alarmVolumeWarningBanner.volumeWarningText.setTypeface(getGeneralBoldTypeface());
        mBinding.alarmVolumeWarningBanner.volumeWarningButton.setTypeface(getGeneralBoldTypeface());
        mBinding.alarmVolumeWarningBanner.volumeWarningButton.setOnClickListener(v -> {
            AudioManager audioManager = requireContext().getApplicationContext().getSystemService(AudioManager.class);
            if (audioManager != null) {
                int maxVol = audioManager.getStreamMaxVolume(STREAM_ALARM);
                int targetVol = Math.max(1, Math.round(maxVol * 0.7f));
                audioManager.setStreamVolume(STREAM_ALARM, targetVol, AudioManager.FLAG_SHOW_UI);
            }
            updateHeaderState();
        });

        mBinding.nextAlarmBannerText.setTypeface(getGeneralBoldTypeface());
        mBinding.snoozeActiveText.setTypeface(getGeneralBoldTypeface());
        mBinding.scheduleTitleText.setTypeface(getGeneralBoldTypeface());
        mBinding.sleepDurationText.setTypeface(getGeneralBoldTypeface());
        mBinding.preemptiveDismissButton.setTypeface(getGeneralBoldTypeface());
        mBinding.preemptiveDismissButton.setBackground(
            ThemeUtils.pillRippleDrawable(requireContext(), getDisplayMetrics(), Color.TRANSPARENT));

        applyCardBackgrounds();
        setupDialListeners();
        setupSwitchListener();
        setupOptionRowListeners();
        setupFragmentResultListeners();

        mCursorLoader = LoaderManager.getInstance(this).initLoader(0, null, this);
    }

    @Override
    public void onStart() {
        super.onStart();
        IntentFilter filter = new IntentFilter(RingtoneUtils.VOLUME_CHANGED_ACTION);
        if (SdkUtils.isAtLeastAndroid13()) {
            requireContext().registerReceiver(mVolumeReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            requireContext().registerReceiver(mVolumeReceiver, filter);
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshSettings();
        applyCardBackgrounds();

        if (mSchedule != null) {
            bindSchedule();
        }

        restoreMaterialTimePickerListener();
        handleMissedAlarmIntentIfPresent();
        updateHeaderState();
    }

    @Override
    public void onPause() {
        super.onPause();
        mAlarmUpdateHandler.hideUndoBar();
    }

    @Override
    public void onStop() {
        super.onStop();
        requireContext().unregisterReceiver(mVolumeReceiver);
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(KEY_EDITING_BEDTIME, mEditingBedtime);
    }

    @Override
    public void onDestroyView() {
        getUiDataModel().removePeriodicCallback(mMidnightUpdater);
        mVolumeHandler.removeCallbacks(mVolumeRunnable);
        if (mSkipConfirmDialog != null && mSkipConfirmDialog.isShowing()) {
            mSkipConfirmDialog.dismiss();
            mSkipConfirmDialog = null;
        }
        if (mBinding != null) {
            mBinding.scheduleStatusText.removeCallbacks(mNextAlarmUpdater);
        }
        mAlarmUpdateHandler = null;
        mBinding = null;
        super.onDestroyView();
    }

    @Override
    public void onDestroy() {
        ToastManager.cancelToast();
        super.onDestroy();
    }

    // ---- FAB: hidden in single-schedule mode ----

    @Override
    public void onFabClick() {
        // No FAB in single-schedule mode.
    }

    @Override
    public void onUpdateFab(@NonNull ImageView fab) {
        fab.setVisibility(GONE);
    }

    @Override
    public void onUpdateFabButtons(@NonNull ImageView left, @NonNull ImageView right) {
        left.setVisibility(GONE);
        right.setVisibility(GONE);
    }

    // ---- Compatibility hooks kept for DeskClock / AlarmTimeClickHandler ----

    public void hideSideButtonsOnlyAnimated() {
        // No side buttons in single-schedule mode.
    }

    @Override
    public void setSmoothScrollStableId(long stableId) {
        // Single screen; no scrolling list.
    }

    public void removeItem(@NonNull AlarmItemHolder itemHolder) {
        // Unused in single-schedule mode.
    }

    public void setPendingAlarmToEdit(@NonNull Alarm newAlarm) {
        // Unused in single-schedule mode.
    }

    // ---- CursorLoader: keep exactly one schedule in the database ----

    @NonNull
    @Override
    public Loader<Cursor> onCreateLoader(int id, @Nullable Bundle args) {
        return Alarm.getAlarmsCursorLoader(requireContext(), "", true, false, false, CategoryUtils.DEFAULT_CATEGORY_ID);
    }

    @Override
    public void onLoadFinished(@NonNull Loader<Cursor> cursorLoader, @NonNull Cursor data) {
        if (mBinding == null || !isAdded()) {
            return;
        }

        if (data.getCount() == 0) {
            if (!mCreatingDefaultSchedule) {
                mCreatingDefaultSchedule = true;
                Alarm defaultSchedule = buildDefaultSchedule();
                mAlarmUpdateHandler.asyncAddAlarm(defaultSchedule, false, saved -> mCreatingDefaultSchedule = false);
            }
            return;
        }

        Alarm primary = null;
        AlarmInstance primaryInstance = null;
        List<Alarm> extras = new ArrayList<>();

        for (data.moveToFirst(); !data.isAfterLast(); data.moveToNext()) {
            Alarm alarm = new Alarm(data);
            AlarmInstance instance = data.isNull(Alarm.INSTANCE_ID_INDEX) ? null : new AlarmInstance(data, true);

            if (primary == null) {
                primary = alarm;
                primaryInstance = instance;
            } else if (!primary.enabled && alarm.enabled) {
                extras.add(primary);
                primary = alarm;
                primaryInstance = instance;
            } else {
                extras.add(alarm);
            }
        }

        // Clean up any leftover schedules from earlier multi-alarm builds so only one alarm exists.
        if (!extras.isEmpty()) {
            final Context appContext = requireContext().getApplicationContext();
            final ContentResolver cr = appContext.getContentResolver();
            AppExecutors.getDiskIO().execute(() -> {
                for (Alarm extra : extras) {
                    AlarmStateManager.deleteAllInstances(appContext, getPrefs(), extra.id);
                    Alarm.deleteAlarm(cr, extra.id);
                }
            });
        }

        if (primary != null && !mIsDraggingDial) {
            // Keep the single schedule repeating every day so dismissing never turns it off.
            if (!EVERY_DAY.equals(primary.daysOfWeek)) {
                primary.daysOfWeek = EVERY_DAY;
                Calendar now = Calendar.getInstance(primary.getTimeZone());
                primary.year = now.get(Calendar.YEAR);
                primary.month = now.get(Calendar.MONTH);
                primary.day = now.get(Calendar.DAY_OF_MONTH);
                mAlarmUpdateHandler.asyncUpdateAlarm(primary, false, !primary.enabled);
            }
            mSchedule = primary;
            mCurrentInstance = primaryInstance;
            bindSchedule();
        }
    }

    @Override
    public void onLoaderReset(@NonNull Loader<Cursor> cursorLoader) {
    }

    // ---- UI Binding ----

    private void refreshSettings() {
        mIs24HourFormat = getDataModel().is24HourFormat();
        mAlarmFont = ThemeUtils.loadFont(SettingsDAO.getAlarmFont(getPrefs()));
        mIsLowAlarmVolumeWarningEnabled = SettingsDAO.isLowAlarmVolumeWarningDisplayed(getPrefs());
        mMaterialTimePickerStyle = SettingsDAO.getMaterialTimePickerStyle(getPrefs());
    }

    private void applyCardBackgrounds() {
        UiConfig.CardStyle card = getCardStyleConfig();
        mBinding.snoozeActiveCard.setBackground(ThemeUtils.cardBackground(
            requireContext(), getDisplayMetrics(),
            card.isBackgroundDisplayed(), card.isBorderDisplayed(), card.isAmoledDarkMode()));

        mBinding.scheduleToggleCard.setBackground(ThemeUtils.cardBackground(
            requireContext(), getDisplayMetrics(),
            card.isBackgroundDisplayed(), card.isBorderDisplayed(), card.isAmoledDarkMode()));

        mBinding.alarmOptionsLayout.setBackground(ThemeUtils.cardBackground(
            requireContext(), getDisplayMetrics(),
            card.isBackgroundDisplayed(), card.isBorderDisplayed(), card.isAmoledDarkMode()));
    }

    private void setupDialListeners() {
        mBinding.sleepScheduleDial.setOnSleepScheduleChangeListener(new SleepScheduleDialView.OnSleepScheduleChangeListener() {
            @Override
            public void onScheduleChanged(int bedtimeHour, int bedtimeMinute, int wakeHour, int wakeMinute) {
                if (mSchedule == null) {
                    return;
                }
                mSchedule.bedtimeHour = bedtimeHour;
                mSchedule.bedtimeMinutes = bedtimeMinute;
                mSchedule.hour = wakeHour;
                mSchedule.minutes = wakeMinute;
                mDialDirty = true;

                updateSleepDurationText();
                bindScheduleStatus();
            }

            @Override
            public void onDragStateChanged(boolean dragging) {
                mIsDraggingDial = dragging;
                if (!dragging && mDialDirty && mSchedule != null) {
                    mDialDirty = false;
                    mSchedule.fixDateIfPast();
                    persistSchedule(mSchedule.enabled, !mSchedule.enabled);
                }
            }

            @Override
            public void onBedtimeTextClicked() {
                if (mSchedule == null) {
                    return;
                }
                mEditingBedtime = true;
                openTimePicker(mSchedule.bedtimeHour, mSchedule.bedtimeMinutes);
            }

            @Override
            public void onWakeTextClicked() {
                if (mSchedule == null) {
                    return;
                }
                mEditingBedtime = false;
                openTimePicker(mSchedule.hour, mSchedule.minutes);
            }
        });
    }

    private void setupSwitchListener() {
        mBinding.scheduleToggleCard.setOnClickListener(v -> mBinding.onOffButton.toggle());

        mBinding.onOffButton.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (mSchedule == null || mSchedule.enabled == isChecked) {
                return;
            }
            Utils.performHapticFeedback(buttonView, isVibrationsEnabled(), HapticFeedbackConstantsCompat.VIRTUAL_KEY);
            mSchedule.enabled = isChecked;
            mSchedule.fixDateIfPast();
            AlarmVisualCache.invalidate(mSchedule.id);
            Events.sendAlarmEvent(isChecked ? R.string.action_enable : R.string.action_disable, R.string.label_deskclock);
            bindScheduleStatus();
            bindDialAlpha();
            persistSchedule(isChecked, false);
        });
    }

    private void setupOptionRowListeners() {
        mBinding.alarmOptionsLayout.setOnClickListener(v -> {
            if (mSchedule == null) {
                return;
            }
            AlarmEditBottomSheetFragment sheet = AlarmEditBottomSheetFragment.newInstance(mSchedule, mSchedule.id, false);
            AlarmEditBottomSheetFragment.show(getParentFragmentManager(), sheet);
        });

        mBinding.dismissSnoozeButton.setOnClickListener(v -> {
            Utils.performHapticFeedback(v, isVibrationsEnabled(), HapticFeedbackConstantsCompat.VIRTUAL_KEY);
            dismissCurrentInstance();
        });

        mBinding.preemptiveDismissButton.setOnClickListener(v -> {
            if (mSchedule == null || mCurrentInstance == null) {
                return;
            }
            Utils.performHapticFeedback(v, isVibrationsEnabled(), HapticFeedbackConstantsCompat.VIRTUAL_KEY);
            showSkipNextWakeupConfirmDialog();
        });
    }

    private void showSkipNextWakeupConfirmDialog() {
        if (mSchedule == null || mCurrentInstance == null || !isAdded()) {
            return;
        }
        if (mSkipConfirmDialog != null && mSkipConfirmDialog.isShowing()) {
            mSkipConfirmDialog.dismiss();
        }

        String formattedTime = AlarmUtils.getFormattedTime(requireContext(), mCurrentInstance.getAlarmTime());
        mSkipConfirmDialog = CustomDialog.create(
            requireContext(),
            null,
            AppCompatResources.getDrawable(requireContext(), R.drawable.ic_alarm_off),
            getString(R.string.skip_next_wakeup),
            getString(R.string.skip_next_wakeup_confirm_message, formattedTime),
            null,
            getString(R.string.skip_next_wakeup_action),
            (d, w) -> dismissCurrentInstance(),
            getString(android.R.string.cancel),
            null,
            null,
            null,
            null,
            CustomDialog.SoftInputMode.NONE
        );
        mSkipConfirmDialog.show();
    }

    private void dismissCurrentInstance() {
        if (mSchedule == null || mCurrentInstance == null || !isAdded()) {
            return;
        }
        Intent dismissIntent = AlarmStateManager.createStateChangeIntent(
            requireContext(), mCurrentInstance,
            AlarmStateManager.ALARM_DISMISS_TAG,
            AlarmInstance.PREDISMISSED_STATE,
            SettingsDAO.getGlobalIntentId(getPrefs())
        );
        requireContext().sendBroadcast(dismissIntent);
    }

    private void setupFragmentResultListeners() {
        getChildFragmentManager().setFragmentResultListener(MaterialTimePickerDialogFragment.REQUEST_KEY, this,
            (requestKey, bundle) -> {
                int hour = bundle.getInt(MaterialTimePickerDialogFragment.BUNDLE_KEY_HOURS);
                int minute = bundle.getInt(MaterialTimePickerDialogFragment.BUNDLE_KEY_MINUTES);
                applyPickedTime(hour, minute);
            });

        getChildFragmentManager().setFragmentResultListener(SpinnerTimePickerDialogFragment.REQUEST_KEY, this,
            (requestKey, bundle) -> {
                int hour = bundle.getInt(SpinnerTimePickerDialogFragment.BUNDLE_KEY_HOURS);
                int minute = bundle.getInt(SpinnerTimePickerDialogFragment.BUNDLE_KEY_MINUTES);
                applyPickedTime(hour, minute);
            });
    }

    private void bindSchedule() {
        if (mBinding == null || mSchedule == null) {
            return;
        }

        mBinding.sleepScheduleDial.setHapticsEnabled(isVibrationsEnabled());
        mBinding.sleepScheduleDial.setTypeface(mAlarmFont != null ? mAlarmFont : getGeneralTypeface());
        mBinding.sleepScheduleDial.setSchedule(
            mSchedule.bedtimeHour, mSchedule.bedtimeMinutes, mSchedule.hour, mSchedule.minutes);
        updateSleepDurationText();
        bindDialAlpha();

        if (RingtoneUtils.RINGTONE_SILENT.equals(mSchedule.alert)) {
            mBinding.onOffButton.setThumbIconResource(R.drawable.ic_ringtone_silent_filled);
        } else {
            mBinding.onOffButton.setThumbIconResource(R.drawable.alarm_switch_thumb_icon);
        }
        mBinding.onOffButton.setChecked(mSchedule.enabled);

        bindScheduleStatus();
        bindPreemptiveDismiss();
        bindAlarmOptionsSummary();
        updateHeaderState();
    }

    private void updateSleepDurationText() {
        if (mBinding == null || mSchedule == null) {
            return;
        }
        mBinding.sleepDurationText.setText(
            SleepScheduleDialView.formatSleepDuration(requireContext(), mSchedule.getSleepDurationMinutes()));
    }

    private void bindDialAlpha() {
        if (mBinding == null || mSchedule == null) {
            return;
        }
        float alpha = mSchedule.enabled ? 1f : 0.65f;
        mBinding.sleepScheduleDial.setAlpha(alpha);
        mBinding.sleepDurationText.setAlpha(alpha);
    }

    private void bindScheduleStatus() {
        if (mBinding == null || mSchedule == null) {
            return;
        }

        mBinding.scheduleStatusText.removeCallbacks(mNextAlarmUpdater);

        if (!mSchedule.enabled) {
            mBinding.scheduleStatusText.setText(R.string.label_off);
            mBinding.nextAlarmBannerText.setVisibility(GONE);
            mBinding.snoozeActiveCard.setVisibility(GONE);
            updateHeaderState();
            return;
        }

        Calendar now = Calendar.getInstance(mSchedule.getTimeZone());
        boolean isSnoozed = mCurrentInstance != null && mSchedule.instanceState == AlarmInstance.SNOOZE_STATE;
        Calendar nextCal = (mCurrentInstance != null && !mIsDraggingDial && mCurrentInstance.getAlarmTime().after(now))
            ? mCurrentInstance.getAlarmTime()
            : mSchedule.getNextAlarmTime(now);
        long remainingMillis = Math.max(0L, nextCal.getTimeInMillis() - Utils.currentTimeMillis());

        Context localizedContext = Utils.getLocalizedContext(
            requireContext().getApplicationContext(), SettingsDAO.getLanguageCode(getPrefs()));
        String remainingText = AlarmUtils.formatTimeRemainingUntilNextAlarm(localizedContext, remainingMillis);
        mBinding.nextAlarmBannerText.setText(getString(R.string.alarm_in_countdown, remainingText));
        mBinding.nextAlarmBannerText.setVisibility(VISIBLE);

        if (isSnoozed) {
            mBinding.snoozeActiveText.setText(getString(R.string.alarm_alert_snooze_until,
                AlarmUtils.getFormattedTime(requireContext(), mCurrentInstance.getAlarmTime())));
            mBinding.snoozeActiveCard.setVisibility(VISIBLE);
        } else {
            mBinding.snoozeActiveCard.setVisibility(GONE);
        }

        mBinding.scheduleStatusText.setText(R.string.every_day);

        updateHeaderState();

        long delay = 60_000 - (Utils.currentTimeMillis() % 60_000) + 50;
        mBinding.scheduleStatusText.postDelayed(mNextAlarmUpdater, delay);
    }

    private void bindPreemptiveDismiss() {
        if (mBinding == null || mSchedule == null) {
            return;
        }
        boolean isSnoozed = mCurrentInstance != null && mSchedule.instanceState == AlarmInstance.SNOOZE_STATE;
        boolean canDismiss = mSchedule.enabled
            && !isSnoozed
            && mCurrentInstance != null
            && mSchedule.canPreemptivelyDismiss(SettingsDAO.isDismissButtonDisplayedWhenAlarmEnabled(getPrefs()));
        mBinding.preemptiveDismissButton.setText(R.string.skip_next_wakeup);
        mBinding.preemptiveDismissButton.setVisibility(canDismiss ? VISIBLE : GONE);
    }

    private void bindAlarmOptionsSummary() {
        if (mBinding == null || mSchedule == null) {
            return;
        }
        String ringtoneTitle = getDataModel().getRingtoneTitle(mSchedule.alert);
        mBinding.alarmOptionsSummary.setText(ringtoneTitle);
    }

    private void updateHeaderState() {
        if (mBinding == null || !isAdded()) {
            return;
        }

        boolean isEnabled = mSchedule != null && mSchedule.enabled;
        boolean showVolumeBanner = isEnabled && mIsLowAlarmVolumeWarningEnabled
            && RingtoneUtils.isAlarmStreamLow(requireContext())
            && !isAlarmVolumeDialogShowing();
        boolean showCountdownBanner = isEnabled && mBinding.nextAlarmBannerText.getVisibility() == VISIBLE;

        mBinding.alarmVolumeWarningBanner.volumeWarningBanner.setVisibility(showVolumeBanner ? VISIBLE : GONE);
        mBinding.alarmHeader.setVisibility((showVolumeBanner || showCountdownBanner) ? VISIBLE : GONE);
    }

    private boolean isAlarmVolumeDialogShowing() {
        Fragment bottomSheet = getParentFragmentManager().findFragmentByTag(AlarmEditBottomSheetFragment.TAG);
        if (bottomSheet == null || !bottomSheet.isAdded()) {
            return false;
        }
        Fragment volumeDialog = bottomSheet.getChildFragmentManager().findFragmentByTag(AlarmVolumeDialogFragment.TAG);
        return volumeDialog != null && volumeDialog.isAdded();
    }

    // ---- Time & Date Picker Handlers ----

    private void openTimePicker(int hour, int minute) {
        Events.sendAlarmEvent(R.string.action_set_time, R.string.label_deskclock);
        if (SPINNER_TIME_PICKER_STYLE.equals(mMaterialTimePickerStyle)) {
            SpinnerTimePickerDialogFragment fragment = SpinnerTimePickerDialogFragment.newInstance(hour, minute);
            SpinnerTimePickerDialogFragment.show(getChildFragmentManager(), fragment);
        } else {
            MaterialTimePickerDialogFragment.show(
                requireContext(),
                getChildFragmentManager(),
                TAG_TIME_PICKER,
                hour,
                minute,
                mMaterialTimePickerStyle,
                mAlarmFont,
                getGeneralTypeface()
            );
        }
    }

    private void applyPickedTime(int hour, int minute) {
        if (mSchedule == null) {
            return;
        }
        if (mEditingBedtime) {
            mSchedule.bedtimeHour = hour;
            mSchedule.bedtimeMinutes = minute;
            mBinding.sleepScheduleDial.setSchedule(
                mSchedule.bedtimeHour, mSchedule.bedtimeMinutes, mSchedule.hour, mSchedule.minutes);
            updateSleepDurationText();
            persistSchedule(false, true);
        } else {
            mSchedule.hour = hour;
            mSchedule.minutes = minute;
            mSchedule.fixDateIfPast();
            mBinding.sleepScheduleDial.setSchedule(
                mSchedule.bedtimeHour, mSchedule.bedtimeMinutes, mSchedule.hour, mSchedule.minutes);
            updateSleepDurationText();
            bindScheduleStatus();
            persistSchedule(mSchedule.enabled, false);
        }
    }

    private void restoreMaterialTimePickerListener() {
        Fragment fragment = getChildFragmentManager().findFragmentByTag(TAG_TIME_PICKER);
        if (fragment instanceof MaterialTimePicker picker) {
            picker.clearOnPositiveButtonClickListeners();
            picker.addOnPositiveButtonClickListener(dialog -> {
                Bundle result = new Bundle();
                result.putInt(MaterialTimePickerDialogFragment.BUNDLE_KEY_HOURS, picker.getHour());
                result.putInt(MaterialTimePickerDialogFragment.BUNDLE_KEY_MINUTES, picker.getMinute());
                getChildFragmentManager().setFragmentResult(MaterialTimePickerDialogFragment.REQUEST_KEY, result);
            });
        }
    }

    private void persistSchedule(boolean popToast, boolean minorUpdate) {
        if (mSchedule == null || mAlarmUpdateHandler == null) {
            return;
        }
        if (!minorUpdate) {
            mCurrentInstance = null;
        }
        AlarmVisualCache.invalidate(mSchedule.id);
        mAlarmUpdateHandler.asyncUpdateAlarm(mSchedule, popToast, minorUpdate);
        bindScheduleStatus();
        updateHeaderState();
    }

    @NonNull
    private Alarm buildDefaultSchedule() {
        Alarm alarm = new Alarm();
        AudioManager audioManager = requireContext().getApplicationContext().getSystemService(AudioManager.class);

        alarm.hour = 7;
        alarm.minutes = 0;
        alarm.bedtimeHour = 23;
        alarm.bedtimeMinutes = 0;
        alarm.daysOfWeek = EVERY_DAY;
        alarm.enabled = false;
        alarm.syncByLabel = false;
        alarm.vibrate = SettingsDAO.areAlarmVibrationsEnabledByDefault(getPrefs());
        alarm.vibrationPattern = SettingsDAO.getVibrationPattern(getPrefs());
        alarm.flash = SettingsDAO.shouldTurnOnBackFlashForTriggeredAlarm(getPrefs());
        alarm.deleteAfterUse = false;
        alarm.autoSilenceDuration = SettingsDAO.getAlarmTimeout(getPrefs());
        alarm.snoozeDuration = SettingsDAO.getSnoozeLength(getPrefs());
        alarm.missedAlarmRepeatLimit = SettingsDAO.getMissedAlarmRepeatLimit(getPrefs());
        alarm.crescendoDuration = SettingsDAO.getAlarmVolumeCrescendoDuration(getPrefs());
        alarm.alarmVolume = audioManager != null ? audioManager.getStreamVolume(STREAM_ALARM) : 5;
        alarm.backgroundImage = DEFAULT_ALARM_BACKGROUND_IMAGE;
        alarm.blurIntensity = SettingsDAO.getAlarmBlurIntensity(getPrefs());
        alarm.mathHardnessLevel = SettingsDAO.getAlarmMathHardnessLevel(getPrefs());
        alarm.lock = false;
        alarm.timeZone = "";
        alarm.categoryIds = new long[]{CategoryUtils.DEFAULT_CATEGORY_ID};
        alarm.taskName = "";
        alarm.taskUrl = "";
        alarm.disableDND = SettingsDAO.shouldDisableDNDForTriggeredAlarm(getPrefs());

        return alarm;
    }

    private void handleMissedAlarmIntentIfPresent() {
        Intent intent = requireActivity().getIntent();
        if (intent == null) {
            return;
        }
        if (intent.hasExtra(ALARM_CREATE_NEW_INTENT_EXTRA)) {
            intent.removeExtra(ALARM_CREATE_NEW_INTENT_EXTRA);
        }
        if (intent.hasExtra(AlarmNotifications.EXTRA_MISSED_ALARM_NOTIFICATION)) {
            if (intent.getBooleanExtra(AlarmNotifications.EXTRA_MISSED_ALARM_NOTIFICATION, false)) {
                int notificationId = intent.getIntExtra(AlarmNotifications.EXTRA_NOTIFICATION_ID, -1);
                long instanceId = intent.getLongExtra(AlarmNotifications.EXTRA_MISSED_ALARM_INSTANCE_ID, -1);

                if (notificationId != -1) {
                    NotificationManagerCompat.from(requireContext()).cancel(notificationId);
                }
                AlarmNotifications.updateMissedAlarmGroupNotification(requireContext(), notificationId, null);

                if (instanceId != -1) {
                    Context appContext = requireContext().getApplicationContext();
                    ContentResolver cr = appContext.getContentResolver();
                    AppExecutors.getDiskIO().execute(() -> {
                        AlarmInstance instance = AlarmInstance.getInstance(cr, instanceId);
                        if (instance != null) {
                            AlarmStateManager.deleteInstanceAndUpdateParent(appContext, getPrefs(), instance, false);
                        }
                    });
                }

                intent.removeExtra(AlarmNotifications.EXTRA_MISSED_ALARM_NOTIFICATION);
                intent.removeExtra(AlarmNotifications.EXTRA_NOTIFICATION_ID);
                intent.removeExtra(AlarmNotifications.EXTRA_MISSED_ALARM_INSTANCE_ID);
            }
        }
        if (intent.hasExtra(SCROLL_TO_ALARM_INTENT_EXTRA)) {
            intent.removeExtra(SCROLL_TO_ALARM_INTENT_EXTRA);
        }
    }
}
