/*
 * Copyright (C) 2015 The Android Open Source Project
 * modified
 * SPDX-License-Identifier: Apache-2.0 AND GPL-3.0-only
 */

package com.best.deskclock.uidata;

import static com.best.deskclock.uidata.UiDataModel.Tab;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.List;

/**
 * All tab data is accessed via this model.
 */
final class TabModel {

    private final List<TabListener> mTabListeners = new ArrayList<>();
    private final List<Tab> mActiveTabs = new ArrayList<>();
    private Tab mSelectedTab = Tab.ALARMS;

    TabModel(@NonNull Context context, @NonNull SharedPreferences prefs) {
        mActiveTabs.add(Tab.ALARMS);
    }

    boolean updateActiveTabs() {
        return false;
    }

    void addTabListener(@NonNull TabListener tabListener) {
        mTabListeners.add(tabListener);
    }

    void removeTabListener(@NonNull TabListener tabListener) {
        mTabListeners.remove(tabListener);
    }

    int getTabCount() {
        return mActiveTabs.size();
    }

    Tab getTab(int ordinal) {
        return mActiveTabs.get(ordinal);
    }

    Tab getTabAt(int position) {
        return Tab.ALARMS;
    }

    int getTabIndex(@NonNull Tab tab) {
        return mActiveTabs.indexOf(tab);
    }

    Tab getSelectedTab() {
        return mSelectedTab;
    }

    void setSelectedTab(@NonNull Tab tab) {
        if (mSelectedTab != tab) {
            mSelectedTab = tab;
            for (TabListener tl : mTabListeners) {
                tl.selectedTabChanged(tab);
            }
        }
    }

    void applyDefaultTabPreference() {
        mSelectedTab = Tab.ALARMS;
    }

}
