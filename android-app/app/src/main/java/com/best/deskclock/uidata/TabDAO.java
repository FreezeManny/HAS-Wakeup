/*
 * Copyright (C) 2015 The Android Open Source Project
 * modified
 * SPDX-License-Identifier: Apache-2.0 AND GPL-3.0-only
 */

package com.best.deskclock.uidata;

import static com.best.deskclock.uidata.UiDataModel.Tab;

import android.content.SharedPreferences;

import androidx.annotation.NonNull;

/**
 * This class encapsulates the storage of tab data in {@link SharedPreferences}.
 */
final class TabDAO {

    private TabDAO() {
    }

    static Tab getSelectedTab(@NonNull SharedPreferences prefs) {
        return Tab.ALARMS;
    }

    static void setSelectedTab(@NonNull SharedPreferences prefs, @NonNull Tab tab) {
    }
}
