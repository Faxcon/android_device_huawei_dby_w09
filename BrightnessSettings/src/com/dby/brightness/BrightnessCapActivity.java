// SPDX-FileCopyrightText: The LineageOS Project
// SPDX-License-Identifier: Apache-2.0

package com.dby.brightness;

import android.app.ActionBar;
import android.app.Activity;
import android.Manifest;
import android.content.ContentProvider;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.preference.Preference;
import android.preference.PreferenceCategory;
import android.preference.PreferenceFragment;
import android.preference.PreferenceScreen;
import android.preference.SeekBarPreference;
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
    private static final String KEY = "dby_brightness_cap";
    private static final String AUTHORITY = "com.dby.brightness.settings";
    private static final String KEY_HINT = "com.android.settings.keyhint";
    private static final String CHECKED_STATE = "checked_state";

    private static int setting(Context context) {
        return Settings.Global.getInt(context.getContentResolver(), SETTING, -DEFAULT);
    }

    private static boolean enabled(Context context) {
        int value = setting(context);
        return value >= MIN && value <= MAX;
    }

    private static int selected(Context context) {
        int value = setting(context);
        if (value >= MIN && value <= MAX) return value;
        if (value <= -MIN && value >= -MAX) return -value;
        return DEFAULT;
    }

    private static String levelTitle(Context context, int level) {
        return context.getString(R.string.brightness_cap_level,
                NumberFormat.getPercentInstance().format(level / 100.0));
    }

    /**
     * SettingsLib ActivityTile's documented switch/summary URI call contract.
     * Keep the Activity tile so Settings renders a native PrimarySwitchPreference
     * and the label remains tappable when the switch is off.
     */
    public static final class CapSwitchProvider extends ContentProvider {
        @Override
        public boolean onCreate() {
            ContentResolver resolver = getContext().getContentResolver();
            resolver.registerContentObserver(Settings.Global.getUriFor(SETTING), false,
                    new ContentObserver(new Handler(Looper.getMainLooper())) {
                        @Override
                        public void onChange(boolean selfChange) {
                            notifyTile(resolver, "isChecked");
                            notifyTile(resolver, "getDynamicSummary");
                        }
                    });
            return true;
        }

        private void notifyTile(ContentResolver resolver, String method) {
            Uri uri = Uri.parse("content://" + AUTHORITY + "/" + method + "/" + KEY);
            resolver.notifyChange(uri, null);
        }

        @Override
        public Bundle call(String method, String arg, Bundle extras) {
            Context context = getContext();
            // ContentProvider.call() has no automatic read/write permission check.
            context.enforceCallingOrSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS,
                    "Brightness cap Settings access");
            if (extras == null || !KEY.equals(extras.getString(KEY_HINT))) return null;
            long identity = Binder.clearCallingIdentity();
            try {
                Bundle result = new Bundle();
                switch (method) {
                    case "isChecked":
                        result.putBoolean(CHECKED_STATE, enabled(context));
                        break;
                    case "onCheckedChanged":
                        if (!extras.containsKey(CHECKED_STATE)) {
                            result.putBoolean("set_checked_error", true);
                            break;
                        }
                        int level = selected(context);
                        boolean ok = Settings.Global.putInt(context.getContentResolver(), SETTING,
                                extras.getBoolean(CHECKED_STATE) ? level : -level);
                        result.putBoolean("set_checked_error", !ok);
                        break;
                    case "getDynamicSummary":
                        result.putString("com.android.settings.summary", enabled(context)
                                ? levelTitle(context, selected(context))
                                : context.getString(R.string.brightness_cap_off));
                        break;
                    default:
                        return null;
                }
                return result;
            } finally {
                Binder.restoreCallingIdentity(identity);
            }
        }

        @Override public Cursor query(Uri uri, String[] projection, String selection,
                String[] selectionArgs, String sortOrder) { return null; }
        @Override public String getType(Uri uri) { return null; }
        @Override public Uri insert(Uri uri, ContentValues values) {
            throw new UnsupportedOperationException();
        }
        @Override public int delete(Uri uri, String selection, String[] selectionArgs) {
            throw new UnsupportedOperationException();
        }
        @Override public int update(Uri uri, ContentValues values, String selection,
                String[] selectionArgs) { throw new UnsupportedOperationException(); }
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setTitle(R.string.brightness_cap_title);
        ActionBar bar = getActionBar();
        if (bar != null) bar.setDisplayHomeAsUpEnabled(true);
        // The API 37 edge-to-edge action bar supplies its own adjusted legacy
        // window insets. Explicitly consume them so it cannot hide the first row
        // in an embedded two-pane Settings window.
        View content = findViewById(android.R.id.content);
        content.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets.consumeSystemWindowInsets();
        });
        content.requestApplyInsets();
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
        private SeekBarPreference mLimit;
        private final ContentObserver mObserver = new ContentObserver(
                new Handler(Looper.getMainLooper())) {
            @Override
            public void onChange(boolean selfChange) {
                if (isAdded()) refresh();
            }
        };

        @Override
        public void onCreate(Bundle state) {
            super.onCreate(state);
            Context context = getActivity();
            PreferenceScreen screen = getPreferenceManager().createPreferenceScreen(context);
            setPreferenceScreen(screen);

            mLimit = new SeekBarPreference(context);
            mLimit.setPersistent(false);
            mLimit.setMax(MAX - MIN);
            screen.addPreference(mLimit);
            mLimit.setOnPreferenceChangeListener((p, value) -> {
                int level = MIN + (Integer) value;
                if (!enabled(context) || level < MIN || level > MAX) return false;
                boolean ok = Settings.Global.putInt(context.getContentResolver(), SETTING, level);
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
            getActivity().getContentResolver().registerContentObserver(
                    Settings.Global.getUriFor(SETTING), false, mObserver);
            refresh();
        }

        @Override
        public void onPause() {
            getActivity().getContentResolver().unregisterContentObserver(mObserver);
            super.onPause();
        }

        private void refresh() {
            if (mLimit == null) return;
            Context context = getActivity();
            int level = selected(context);
            mLimit.setEnabled(enabled(context));
            mLimit.setProgress(level - MIN);
            mLimit.setTitle(levelTitle(context, level));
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
