/*
 * Copyright (C) 2026 Faxcon
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.dby.accpair;

import android.app.ActionBar;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Point;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.RemoteException;
import android.preference.CheckBoxPreference;
import android.preference.ListPreference;
import android.preference.Preference;
import android.preference.PreferenceCategory;
import android.preference.PreferenceFragment;
import android.preference.PreferenceScreen;
import android.preference.SeekBarPreference;
import android.preference.SwitchPreference;
import android.provider.Settings;
import android.util.Log;
import android.view.MenuItem;

import java.text.NumberFormat;

/**
 * Settings > Display: resolution and display size of the screen.
 * A change starts this activity again.
 */
public class ResolutionActivity extends Activity {
    private static final String TAG = "DbyResolution";

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private AlertDialog mDialog;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setTitle(R.string.resolution_title);
        ActionBar bar = getActionBar();
        if (bar != null) bar.setDisplayHomeAsUpEnabled(true);
        // Newer versions draw windows behind the system bars
        findViewById(android.R.id.content).setFitsSystemWindows(true);
        if (savedInstanceState == null) {
            getFragmentManager().beginTransaction()
                    .replace(android.R.id.content, new ResolutionFragment()).commit();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateDialog();
    }

    @Override
    protected void onPause() {
        super.onPause();
        mHandler.removeCallbacksAndMessages(null);
        closeDialog();
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() != android.R.id.home) return super.onOptionsItemSelected(item);
        finish();
        return true;
    }

    private void closeDialog() {
        if (mDialog != null) mDialog.dismiss();
        mDialog = null;
    }

    /** Asks to confirm a change while the countdown runs. */
    private void updateDialog() {
        mHandler.removeCallbacksAndMessages(null);
        if (!ResolutionHelper.isPending(this)) {
            closeDialog();
            return;
        }
        String message = getString(R.string.resolution_revert_in,
                ResolutionHelper.getSecondsLeft());
        if (mDialog == null) {
            mDialog = new AlertDialog.Builder(this)
                    .setTitle(R.string.resolution_confirm)
                    .setMessage(message)
                    .setCancelable(false)
                    .setPositiveButton(R.string.resolution_keep,
                            (dialog, which) -> ResolutionHelper.confirm(this))
                    .setNegativeButton(R.string.resolution_revert,
                            (dialog, which) -> ResolutionHelper.undo(getApplicationContext()))
                    .show();
        } else {
            mDialog.setMessage(message);
        }
        mHandler.postDelayed(this::updateDialog, 500);
    }

    public static class ResolutionFragment extends PreferenceFragment {
        private Point[] mOptions;
        private CheckBoxPreference[] mInternal;
        private SeekBarPreference mSize;

        @Override
        public void onCreate(Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            PreferenceScreen screen = getPreferenceManager().createPreferenceScreen(getActivity());
            setPreferenceScreen(screen);
            try {
                mOptions = ResolutionHelper.getOptions();
            } catch (RemoteException e) {
                Log.e(TAG, "Cannot read the resolutions", e);
                return;
            }

            int count = mOptions.length;
            CharSequence[] names = new CharSequence[count + 1];
            CharSequence[] values = new CharSequence[count + 1];
            names[0] = getText(R.string.resolution_same);
            values[0] = "";
            mInternal = new CheckBoxPreference[count];
            PreferenceCategory group = null;
            String groupRatio = null;
            for (int i = 0; i < count; i++) {
                Point option = mOptions[i];
                names[i + 1] = ResolutionHelper.describeWithRatio(option);
                values[i + 1] = ResolutionHelper.format(option);

                String ratio = ResolutionHelper.getRatio(option);
                if (!ratio.equals(groupRatio)) {
                    group = addGroup(screen, getText(R.string.resolution_internal)
                            + " · " + ratio);
                    groupRatio = ratio;
                }
                String name = ResolutionHelper.describe(option);
                CheckBoxPreference item = new CheckBoxPreference(getActivity());
                item.setPersistent(false);
                item.setWidgetLayoutResource(R.layout.preference_widget_radio);
                item.setTitle(i == 0 ? getString(R.string.resolution_default, name) : name);
                item.setOnPreferenceChangeListener((preference, value) -> {
                    setInternal(option);
                    return false; // updateInternal() shows what was really set
                });
                group.addPreference(item);
                mInternal[i] = item;
            }

            group = addGroup(screen, getText(R.string.resolution_size));
            mSize = new SeekBarPreference(getActivity());
            mSize.setPersistent(false);
            mSize.setMax((ResolutionHelper.MAX_PERCENT - ResolutionHelper.MIN_PERCENT)
                    / ResolutionHelper.PERCENT_STEP);
            mSize.setOnPreferenceChangeListener((preference, value) -> setSize((Integer) value));
            group.addPreference(mSize);

            group = addGroup(screen, getText(R.string.resolution_external));
            ListPreference external = new ListPreference(getActivity());
            external.setPersistent(false);
            external.setTitle(R.string.resolution_title);
            external.setDialogTitle(R.string.resolution_external);
            external.setEntries(names);
            external.setEntryValues(values);
            external.setSummary("%s");
            String chosen = Settings.Global.getString(getActivity().getContentResolver(),
                    ResolutionHelper.SETTING_EXTERNAL);
            external.setValueIndex(Math.max(0, external.findIndexOfValue(chosen)));
            external.setOnPreferenceChangeListener((preference, value) ->
                    setExternal(ResolutionHelper.SETTING_EXTERNAL, (String) value));
            group.addPreference(external);

            SwitchPreference fit = new SwitchPreference(getActivity());
            fit.setPersistent(false);
            fit.setTitle(R.string.resolution_fit);
            fit.setSummary(R.string.resolution_fit_summary);
            fit.setChecked(Settings.Global.getInt(getActivity().getContentResolver(),
                    ResolutionHelper.SETTING_FIT, 0) != 0);
            fit.setOnPreferenceChangeListener((preference, value) ->
                    setExternal(ResolutionHelper.SETTING_FIT, (Boolean) value ? "1" : "0"));
            group.addPreference(fit);

            Preference note = new Preference(getActivity());
            note.setSummary(R.string.resolution_note);
            note.setSelectable(false);
            screen.addPreference(note);
        }

        @Override
        public void onResume() {
            super.onResume();
            updateInternal();
            updateSize();
        }

        private PreferenceCategory addGroup(PreferenceScreen screen, CharSequence title) {
            PreferenceCategory group = new PreferenceCategory(getActivity());
            group.setTitle(title);
            screen.addPreference(group);
            return group;
        }

        private void updateInternal() {
            if (mInternal == null) return;
            try {
                Point size = ResolutionHelper.getInternalSize(getActivity());
                for (int i = 0; i < mOptions.length; i++) {
                    mInternal[i].setChecked(mOptions[i].equals(size));
                }
            } catch (RemoteException e) {
                Log.e(TAG, "Cannot read the resolution", e);
            }
        }

        private void setInternal(Point size) {
            try {
                ResolutionHelper.setInternalSize(getActivity(), size);
            } catch (RemoteException e) {
                Log.e(TAG, "Cannot change the resolution", e);
            }
            updateInternal();
            ((ResolutionActivity) getActivity()).updateDialog();
        }

        private void updateSize() {
            if (mSize == null) return;
            try {
                int percent = ResolutionHelper.getSizePercent(getActivity());
                mSize.setTitle(NumberFormat.getPercentInstance().format(percent / 100.0));
                mSize.setProgress(Math.round((float) (percent - ResolutionHelper.MIN_PERCENT)
                        / ResolutionHelper.PERCENT_STEP));
            } catch (RemoteException e) {
                Log.e(TAG, "Cannot read the display size", e);
            }
        }

        private boolean setSize(int step) {
            Context context = getActivity().getApplicationContext();
            int percent = ResolutionHelper.MIN_PERCENT + step * ResolutionHelper.PERCENT_STEP;
            // After the bar has its new value: the change starts the activity again
            new Handler(Looper.getMainLooper()).post(() -> {
                try {
                    ResolutionHelper.setSizePercent(context, percent);
                } catch (RemoteException | RuntimeException e) {
                    Log.e(TAG, "Cannot change the display size", e);
                }
            });
            return true;
        }

        private boolean setExternal(String setting, String value) {
            Context context = getActivity().getApplicationContext();
            if (!Settings.Global.putString(context.getContentResolver(), setting, value)) {
                return false;
            }
            // After this preference has its new value: the change may start the activity again
            new Handler(Looper.getMainLooper()).post(() -> ResolutionHelper.update(context));
            return true;
        }
    }
}
