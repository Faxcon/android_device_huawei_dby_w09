// SPDX-FileCopyrightText: The LineageOS Project
// SPDX-License-Identifier: Apache-2.0

package com.dby.brightness;

import android.app.ActionBar;
import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.preference.Preference;
import android.preference.PreferenceCategory;
import android.preference.PreferenceFragment;
import android.preference.PreferenceScreen;
import android.preference.SeekBarPreference;
import android.preference.SwitchPreference;
import android.provider.Settings;
import android.view.MenuItem;
import android.view.View;
import android.widget.TableLayout;
import android.widget.TableRow;
import android.widget.TextView;

import java.text.NumberFormat;

public class BrightnessCapActivity extends Activity {
    private static final String SETTING = "dby_brightness_cap_percent";
    private static final int DEFAULT = 70;
    private static final int MIN = 50;
    private static final int MAX = 95;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setTitle(R.string.brightness_cap_title);
        ActionBar bar = getActionBar();
        if (bar != null) bar.setDisplayHomeAsUpEnabled(true);
        findViewById(android.R.id.content).setFitsSystemWindows(true);
        if (state == null) {
            getFragmentManager().beginTransaction()
                    .replace(android.R.id.content, new CapFragment()).commit();
        }
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() != android.R.id.home) return super.onOptionsItemSelected(item);
        finish();
        return true;
    }

    public static final class CapFragment extends PreferenceFragment {
        private SwitchPreference mEnabled;
        private SeekBarPreference mLimit;

        @Override
        public void onCreate(Bundle state) {
            super.onCreate(state);
            Context context = getActivity();
            PreferenceScreen screen = getPreferenceManager().createPreferenceScreen(context);
            setPreferenceScreen(screen);

            mEnabled = new SwitchPreference(context);
            mEnabled.setPersistent(false);
            mEnabled.setTitle(R.string.brightness_cap_enable);
            mEnabled.setSummary(R.string.brightness_cap_summary);
            screen.addPreference(mEnabled);
            mLimit = new SeekBarPreference(context);
            mLimit.setPersistent(false);
            mLimit.setMax(MAX - MIN);
            screen.addPreference(mLimit);
            mEnabled.setOnPreferenceChangeListener((p, value) -> {
                int level = selected();
                boolean ok = Settings.Global.putInt(context.getContentResolver(),
                        SETTING, (Boolean) value ? level : -level);
                refresh();
                return ok;
            });
            mLimit.setOnPreferenceChangeListener((p, value) -> {
                int level = MIN + (Integer) value;
                boolean ok = Settings.Global.putInt(context.getContentResolver(),
                        SETTING, enabled() ? level : -level);
                refresh();
                return ok;
            });

            PreferenceCategory group = new PreferenceCategory(context);
            group.setTitle(R.string.brightness_cap_savings);
            screen.addPreference(group);
            Preference note = new Preference(context);
            note.setSelectable(false);
            note.setSummary(R.string.brightness_cap_savings_note);
            group.addPreference(note);
            group.addPreference(new SavingsTable(context));
            refresh();
        }

        @Override
        public void onResume() {
            super.onResume();
            refresh();
        }

        private int setting() {
            return Settings.Global.getInt(getActivity().getContentResolver(),
                    SETTING, -DEFAULT);
        }

        private boolean enabled() {
            int value = setting();
            return value >= MIN && value <= MAX;
        }

        private int selected() {
            int value = setting();
            if (value >= MIN && value <= MAX) return value;
            if (value <= -MIN && value >= -MAX) return -value;
            return DEFAULT;
        }

        private void refresh() {
            if (mEnabled == null) return;
            int level = selected();
            mEnabled.setChecked(enabled());
            mLimit.setEnabled(enabled());
            mLimit.setProgress(level - MIN);
            mLimit.setTitle(getString(R.string.brightness_cap_level,
                    NumberFormat.getPercentInstance().format(level / 100.0)));
        }
    }

    private static final class SavingsTable extends Preference {
        private static final int[] LEVELS = {50, 60, 70, 80, 90, 95};
        private static final double[] POWER_MW = {995.6, 1172.2, 1349.2, 1846.1, 2611.2};
        private static final double FULL_POWER_MW = 4275.6;

        SavingsTable(Context context) {
            super(context);
            setSelectable(false);
            setLayoutResource(R.layout.preference_brightness_savings);
        }

        @Override
        protected void onBindView(View view) {
            super.onBindView(view);
            TableLayout table = view.findViewById(R.id.brightness_savings_table);
            table.removeAllViews();
            NumberFormat percent = NumberFormat.getPercentInstance();
            percent.setMaximumFractionDigits(1);
            addRow(table, getContext().getString(R.string.brightness_cap_column_level),
                    getContext().getString(R.string.brightness_cap_column_saving), true);
            for (int i = 0; i < LEVELS.length; i++) {
                String saving = i < POWER_MW.length
                        ? percent.format(1 - POWER_MW[i] / FULL_POWER_MW)
                        : getContext().getString(R.string.brightness_cap_not_measured);
                addRow(table, percent.format(LEVELS[i] / 100.0), saving, false);
            }
        }

        private void addRow(TableLayout table, String left, String right, boolean header) {
            Context context = getContext();
            TableRow row = new TableRow(context);
            for (String value : new String[] {left, right}) {
                TextView text = new TextView(context);
                text.setText(value);
                text.setTextAppearance(header ? android.R.style.TextAppearance_Material_Subhead
                        : android.R.style.TextAppearance_Material_Body1);
                int space = (int) (8 * context.getResources().getDisplayMetrics().density);
                text.setPadding(0, space, space, space);
                row.addView(text, new TableRow.LayoutParams(0,
                        TableRow.LayoutParams.WRAP_CONTENT, 1f));
            }
            table.addView(row);
        }
    }
}
