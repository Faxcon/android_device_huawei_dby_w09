/*
 * Copyright (C) 2026 Faxcon
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.dby.parts;

import android.app.ActionBar;
import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.RemoteException;
import android.preference.Preference;
import android.preference.PreferenceCategory;
import android.preference.PreferenceFragment;
import android.preference.PreferenceScreen;
import android.preference.SwitchPreference;
import android.util.Log;
import android.view.MenuItem;
import android.view.View;
import android.view.WindowInsets;

/** Settings > Tablet extras: everything that this device adds to Settings. */
public class TabletSettingsActivity extends Activity {
    private static final String TAG = "DbyTabletSettings";
    // DbyBrightnessSettings
    private static final ComponentName BRIGHTNESS = new ComponentName(
            "com.dby.brightness", "com.dby.brightness.BrightnessCapActivity");
    private static final Uri BRIGHTNESS_URI = Uri.parse("content://com.dby.brightness.settings");

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setTitle(R.string.tablet_title);
        ActionBar bar = getActionBar();
        if (bar != null) bar.setDisplayHomeAsUpEnabled(true);
        TabletSettingsActivity.keepBelowActionBar(this);
        if (savedInstanceState == null) {
            getFragmentManager().beginTransaction()
                    .replace(android.R.id.content, new TabletFragment()).commit();
        }
    }

    /**
     * Newer versions draw windows behind the system bars and the action bar, and next to the list
     * of Settings the content does not get the insets for that. So measure the action bar.
     */
    static void keepBelowActionBar(Activity activity) {
        View content = activity.findViewById(android.R.id.content);
        View bar = activity.getWindow().getDecorView().findViewById(
                com.android.internal.R.id.action_bar_container);
        content.getViewTreeObserver().addOnPreDrawListener(() -> {
            int[] position = new int[2];
            content.getLocationInWindow(position);
            int contentTop = position[1];
            int top = 0;
            if (bar != null) {
                bar.getLocationInWindow(position);
                top = Math.max(0, position[1] + bar.getHeight() - contentTop);
            }
            WindowInsets insets = content.getRootWindowInsets();
            int bottom = insets == null ? 0
                    : insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
            if (content.getPaddingTop() == top && content.getPaddingBottom() == bottom) return true;
            content.setPadding(0, top, 0, bottom);
            return false; // Lay out again before the first frame
        });
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() != android.R.id.home) return super.onOptionsItemSelected(item);
        finish();
        return true;
    }

    public static class TabletFragment extends PreferenceFragment {
        private PerformanceActivity.Items mProfiles;
        private Preference mResolution;
        private Preference mBrightness;
        private SwitchPreference mHisten;
        private SwitchPreference mCover;

        @Override
        public void onCreate(Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            PreferenceScreen screen = getPreferenceManager().createPreferenceScreen(getActivity());
            setPreferenceScreen(screen);

            PreferenceCategory group = addGroup(R.string.perf_title);
            mProfiles = new PerformanceActivity.Items(getActivity(), screen, group);

            group = addGroup(R.string.tablet_display);
            mResolution = addLink(group, getText(R.string.resolution_title),
                    new ComponentName(getActivity(), ResolutionActivity.class));
            try {
                PackageManager packages = getActivity().getPackageManager();
                ActivityInfo brightness = packages.getActivityInfo(BRIGHTNESS, 0);
                mBrightness = addLink(group, brightness.loadLabel(packages), BRIGHTNESS);
            } catch (PackageManager.NameNotFoundException e) {
                Log.w(TAG, "No brightness settings", e);
            }

            if (HistenHelper.isAvailable()) {
                group = addGroup(R.string.tablet_sound);
                mHisten = addSwitch(group, R.string.histen_title, R.string.histen_summary);
                mHisten.setOnPreferenceChangeListener((preference, value) ->
                        HistenHelper.setOn(getActivity(), (Boolean) value));
                addLink(group, getText(R.string.histen_headphones_title),
                        new ComponentName(getActivity(), HistenHeadphonesActivity.class))
                        .setSummary(R.string.histen_headphones_summary);
            }

            if (CoverHelper.isAvailable()) {
                group = addGroup(R.string.tablet_keyboard);
                mCover = addSwitch(group, R.string.cover_sleep_title, R.string.cover_sleep_summary);
                mCover.setOnPreferenceChangeListener((preference, value) ->
                        CoverHelper.setOn(getActivity(), (Boolean) value));
            }
        }

        @Override
        public void onResume() {
            super.onResume();
            mProfiles.update();
            try {
                mResolution.setSummary(ResolutionHelper.describeWithRatio(
                        ResolutionHelper.getCurrentSize()));
            } catch (RemoteException e) {
                Log.e(TAG, "Cannot read the resolution", e);
            }
            if (mBrightness != null) mBrightness.setSummary(getBrightnessSummary());
            if (mHisten != null) mHisten.setChecked(HistenHelper.isOn(getActivity()));
            if (mCover != null) mCover.setChecked(CoverHelper.isOn(getActivity()));
        }

        private String getBrightnessSummary() {
            Bundle extras = new Bundle();
            extras.putString("com.android.settings.keyhint", "dby_brightness_cap");
            try {
                Bundle result = getActivity().getContentResolver().call(
                        BRIGHTNESS_URI, "getDynamicSummary", null, extras);
                return result == null ? null : result.getString("com.android.settings.summary");
            } catch (RuntimeException e) {
                Log.e(TAG, "Cannot read the brightness limit", e);
                return null;
            }
        }

        private PreferenceCategory addGroup(int title) {
            PreferenceCategory group = new PreferenceCategory(getActivity());
            group.setTitle(title);
            getPreferenceScreen().addPreference(group);
            return group;
        }

        private Preference addLink(PreferenceCategory group, CharSequence title,
                ComponentName activity) {
            Preference link = new Preference(getActivity());
            link.setTitle(title);
            link.setIntent(new Intent().setComponent(activity));
            group.addPreference(link);
            return link;
        }

        private SwitchPreference addSwitch(PreferenceCategory group, int title, int summary) {
            SwitchPreference item = new SwitchPreference(getActivity());
            item.setPersistent(false);
            item.setTitle(title);
            item.setSummary(summary);
            group.addPreference(item);
            return item;
        }
    }
}
