/*
 * Copyright (C) 2026 Faxcon
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.dby.parts;

import android.app.ActionBar;
import android.app.Activity;
import android.os.Bundle;
import android.preference.CheckBoxPreference;
import android.preference.PreferenceCategory;
import android.preference.PreferenceFragment;
import android.preference.PreferenceGroup;
import android.preference.PreferenceScreen;
import android.preference.SeekBarPreference;
import android.preference.SwitchPreference;
import android.view.MenuItem;

import java.util.Arrays;

/** The performance profile alone, for a long press on the Quick Settings tile. */
public class PerformanceActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setTitle(R.string.perf_title);
        ActionBar bar = getActionBar();
        if (bar != null) bar.setDisplayHomeAsUpEnabled(true);
        TabletSettingsActivity.keepBelowActionBar(this);
        if (savedInstanceState == null) {
            getFragmentManager().beginTransaction()
                    .replace(android.R.id.content, new PerformanceFragment()).commit();
        }
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() != android.R.id.home) return super.onOptionsItemSelected(item);
        finish();
        return true;
    }

    public static class PerformanceFragment extends PreferenceFragment {
        private Items mItems;

        @Override
        public void onCreate(Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            PreferenceScreen screen = getPreferenceManager().createPreferenceScreen(getActivity());
            setPreferenceScreen(screen);
            mItems = new Items(getActivity(), screen, screen);
        }

        @Override
        public void onResume() {
            super.onResume();
            mItems.update();
        }
    }

    /** The profiles and the power saving options, also shown by TabletSettingsActivity. */
    static final class Items {
        private final Activity mActivity;
        private final PerformanceHelper.Profile[] mProfiles = PerformanceHelper.Profile.values();
        private final CheckBoxPreference[] mChoices = new CheckBoxPreference[mProfiles.length];
        private final SeekBarPreference mRate;
        private final SwitchPreference mSaver;

        Items(Activity activity, PreferenceScreen screen, PreferenceGroup profiles) {
            mActivity = activity;
            for (int i = 0; i < mProfiles.length; i++) {
                PerformanceHelper.Profile profile = mProfiles[i];
                CheckBoxPreference item = new CheckBoxPreference(activity);
                item.setPersistent(false);
                item.setWidgetLayoutResource(R.layout.preference_widget_radio);
                item.setTitle(profile.title);
                item.setSummary(profile.summary);
                item.setOnPreferenceChangeListener((preference, value) -> {
                    PerformanceHelper.set(activity, profile);
                    update();
                    return false; // update() shows what was really set
                });
                profiles.addPreference(item);
                mChoices[i] = item;
            }

            PreferenceCategory group = new PreferenceCategory(activity);
            group.setTitle(R.string.perf_saving);
            screen.addPreference(group);
            mRate = new SeekBarPreference(activity);
            mRate.setLayoutResource(R.layout.preference_seekbar);
            mRate.setPersistent(false);
            mRate.setMax(PerformanceHelper.MAX_RATES.length - 1);
            mRate.setOnPreferenceChangeListener((preference, value) -> {
                int rate = PerformanceHelper.MAX_RATES[(Integer) value];
                PerformanceHelper.setMaxRate(activity, rate);
                preference.setTitle(activity.getString(R.string.perf_max_rate, rate));
                return true;
            });
            group.addPreference(mRate);
            mSaver = new SwitchPreference(activity);
            mSaver.setPersistent(false);
            mSaver.setTitle(R.string.perf_saver);
            mSaver.setSummary(R.string.perf_saver_summary);
            mSaver.setOnPreferenceChangeListener((preference, value) -> {
                PerformanceHelper.setWithBatterySaver(activity, (Boolean) value);
                return true;
            });
            group.addPreference(mSaver);
        }

        void update() {
            PerformanceHelper.Profile current = PerformanceHelper.get();
            for (int i = 0; i < mProfiles.length; i++) {
                mChoices[i].setChecked(mProfiles[i] == current);
            }
            int rate = PerformanceHelper.getMaxRate(mActivity);
            mRate.setTitle(mActivity.getString(R.string.perf_max_rate, rate));
            mRate.setProgress(Arrays.binarySearch(PerformanceHelper.MAX_RATES, rate));
            mSaver.setChecked(PerformanceHelper.isWithBatterySaver(mActivity));
        }
    }
}
