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
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.view.HapticFeedbackConstantsCompat;
import androidx.core.widget.TextViewCompat;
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
import com.best.deskclock.dialogfragment.DatePickerDialogFragment;
import com.best.deskclock.dialogfragment.MaterialTimePickerDialogFragment;
import com.best.deskclock.dialogfragment.SpinnerDatePickerDialogFragment;
import com.best.deskclock.dialogfragment.SpinnerTimePickerDialogFragment;
import com.best.deskclock.events.Events;
import com.best.deskclock.provider.Alarm;
import com.best.deskclock.provider.AlarmInstance;
import com.best.deskclock.uicomponents.CustomTooltip;
import com.best.deskclock.uicomponents.SleepScheduleDialView;
import com.best.deskclock.uicomponents.toast.ToastManager;
import com.best.deskclock.uidata.UiConfig;
import com.best.deskclock.utils.AlarmUtils;
import com.best.deskclock.utils.CategoryUtils;
import com.best.deskclock.utils.FormattedTextUtils;
import com.best.deskclock.utils.RingtoneUtils;
import com.best.deskclock.utils.SdkUtils;
import com.best.deskclock.utils.ThemeUtils;
import com.best.deskclock.utils.Utils;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.datepicker.MaterialDatePicker;
import com.google.android.material.timepicker.MaterialTimePicker;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.TimeZone;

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

    private AlarmFragmentBinding mBinding;
    private AlarmUpdateHandler mAlarmUpdateHandler;
    private Loader<Cursor> mCursorLoader;

    @Nullable
    private Alarm mSchedule;
    @Nullable
    private AlarmInstance mCurrentInstance;

    private boolean mCreatingDefaultSchedule = false;
    private boolean mIsDraggingDial = false;
    private boolean mDialDirty = false;
    private boolean mEditingBedtime = false;
    private boolean mBindingDaysProgrammatically = false;

    private Typeface mAlarmFont;
    private boolean mIs24HourFormat;
    private boolean mIsLowAlarmVolumeWarningEnabled;
    private boolean mIsTimeRemainingUntilNextAlarmDisplayed;
    private String mMaterialTimePickerStyle;
    private String mMaterialDatePickerStyle;
    private int mFirstDayOfWeek;
    private Weekdays.Order mWeekdayOrder;

    private long mNextAlarmTimeInMillis = -1;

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
            if (!isAdded() || mBinding == null || mNextAlarmTimeInMillis <= 0) {
                return;
            }

            long remainingMillis = mNextAlarmTimeInMillis - Utils.currentTimeMillis();
            if (remainingMillis > 0) {
                Context localizedContext = Utils.getLocalizedContext(
                    requireContext().getApplicationContext(), SettingsDAO.getLanguageCode(getPrefs()));
                mBinding.timeRemainingUntilNextAlarmText.setText(
                    AlarmUtils.formatTimeRemainingUntilNextAlarm(localizedContext, mNextAlarmTimeInMillis));
                long delay = 60_000 - (Utils.currentTimeMillis() % 60_000) + 50;
                mBinding.timeRemainingUntilNextAlarmText.postDelayed(this, delay);
            } else {
                updateHeaderState();
            }
        }
    };

    private final Runnable mMidnightUpdater = () -> {
        if (isAdded() && mBinding != null && mSchedule != null) {
            bindScheduleStatus();
            bindSelectedDate();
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

        mBinding.nextAlarmTimeText.setTypeface(getGeneralBoldTypeface());
        mBinding.timeRemainingUntilNextAlarmText.setTypeface(getGeneralBoldTypeface());
        TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
            mBinding.nextAlarmTimeText, 12, 20, 1, TypedValue.COMPLEX_UNIT_SP);
        TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
            mBinding.timeRemainingUntilNextAlarmText, 12, 16, 1, TypedValue.COMPLEX_UNIT_SP);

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
        restoreMaterialDatePickerListener();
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
        if (mBinding != null) {
            mBinding.timeRemainingUntilNextAlarmText.removeCallbacks(mNextAlarmUpdater);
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
        mIsTimeRemainingUntilNextAlarmDisplayed = SettingsDAO.isTimeRemainingUntilNextAlarmDisplayed(getPrefs());
        mMaterialTimePickerStyle = SettingsDAO.getMaterialTimePickerStyle(getPrefs());
        mMaterialDatePickerStyle = SettingsDAO.getMaterialDatePickerStyle(getPrefs());
        mFirstDayOfWeek = SettingsDAO.getFirstDayOfWeek(getPrefs());
        mWeekdayOrder = SettingsDAO.getWeekdayOrder(getPrefs());
    }

    private void applyCardBackgrounds() {
        UiConfig.CardStyle card = getCardStyleConfig();
        mBinding.scheduleToggleCard.setBackground(ThemeUtils.cardBackground(
            requireContext(), getDisplayMetrics(),
            card.isBackgroundDisplayed(), card.isBorderDisplayed(), card.isAmoledDarkMode()));

        ThemeUtils.applyExpressiveBackgroundsToGroup(
            requireContext(), getDisplayMetrics(),
            card.isBackgroundDisplayed(), card.isBorderDisplayed(), card.isAmoledDarkMode(),
            mBinding.scheduleDateLayout,
            mBinding.alarmOptionsLayout
        );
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
        mBinding.scheduleDateLayout.setOnClickListener(v -> {
            if (mSchedule == null) {
                return;
            }
            DatePickerDialogFragment.show(
                getChildFragmentManager(),
                mSchedule,
                mMaterialDatePickerStyle,
                mFirstDayOfWeek,
                getGeneralTypeface(),
                this::applyDate
            );
        });

        mBinding.cancelScheduledDate.setOnClickListener(v -> {
            if (mSchedule == null) {
                return;
            }
            Utils.performHapticFeedback(v, isVibrationsEnabled(), HapticFeedbackConstantsCompat.VIRTUAL_KEY);
            Calendar now = Calendar.getInstance(mSchedule.getTimeZone());
            mSchedule.year = now.get(Calendar.YEAR);
            mSchedule.month = now.get(Calendar.MONTH);
            mSchedule.day = now.get(Calendar.DAY_OF_MONTH);
            bindSelectedDate();
            bindScheduleStatus();
            persistSchedule(mSchedule.enabled, false);
        });

        mBinding.alarmOptionsLayout.setOnClickListener(v -> {
            if (mSchedule == null) {
                return;
            }
            AlarmEditBottomSheetFragment sheet = AlarmEditBottomSheetFragment.newInstance(mSchedule, mSchedule.id, false);
            AlarmEditBottomSheetFragment.show(getParentFragmentManager(), sheet);
        });

        mBinding.preemptiveDismissButton.setOnClickListener(v -> {
            if (mSchedule == null || mCurrentInstance == null) {
                return;
            }
            Utils.performHapticFeedback(v, isVibrationsEnabled(), HapticFeedbackConstantsCompat.VIRTUAL_KEY);
            Intent dismissIntent = AlarmStateManager.createStateChangeIntent(
                requireContext(), mCurrentInstance,
                AlarmStateManager.ALARM_DISMISS_TAG,
                AlarmInstance.PREDISMISSED_STATE,
                SettingsDAO.getGlobalIntentId(getPrefs())
            );
            requireContext().sendBroadcast(dismissIntent);
        });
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

        getChildFragmentManager().setFragmentResultListener(SpinnerDatePickerDialogFragment.REQUEST_KEY, this,
            (requestKey, bundle) -> {
                int year = bundle.getInt(SpinnerDatePickerDialogFragment.BUNDLE_KEY_YEAR);
                int month = bundle.getInt(SpinnerDatePickerDialogFragment.BUNDLE_KEY_MONTH);
                int day = bundle.getInt(SpinnerDatePickerDialogFragment.BUNDLE_KEY_DAY);
                applyDate(year, month, day);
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
        bindDaysOfWeekButtons();
        bindSelectedDate();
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

        if (!mSchedule.enabled) {
            mBinding.scheduleStatusText.setText(R.string.label_off);
            return;
        }

        if (mCurrentInstance != null && mSchedule.instanceState == AlarmInstance.SNOOZE_STATE) {
            mBinding.scheduleStatusText.setText(getString(R.string.alarm_alert_snooze_until,
                AlarmUtils.getFormattedTime(requireContext(), mCurrentInstance.getAlarmTime())));
            return;
        }

        if (mSchedule.daysOfWeek.isRepeating()) {
            mBinding.scheduleStatusText.setText(
                mSchedule.daysOfWeek.toString(requireContext(), mWeekdayOrder));
        } else if (mSchedule.isSpecifiedDate() && !mSchedule.isDateInThePast()) {
            mBinding.scheduleStatusText.setText(AlarmUtils.formatAlarmDate(requireContext(), mSchedule));
        } else {
            Calendar now = Calendar.getInstance(mSchedule.getTimeZone());
            mBinding.scheduleStatusText.setText(
                mSchedule.isTomorrow(now) ? R.string.alarm_tomorrow : R.string.alarm_today);
        }
    }

    private void bindPreemptiveDismiss() {
        if (mBinding == null || mSchedule == null) {
            return;
        }
        boolean canDismiss = mSchedule.enabled
            && mCurrentInstance != null
            && mSchedule.canPreemptivelyDismiss(SettingsDAO.isDismissButtonDisplayedWhenAlarmEnabled(getPrefs()));
        mBinding.preemptiveDismissButton.setVisibility(canDismiss ? VISIBLE : GONE);
    }

    private void bindDaysOfWeekButtons() {
        if (mBinding == null || mSchedule == null) {
            return;
        }

        mBindingDaysProgrammatically = true;
        LayoutInflater inflater = LayoutInflater.from(requireContext());
        List<Integer> weekdays = mWeekdayOrder.getCalendarDays();

        mBinding.repeatDaysGroup.clearOnButtonCheckedListeners();
        mBinding.repeatDaysGroup.removeAllViews();

        final MaterialButton[] dayButtons = new MaterialButton[7];

        for (int i = 0; i < 7; i++) {
            MaterialButton dayButton = (MaterialButton) inflater.inflate(R.layout.day_button, mBinding.repeatDaysGroup, false);
            int weekday = weekdays.get(i);
            String longWeekday = getUiDataModel().getLongWeekday(weekday);

            dayButton.setId(View.generateViewId());
            dayButton.setTypeface(getGeneralTypeface());
            dayButton.setText(getUiDataModel().getShortWeekday(weekday));
            dayButton.setContentDescription(longWeekday);
            dayButton.setOnLongClickListener(v -> {
                Utils.performHapticFeedback(v, isVibrationsEnabled(), HapticFeedbackConstantsCompat.VIRTUAL_KEY);
                CustomTooltip.showAbove(
                    v, getGeneralTypeface(), getDisplayMetrics(),
                    FormattedTextUtils.capitalizeFirstLetter(longWeekday, getLocale()), false);
                return true;
            });

            mBinding.repeatDaysGroup.addView(dayButton);
            dayButtons[i] = dayButton;

            boolean isChecked = mSchedule.daysOfWeek.isBitOn(weekday);
            if (isChecked) {
                mBinding.repeatDaysGroup.check(dayButton.getId());
            }
            updateDayButtonVisuals(dayButton, isChecked);
        }

        mBindingDaysProgrammatically = false;

        mBinding.repeatDaysGroup.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (mBindingDaysProgrammatically || mSchedule == null) {
                return;
            }
            for (int i = 0; i < dayButtons.length; i++) {
                if (dayButtons[i].getId() == checkedId) {
                    Utils.performHapticFeedback(dayButtons[i], isVibrationsEnabled(), HapticFeedbackConstantsCompat.VIRTUAL_KEY);

                    int weekday = weekdays.get(i);
                    mSchedule.daysOfWeek = mSchedule.daysOfWeek.setBit(weekday, isChecked);
                    updateDayButtonVisuals(dayButtons[i], isChecked);

                    Calendar now = Calendar.getInstance(mSchedule.getTimeZone());
                    mSchedule.year = now.get(Calendar.YEAR);
                    mSchedule.month = now.get(Calendar.MONTH);
                    mSchedule.day = now.get(Calendar.DAY_OF_MONTH);

                    bindSelectedDate();
                    bindScheduleStatus();
                    persistSchedule(mSchedule.enabled, false);
                    break;
                }
            }
        });
    }

    private void updateDayButtonVisuals(@NonNull MaterialButton dayButton, boolean isSelected) {
        int backgroundColor = isSelected
            ? MaterialColors.getColor(requireContext(), com.google.android.material.R.attr.colorTertiary, Color.BLACK)
            : Color.TRANSPARENT;

        ColorStateList strokeColor = ColorStateList.valueOf(MaterialColors.getColor(requireContext(), isSelected
            ? com.google.android.material.R.attr.colorTertiary
            : com.google.android.material.R.attr.colorOnSurfaceVariant, Color.BLACK));

        int textColor = MaterialColors.getColor(requireContext(), isSelected
            ? com.google.android.material.R.attr.colorSurfaceContainerLowest
            : com.google.android.material.R.attr.colorOnSurfaceVariant, Color.BLACK);

        dayButton.setBackgroundTintList(ColorStateList.valueOf(backgroundColor));
        dayButton.setStrokeColor(strokeColor);
        dayButton.setTextColor(textColor);
    }

    private void bindSelectedDate() {
        if (mBinding == null || mSchedule == null) {
            return;
        }
        if (!mSchedule.daysOfWeek.isRepeating() && mSchedule.isSpecifiedDate() && !mSchedule.isDateInThePast()) {
            mBinding.scheduleDateText.setText(AlarmUtils.formatAlarmDate(requireContext(), mSchedule));
            mBinding.cancelScheduledDate.setVisibility(VISIBLE);
        } else {
            mBinding.scheduleDateText.setText(R.string.add_date_title);
            mBinding.cancelScheduledDate.setVisibility(GONE);
        }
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

        mBinding.alarmVolumeWarningBanner.volumeWarningBanner.setVisibility(showVolumeBanner ? VISIBLE : GONE);

        mBinding.timeRemainingUntilNextAlarmText.removeCallbacks(mNextAlarmUpdater);

        boolean showNextAlarm = false;
        if (isEnabled && mIsTimeRemainingUntilNextAlarmDisplayed && mSchedule != null) {
            Calendar nextCal = mCurrentInstance != null
                ? mCurrentInstance.getAlarmTime()
                : mSchedule.getNextAlarmTime(Calendar.getInstance(mSchedule.getTimeZone()));
            if (nextCal.getTimeInMillis() > Utils.currentTimeMillis()) {
                mNextAlarmTimeInMillis = nextCal.getTimeInMillis();
                Context localizedContext = Utils.getLocalizedContext(
                    requireContext().getApplicationContext(), SettingsDAO.getLanguageCode(getPrefs()));
                mBinding.nextAlarmTimeText.setText(AlarmUtils.getFormattedTime(localizedContext, nextCal));
                mBinding.timeRemainingUntilNextAlarmText.setText(
                    AlarmUtils.formatTimeRemainingUntilNextAlarm(localizedContext, mNextAlarmTimeInMillis));
                long delay = 60_000 - (Utils.currentTimeMillis() % 60_000) + 50;
                mBinding.timeRemainingUntilNextAlarmText.postDelayed(mNextAlarmUpdater, delay);
                showNextAlarm = true;
            }
        }

        mBinding.nextAlarmTimeLayout.setVisibility(showNextAlarm ? VISIBLE : GONE);
        mBinding.alarmHeader.setVisibility((showVolumeBanner || showNextAlarm) ? VISIBLE : GONE);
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
            bindSelectedDate();
            bindScheduleStatus();
            persistSchedule(mSchedule.enabled, false);
        }
    }

    private void applyDate(int year, int month, int day) {
        if (mSchedule == null) {
            return;
        }
        if (mSchedule.daysOfWeek.isRepeating()) {
            mSchedule.daysOfWeek = Weekdays.NONE;
        }
        mSchedule.year = year;
        mSchedule.month = month;
        mSchedule.day = day;

        bindDaysOfWeekButtons();
        bindSelectedDate();
        bindScheduleStatus();
        persistSchedule(mSchedule.enabled, false);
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

    private void restoreMaterialDatePickerListener() {
        Fragment fragment = getChildFragmentManager().findFragmentByTag(DatePickerDialogFragment.TAG_DATE_PICKER);
        if (fragment instanceof MaterialDatePicker) {
            @SuppressWarnings("unchecked")
            MaterialDatePicker<Long> picker = (MaterialDatePicker<Long>) fragment;
            picker.clearOnPositiveButtonClickListeners();
            picker.addOnPositiveButtonClickListener(selection -> {
                Calendar calendar = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
                calendar.setTimeInMillis(selection);
                applyDate(
                    calendar.get(Calendar.YEAR),
                    calendar.get(Calendar.MONTH),
                    calendar.get(Calendar.DAY_OF_MONTH)
                );
            });
        }
    }

    private void persistSchedule(boolean popToast, boolean minorUpdate) {
        if (mSchedule == null || mAlarmUpdateHandler == null) {
            return;
        }
        AlarmVisualCache.invalidate(mSchedule.id);
        mAlarmUpdateHandler.asyncUpdateAlarm(mSchedule, popToast, minorUpdate);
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
