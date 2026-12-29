/*
 * Copyright (C) 2015 The Android Open Source Project
 * modified
 * SPDX-License-Identifier: Apache-2.0 AND GPL-3.0-only
 */

package com.best.deskclock.data;

/**
 * Data that must be coordinated across all notifications is accessed via this model.
 */
public final class NotificationModel {

    private boolean mApplicationInForeground;

    /**
     * @return {@code true} while the application is open in the foreground
     */
    boolean isApplicationInForeground() {
        return mApplicationInForeground;
    }

    /**
     * @param inForeground {@code true} to indicate the application is open in the foreground
     */
    void setApplicationInForeground(boolean inForeground) {
        mApplicationInForeground = inForeground;
    }

    // Notification IDs used elsewhere:
    // Integer.MAX_VALUE - 4 in AlarmNotifications
    // Integer.MAX_VALUE - 5 in AlarmNotifications
    // Integer.MAX_VALUE - 6 in KeepAliveService
    // Integer.MAX_VALUE - 7 in AlarmNotifications
    //
    // Notification Group keys used elsewhere:
    // "1" in AlarmNotifications
    // "4" in AlarmNotifications
}
