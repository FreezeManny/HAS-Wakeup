// SPDX-License-Identifier: GPL-3.0-only

package com.best.deskclock.uicomponents;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.format.DateFormat;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.graphics.ColorUtils;
import androidx.core.view.HapticFeedbackConstantsCompat;

import com.best.deskclock.R;
import com.best.deskclock.utils.Utils;
import com.google.android.material.color.MaterialColors;

import java.util.Locale;

/**
 * 24-hour circular sleep schedule slider displaying sleep start (bedtime) and sleep stop (wake-up).
 *
 * <p>Users can drag the bed icon handle to adjust bedtime, drag the alarm icon handle to adjust
 * wake time, drag the arc between them to shift the entire sleep window while keeping duration
 * constant, or tap either center time readout for exact minute selection.</p>
 */
public class SleepScheduleDialView extends View {

    public interface OnSleepScheduleChangeListener {
        void onScheduleChanged(int bedtimeHour, int bedtimeMinute, int wakeHour, int wakeMinute);

        default void onDragStateChanged(boolean dragging) {}

        default void onBedtimeTextClicked() {}

        default void onWakeTextClicked() {}
    }

    private static final int MINUTES_PER_DAY = 24 * 60;
    private static final int SNAP_MINUTES = 5;
    private static final int MIN_DURATION_MINUTES = 30;
    private static final int MAX_DURATION_MINUTES = MINUTES_PER_DAY - 30;

    private static final int DRAG_NONE = 0;
    private static final int DRAG_START = 1;
    private static final int DRAG_END = 2;
    private static final int DRAG_ARC = 3;

    private final Paint mTrackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mArcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mDotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mMajorTickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mMinorTickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mDialNumberPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mCenterTimePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mHandleHighlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF mArcBounds = new RectF();
    private final RectF mBedtimeTapRect = new RectF();
    private final RectF mWakeTapRect = new RectF();
    private final Rect mTextBounds = new Rect();

    @Nullable
    private Drawable mBedtimeIcon;
    @Nullable
    private Drawable mWakeIcon;

    private int mBedtimeMinutes = 23 * 60;
    private int mWakeMinutes = 7 * 60;

    private int mDragMode = DRAG_NONE;
    private int mArcDragAnchorPointerMinutes = 0;
    private int mArcDragInitialBedtimeMinutes = 0;
    private int mArcDragInitialWakeMinutes = 0;
    private int mPendingTapTarget = 0; // 1 = bedtime, 2 = wake
    private float mDownX = 0f;
    private float mDownY = 0f;
    private boolean mHapticsEnabled = true;

    private float mCenterX;
    private float mCenterY;
    private float mRingRadius;
    private float mTrackWidth;
    private float mArcStrokeWidth;

    @Nullable
    private OnSleepScheduleChangeListener mListener;

    public SleepScheduleDialView(@NonNull Context context) {
        this(context, null);
    }

