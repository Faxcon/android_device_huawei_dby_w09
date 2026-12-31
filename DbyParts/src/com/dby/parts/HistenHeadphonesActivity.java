/*
 * Copyright (C) 2026 Faxcon
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.dby.parts;

import android.app.ActionBar;
import android.app.Activity;
import android.os.Bundle;
import android.preference.ListPreference;
import android.preference.PreferenceFragment;
import android.preference.PreferenceScreen;
import android.provider.Settings;
import android.view.MenuItem;

/**
 * Settings > Tablet extras: Histen for headphones on the USB port.
 * HistenHelper applies the settings.
 */
public class HistenHeadphonesActivity extends Activity {
    private static final int MODE_3D = 1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setTitle(R.string.histen_headphones_title);
        ActionBar bar = getActionBar();
        if (bar != null) bar.setDisplayHomeAsUpEnabled(true);
        TabletSettingsActivity.keepBelowActionBar(this);
        if (savedInstanceState == null) {
            getFragmentManager().beginTransaction()
                    .replace(android.R.id.content, new HeadphonesFragment()).commit();
        }
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() != android.R.id.home) return super.onOptionsItemSelected(item);
        finish();
        return true;
    }

    public static class HeadphonesFragment extends PreferenceFragment {
        private ListPreference mMode;
        private ListPreference mField;

        @Override
        public void onCreate(Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            PreferenceScreen screen = getPreferenceManager().createPreferenceScreen(getActivity());
            mMode = add(screen, R.string.histen_mode, 0,
                    HistenHelper.SETTING_HEADPHONE_MODE, HistenHelper.DEFAULT_HEADPHONE_MODE,
                    R.string.histen_mode_auto, R.string.histen_mode_3d,
                    R.string.histen_mode_hifi, R.string.histen_mode_standard);
            mField = add(screen, R.string.histen_field, 1,
                    HistenHelper.SETTING_HEADPHONE_FIELD, HistenHelper.DEFAULT_HEADPHONE_FIELD,
                    R.string.histen_field_near, R.string.histen_field_front,
                    R.string.histen_field_wide, R.string.histen_field_grand);
            setPreferenceScreen(screen);
        }

        @Override
        public void onResume() {
            super.onResume();
            boolean on = HistenHelper.isOn(getActivity());
            mMode.setEnabled(on);
            mField.setEnabled(on && mMode.getValue().equals(String.valueOf(MODE_3D)));
        }

        /** The value of an entry is its position plus first. */
        private ListPreference add(PreferenceScreen screen, int title, int first, String setting,
                int def, int... entries) {
            CharSequence[] names = new CharSequence[entries.length];
            CharSequence[] values = new CharSequence[entries.length];
            for (int i = 0; i < entries.length; i++) {
                names[i] = getText(entries[i]);
                values[i] = String.valueOf(first + i);
            }
            ListPreference preference = new ListPreference(getActivity());
            preference.setPersistent(false);
            preference.setTitle(title);
            preference.setDialogTitle(title);
            preference.setEntries(names);
            preference.setEntryValues(values);
            preference.setSummary("%s");
            preference.setValue(String.valueOf(Settings.Global.getInt(
                    getActivity().getContentResolver(), setting, def)));
            preference.setOnPreferenceChangeListener((p, value) -> {
                int number = Integer.parseInt((String) value);
                if (p == mMode) mField.setEnabled(number == MODE_3D);
                return Settings.Global.putInt(
                        getActivity().getContentResolver(), setting, number);
            });
            screen.addPreference(preference);
            return preference;
        }
    }
}