    public SleepScheduleDialView(@NonNull Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public SleepScheduleDialView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(@NonNull Context context) {
        int primaryColor = MaterialColors.getColor(context, androidx.appcompat.R.attr.colorPrimary, 0xFF3E7BFA);
        int onSurfaceColor = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSurface, Color.WHITE);
        int onSurfaceVariant = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSurfaceVariant, 0xFF9E9E9E);
        int trackColor = MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurfaceContainerHighest, 0xFF262628);

        mTrackPaint.setStyle(Paint.Style.STROKE);
        mTrackPaint.setColor(trackColor);

        mArcPaint.setStyle(Paint.Style.STROKE);
        mArcPaint.setStrokeCap(Paint.Cap.ROUND);
        mArcPaint.setColor(primaryColor);

        mDotPaint.setStyle(Paint.Style.FILL);
        mDotPaint.setColor(ColorUtils.setAlphaComponent(Color.WHITE, 220));

        mMajorTickPaint.setStyle(Paint.Style.STROKE);
        mMajorTickPaint.setStrokeCap(Paint.Cap.ROUND);
        mMajorTickPaint.setColor(ColorUtils.setAlphaComponent(onSurfaceVariant, 190));

        mMinorTickPaint.setStyle(Paint.Style.STROKE);
        mMinorTickPaint.setStrokeCap(Paint.Cap.ROUND);
        mMinorTickPaint.setColor(ColorUtils.setAlphaComponent(onSurfaceVariant, 95));

        mDialNumberPaint.setColor(ColorUtils.setAlphaComponent(onSurfaceVariant, 220));
        mDialNumberPaint.setTextAlign(Paint.Align.CENTER);

        mCenterTimePaint.setColor(onSurfaceColor);
        mCenterTimePaint.setTextAlign(Paint.Align.LEFT);
        mCenterTimePaint.setFontFeatureSettings("tnum");

        mHandleHighlightPaint.setStyle(Paint.Style.FILL);
        mHandleHighlightPaint.setColor(ColorUtils.setAlphaComponent(Color.WHITE, 45));

        mBedtimeIcon = AppCompatResources.getDrawable(context, R.drawable.ic_sleep_bed);
        if (mBedtimeIcon != null) {
            mBedtimeIcon = mBedtimeIcon.mutate();
        }

        mWakeIcon = AppCompatResources.getDrawable(context, R.drawable.ic_wakeup_alarm);
        if (mWakeIcon != null) {
            mWakeIcon = mWakeIcon.mutate();
        }
    }

    public void setOnSleepScheduleChangeListener(@Nullable OnSleepScheduleChangeListener listener) {
        mListener = listener;
    }

    public void setHapticsEnabled(boolean enabled) {
        mHapticsEnabled = enabled;
    }

    public void setTypeface(@Nullable Typeface typeface) {
        if (typeface != null) {
            mCenterTimePaint.setTypeface(typeface);
            mDialNumberPaint.setTypeface(typeface);
            invalidate();
        }
    }

    public void setSchedule(int bedtimeHour, int bedtimeMinute, int wakeHour, int wakeMinute) {
        mBedtimeMinutes = normalizeMinutes(bedtimeHour * 60 + bedtimeMinute);
        mWakeMinutes = normalizeMinutes(wakeHour * 60 + wakeMinute);
        invalidate();
    }

    public int getBedtimeHour() {
        return mBedtimeMinutes / 60;
    }

    public int getBedtimeMinute() {
        return mBedtimeMinutes % 60;
    }

    public int getWakeHour() {
        return mWakeMinutes / 60;
    }

    public int getWakeMinute() {
        return mWakeMinutes % 60;
    }

    public int getSleepDurationMinutes() {
        int diff = mWakeMinutes - mBedtimeMinutes;
        if (diff <= 0) {
            diff += MINUTES_PER_DAY;
        }
        return diff;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int desired = Math.round(280 * getResources().getDisplayMetrics().density);
        int width = resolveSize(desired, widthMeasureSpec);
        int height = resolveSize(width, heightMeasureSpec);
        int side = Math.min(width, height);
        setMeasuredDimension(side, side);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);

        float usableW = w - getPaddingLeft() - getPaddingRight();
        float usableH = h - getPaddingTop() - getPaddingBottom();
        float side = Math.min(usableW, usableH);

        mCenterX = getPaddingLeft() + usableW / 2f;
        mCenterY = getPaddingTop() + usableH / 2f;

        mTrackWidth = side * 0.135f;
        mArcStrokeWidth = mTrackWidth * 0.84f;
        mRingRadius = (side / 2f) - (mTrackWidth / 2f) - (side * 0.015f);

        mTrackPaint.setStrokeWidth(mTrackWidth);
        mArcPaint.setStrokeWidth(mArcStrokeWidth);
        mMajorTickPaint.setStrokeWidth(Math.max(2f, side * 0.0055f));
        mMinorTickPaint.setStrokeWidth(Math.max(1.2f, side * 0.0038f));

        mDialNumberPaint.setTextSize(side * 0.055f);
        mCenterTimePaint.setTextSize(side * 0.125f);

        mArcBounds.set(
            mCenterX - mRingRadius,
            mCenterY - mRingRadius,
            mCenterX + mRingRadius,
            mCenterY + mRingRadius
        );
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        if (mRingRadius <= 0f) {
            return;
        }

        // 1. Outer circular dark track
        canvas.drawCircle(mCenterX, mCenterY, mRingRadius, mTrackPaint);

        // 2. Inner tick marks & 0 / 6 / 12 / 18 labels
        drawTicksAndLabels(canvas);

        // 3. Active sleep arc (rounded pill)
        float startAngleDeg = minutesToCanvasAngle(mBedtimeMinutes);
        float sweepAngleDeg = (getSleepDurationMinutes() / (float) MINUTES_PER_DAY) * 360f;
        canvas.drawArc(mArcBounds, startAngleDeg, sweepAngleDeg, false, mArcPaint);

        // 4. Dotted line along the arc between handles
        drawArcDots(canvas, startAngleDeg, sweepAngleDeg);

        // 5. Start (bedtime) and end (wake) handle icons
        drawHandleIcon(canvas, mBedtimeIcon, startAngleDeg, mDragMode == DRAG_START);
        drawHandleIcon(canvas, mWakeIcon, startAngleDeg + sweepAngleDeg, mDragMode == DRAG_END);

        // 6. Center bedtime & wake-up time readouts
        drawCenterTimes(canvas);
    }

    private void drawTicksAndLabels(@NonNull Canvas canvas) {
        float innerEdge = mRingRadius - (mTrackWidth / 2f);
        float tickOuter = innerEdge - (mTrackWidth * 0.14f);
        float majorLen = mTrackWidth * 0.28f;
        float minorLen = mTrackWidth * 0.16f;
        float labelRadius = tickOuter - (majorLen * 0.55f);

        // 96 ticks = every 15 minutes around the 24h dial
        for (int i = 0; i < 96; i++) {
            float degFromTop = i * 3.75f; // 0 = 0:00 (top), 90 = 6:00 (right), 180 = 12:00 (bottom), 270 = 18:00 (left)
            if (isNearCardinal(degFromTop, 7.0f)) {
                continue;
            }

            boolean isHour = (i % 4 == 0);
            double rad = Math.toRadians(degFromTop - 90f);
            float cos = (float) Math.cos(rad);
            float sin = (float) Math.sin(rad);

            float len = isHour ? majorLen : minorLen;
            float rOuter = tickOuter;
            float rInner = tickOuter - len;

            canvas.drawLine(
                mCenterX + rInner * cos,
                mCenterY + rInner * sin,
                mCenterX + rOuter * cos,
                mCenterY + rOuter * sin,
                isHour ? mMajorTickPaint : mMinorTickPaint
            );
        }

        // Cardinal 24h numbers (0, 6, 12, 18)
        String[] labels = {"0", "6", "12", "18"};
        float[] angles = {-90f, 0f, 90f, 180f};
        Paint.FontMetrics fm = mDialNumberPaint.getFontMetrics();
        float textCenterOffset = -(fm.ascent + fm.descent) / 2f;

        for (int i = 0; i < labels.length; i++) {
            double rad = Math.toRadians(angles[i]);
            float x = mCenterX + labelRadius * (float) Math.cos(rad);
            float y = mCenterY + labelRadius * (float) Math.sin(rad) + textCenterOffset;
            canvas.drawText(labels[i], x, y, mDialNumberPaint);
        }
    }

    private static boolean isNearCardinal(float degFromTop, float thresholdDeg) {
        float mod = degFromTop % 90f;
        return mod < thresholdDeg || (90f - mod) < thresholdDeg;
    }

    private void drawArcDots(@NonNull Canvas canvas, float startAngleDeg, float sweepAngleDeg) {
        // Leave room around both handle icons
        float handleRadiusDeg = (float) Math.toDegrees((mArcStrokeWidth * 0.62f) / mRingRadius);
        float firstDotDeg = startAngleDeg + handleRadiusDeg;
        float lastDotDeg = startAngleDeg + sweepAngleDeg - handleRadiusDeg;

        if (lastDotDeg <= firstDotDeg) {
            return;
        }

        float dotRadius = Math.max(2f, mArcStrokeWidth * 0.068f);
        float dotSpacingDeg = Math.max(3.6f, (float) Math.toDegrees((dotRadius * 4.2f) / mRingRadius));
        int count = Math.max(1, Math.round((lastDotDeg - firstDotDeg) / dotSpacingDeg));
        float stepDeg = (count > 1) ? (lastDotDeg - firstDotDeg) / (count - 1) : 0f;

        for (int i = 0; i < count; i++) {
            float angleDeg = (count == 1) ? (firstDotDeg + lastDotDeg) / 2f : firstDotDeg + i * stepDeg;
            double rad = Math.toRadians(angleDeg);
            float x = mCenterX + mRingRadius * (float) Math.cos(rad);
            float y = mCenterY + mRingRadius * (float) Math.sin(rad);
            canvas.drawCircle(x, y, dotRadius, mDotPaint);
        }
    }

    private void drawHandleIcon(@NonNull Canvas canvas, @Nullable Drawable icon, float angleDeg, boolean isDragging) {
        if (icon == null) {
            return;
        }
        double rad = Math.toRadians(angleDeg);
        float cx = mCenterX + mRingRadius * (float) Math.cos(rad);
        float cy = mCenterY + mRingRadius * (float) Math.sin(rad);

        if (isDragging) {
            canvas.drawCircle(cx, cy, mArcStrokeWidth * 0.56f, mHandleHighlightPaint);
        }

        int halfIcon = Math.round(mArcStrokeWidth * 0.30f);
        icon.setTint(Color.WHITE);
        icon.setBounds(
            Math.round(cx - halfIcon),
            Math.round(cy - halfIcon),
            Math.round(cx + halfIcon),
            Math.round(cy + halfIcon)
        );
        icon.draw(canvas);
    }

    private void drawCenterTimes(@NonNull Canvas canvas) {
        String bedStr = formatTime(getContext(), getBedtimeHour(), getBedtimeMinute());
        String wakeStr = formatTime(getContext(), getWakeHour(), getWakeMinute());

        int iconSize = Math.round(mCenterTimePaint.getTextSize() * 0.68f);
        float iconGap = iconSize * 0.42f;
        float rowSpacing = mCenterTimePaint.getTextSize() * 1.38f;

        float bedTextWidth = mCenterTimePaint.measureText(bedStr);
        float wakeTextWidth = mCenterTimePaint.measureText(wakeStr);
        float maxTextWidth = Math.max(bedTextWidth, wakeTextWidth);
        float totalRowWidth = iconSize + iconGap + maxTextWidth;

        float startX = mCenterX - (totalRowWidth / 2f);
        float textX = startX + iconSize + iconGap;

        float row1CenterY = mCenterY - (rowSpacing * 0.50f);
        float row2CenterY = mCenterY + (rowSpacing * 0.50f);

        Paint.FontMetrics fm = mCenterTimePaint.getFontMetrics();
        float baselineOffset = -(fm.ascent + fm.descent) / 2f;

        int iconTint = MaterialColors.getColor(
            getContext(), com.google.android.material.R.attr.colorOnSurfaceVariant, 0xFF9E9E9E);

        // Row 1: Bedtime
        if (mBedtimeIcon != null) {
            mBedtimeIcon.setTint(iconTint);
            int half = iconSize / 2;
            int ix = Math.round(startX + half);
            int iy = Math.round(row1CenterY);
            mBedtimeIcon.setBounds(ix - half, iy - half, ix + half, iy + half);
            mBedtimeIcon.draw(canvas);
        }
        canvas.drawText(bedStr, textX, row1CenterY + baselineOffset, mCenterTimePaint);

        // Row 2: Wake time
        if (mWakeIcon != null) {
            mWakeIcon.setTint(iconTint);
            int half = iconSize / 2;
            int ix = Math.round(startX + half);
            int iy = Math.round(row2CenterY);
            mWakeIcon.setBounds(ix - half, iy - half, ix + half, iy + half);
            mWakeIcon.draw(canvas);
        }
        canvas.drawText(wakeStr, textX, row2CenterY + baselineOffset, mCenterTimePaint);

        // Store tap hitboxes for exact time editing
        float hitPadH = iconSize * 0.4f;
        float hitPadV = rowSpacing * 0.45f;
        mBedtimeTapRect.set(startX - hitPadH, row1CenterY - hitPadV, startX + totalRowWidth + hitPadH, row1CenterY + hitPadV);
        mWakeTapRect.set(startX - hitPadH, row2CenterY - hitPadV, startX + totalRowWidth + hitPadH, row2CenterY + hitPadV);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(@NonNull MotionEvent event) {
        if (!isEnabled()) {
            return false;
        }

        float x = event.getX();
        float y = event.getY();

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                mDownX = x;
                mDownY = y;
                mPendingTapTarget = 0;

                float distFromCenter = (float) Math.hypot(x - mCenterX, y - mCenterY);
                float ringTouchTolerance = mTrackWidth * 1.15f;

                if (Math.abs(distFromCenter - mRingRadius) <= ringTouchTolerance) {
                    float startAngle = minutesToCanvasAngle(mBedtimeMinutes);
                    float endAngle = minutesToCanvasAngle(mWakeMinutes);

                    float startX = mCenterX + mRingRadius * (float) Math.cos(Math.toRadians(startAngle));
                    float startY = mCenterY + mRingRadius * (float) Math.sin(Math.toRadians(startAngle));
                    float endX = mCenterX + mRingRadius * (float) Math.cos(Math.toRadians(endAngle));
                    float endY = mCenterY + mRingRadius * (float) Math.sin(Math.toRadians(endAngle));

                    float distToStart = (float) Math.hypot(x - startX, y - startY);
                    float distToEnd = (float) Math.hypot(x - endX, y - endY);
                    float handleHitRadius = mTrackWidth * 0.95f;

                    if (distToStart <= handleHitRadius || distToEnd <= handleHitRadius) {
                        mDragMode = (distToStart <= distToEnd) ? DRAG_START : DRAG_END;
                    } else if (isAngleInsideArc(pointToMinutes(x, y))) {
                        mDragMode = DRAG_ARC;
                        mArcDragAnchorPointerMinutes = pointToMinutes(x, y);
                        mArcDragInitialBedtimeMinutes = mBedtimeMinutes;
                        mArcDragInitialWakeMinutes = mWakeMinutes;
                    } else {
                        return false;
                    }

                    if (getParent() != null) {
                        getParent().requestDisallowInterceptTouchEvent(true);
                    }
                    if (mListener != null) {
                        mListener.onDragStateChanged(true);
                    }
                    invalidate();
                    return true;
                } else if (mBedtimeTapRect.contains(x, y)) {
                    mPendingTapTarget = 1;
                    return true;
                } else if (mWakeTapRect.contains(x, y)) {
                    mPendingTapTarget = 2;
                    return true;
                }
                return false;
            }

            case MotionEvent.ACTION_MOVE -> {
                if (mDragMode == DRAG_NONE) {
                    return mPendingTapTarget != 0;
                }

                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }

                int pointerMinutes = pointToMinutes(x, y);
                int prevBed = mBedtimeMinutes;
                int prevWake = mWakeMinutes;

                if (mDragMode == DRAG_START) {
                    int candidate = snapMinutes(pointerMinutes);
                    int duration = computeDuration(candidate, mWakeMinutes);
                    if (duration >= MIN_DURATION_MINUTES && duration <= MAX_DURATION_MINUTES) {
                        mBedtimeMinutes = candidate;
                    }
                } else if (mDragMode == DRAG_END) {
                    int candidate = snapMinutes(pointerMinutes);
                    int duration = computeDuration(mBedtimeMinutes, candidate);
                    if (duration >= MIN_DURATION_MINUTES && duration <= MAX_DURATION_MINUTES) {
                        mWakeMinutes = candidate;
                    }
                } else if (mDragMode == DRAG_ARC) {
                    int rawDelta = pointerMinutes - mArcDragAnchorPointerMinutes;
                    int snappedDelta = Math.round(rawDelta / (float) SNAP_MINUTES) * SNAP_MINUTES;
                    mBedtimeMinutes = normalizeMinutes(mArcDragInitialBedtimeMinutes + snappedDelta);
                    mWakeMinutes = normalizeMinutes(mArcDragInitialWakeMinutes + snappedDelta);
                }

                if (mBedtimeMinutes != prevBed || mWakeMinutes != prevWake) {
                    Utils.performHapticFeedback(this, mHapticsEnabled, HapticFeedbackConstantsCompat.CLOCK_TICK);
                    if (mListener != null) {
                        mListener.onScheduleChanged(getBedtimeHour(), getBedtimeMinute(), getWakeHour(), getWakeMinute());
                    }
                    invalidate();
                }
                return true;
            }

            case MotionEvent.ACTION_UP -> {
                if (mDragMode != DRAG_NONE) {
                    mDragMode = DRAG_NONE;
                    if (getParent() != null) {
                        getParent().requestDisallowInterceptTouchEvent(false);
                    }
                    if (mListener != null) {
                        mListener.onDragStateChanged(false);
                    }
                    invalidate();
                    return true;
                }

                if (mPendingTapTarget != 0) {
                    float moveDist = (float) Math.hypot(x - mDownX, y - mDownY);
                    if (moveDist < 24f && mListener != null) {
                        if (mPendingTapTarget == 1 && mBedtimeTapRect.contains(x, y)) {
                            mListener.onBedtimeTextClicked();
                        } else if (mPendingTapTarget == 2 && mWakeTapRect.contains(x, y)) {
                            mListener.onWakeTextClicked();
                        }
                    }
                    mPendingTapTarget = 0;
                    return true;
                }
                return false;
            }

            case MotionEvent.ACTION_CANCEL -> {
                boolean wasDragging = mDragMode != DRAG_NONE;
                mDragMode = DRAG_NONE;
                mPendingTapTarget = 0;
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(false);
                }
                if (wasDragging && mListener != null) {
                    mListener.onDragStateChanged(false);
                }
                invalidate();
                return true;
            }
        }

        return super.onTouchEvent(event);
    }

    private boolean isAngleInsideArc(int pointerMinutes) {
        int duration = getSleepDurationMinutes();
        int offsetFromStart = normalizeMinutes(pointerMinutes - mBedtimeMinutes);
        return offsetFromStart <= duration;
    }

    private int pointToMinutes(float x, float y) {
        double angleRad = Math.atan2(y - mCenterY, x - mCenterX);
        double degFromTop = Math.toDegrees(angleRad) + 90.0;
        if (degFromTop < 0) {
            degFromTop += 360.0;
        }
        return normalizeMinutes((int) Math.round((degFromTop / 360.0) * MINUTES_PER_DAY));
    }

    private static float minutesToCanvasAngle(int minutes) {
        return (normalizeMinutes(minutes) / (float) MINUTES_PER_DAY) * 360f - 90f;
    }

    private static int snapMinutes(int minutes) {
        return normalizeMinutes(Math.round(minutes / (float) SNAP_MINUTES) * SNAP_MINUTES);
    }

    private static int normalizeMinutes(int minutes) {
        int m = minutes % MINUTES_PER_DAY;
        return m < 0 ? m + MINUTES_PER_DAY : m;
    }

    private static int computeDuration(int startMinutes, int endMinutes) {
        int diff = endMinutes - startMinutes;
        if (diff <= 0) {
            diff += MINUTES_PER_DAY;
        }
        return diff;
    }

    @NonNull
    public static String formatTime(@NonNull Context context, int hour, int minute) {
        if (DateFormat.is24HourFormat(context)) {
            return String.format(Locale.getDefault(), "%02d:%02d", hour, minute);
        }
        int displayHour = hour % 12;
        if (displayHour == 0) {
            displayHour = 12;
        }
        String amPm = hour < 12 ? "AM" : "PM";
        return String.format(Locale.getDefault(), "%d:%02d %s", displayHour, minute, amPm);
    }

    @NonNull
    public static String formatSleepDuration(@NonNull Context context, int totalMinutes) {
        int hours = totalMinutes / 60;
        int minutes = totalMinutes % 60;
        if (hours > 0 && minutes > 0) {
            String hStr = context.getResources().getQuantityString(R.plurals.hours, hours, hours);
            String mStr = context.getResources().getQuantityString(R.plurals.minutes, minutes, minutes);
            return context.getString(R.string.sleep_time_format, hStr + " " + mStr);
        } else if (hours > 0) {
            String hStr = context.getResources().getQuantityString(R.plurals.hours, hours, hours);
            return context.getString(R.string.sleep_time_format, hStr);
        } else {
            String mStr = context.getResources().getQuantityString(R.plurals.minutes, minutes, minutes);
            return context.getString(R.string.sleep_time_format, mStr);
        }
    }
}
