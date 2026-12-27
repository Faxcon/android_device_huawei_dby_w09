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
import android.preference.Preference;
import android.preference.PreferenceCategory;
import android.preference.PreferenceFragment;
import android.preference.PreferenceScreen;
import android.preference.SeekBarPreference;
import android.preference.SwitchPreference;
import android.widget.Toast;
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
            ResolutionFragment fragment = (ResolutionFragment)
                    getFragmentManager().findFragmentById(android.R.id.content);
            if (fragment != null && fragment.isResumed()) {
                fragment.updateInternal();
                fragment.updateSize();
            }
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
        private SwitchPreference mStretch;
        private AlertDialog mTrial;
        private final Handler mUi = new Handler(Looper.getMainLooper());
        private final Runnable mRefresh = new Runnable() {
            @Override public void run() {
                if (!isResumed()) return;
                if (!PanelStretch.pending() && mTrial != null) {
                    mTrial.dismiss();
                    mTrial = null;
                }
                updateInternal();
                if (PanelStretch.enabled()) mUi.postDelayed(this, 750);
            }
        };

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
            Preference reset = new Preference(getActivity());
            reset.setTitle(R.string.resolution_reset);
            reset.setSummary(getString(R.string.resolution_reset_summary,
                    ResolutionHelper.describe(mOptions[0])));
            reset.setOnPreferenceClickListener(pref -> {
                setInternal(mOptions[0], true);
                return true;
            });
            screen.addPreference(reset);
            mInternal = new CheckBoxPreference[count];
            PreferenceCategory group = null;
            String groupRatio = null;
            for (int i = 0; i < count; i++) {
                Point option = mOptions[i];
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
                    setInternal(option, false);
                    return false; // updateInternal() shows what was really set
                });
                group.addPreference(item);
                mInternal[i] = item;
            }

            if (PanelStretch.available()) {
                mStretch = new SwitchPreference(getActivity());
                mStretch.setPersistent(false);
                mStretch.setTitle(R.string.resolution_stretch);
                mStretch.setSummary(R.string.resolution_stretch_summary);
                mStretch.setOnPreferenceChangeListener((pref, value) -> {
                    if (!(Boolean) value) return PanelStretch.stop();
                    if (!PanelStretch.begin(getActivity())) {
                        Toast.makeText(getActivity(), R.string.stretch_failure,
                                Toast.LENGTH_LONG).show();
                        return false;
                    }
                    mTrial = new AlertDialog.Builder(getActivity())
                            .setTitle(R.string.resolution_stretch)
                            .setMessage(R.string.stretch_trial)
                            .setPositiveButton(R.string.resolution_keep,
                                    (dialog, which) -> PanelStretch.confirm())
                            .setNegativeButton(R.string.resolution_revert,
                                    (dialog, which) -> { PanelStretch.stop(); updateInternal(); })
                            .setOnCancelListener(dialog -> { PanelStretch.stop(); updateInternal(); })
                            .show();
                    mUi.removeCallbacks(mRefresh);
                    mUi.postDelayed(mRefresh, 750);
                    return true;
                });
                group.addPreference(mStretch);
            }

            group = addGroup(screen, getText(R.string.resolution_size));
            mSize = new SeekBarPreference(getActivity());
            mSize.setPersistent(false);
            mSize.setMax((ResolutionHelper.MAX_PERCENT - ResolutionHelper.MIN_PERCENT)
                    / ResolutionHelper.PERCENT_STEP);
            mSize.setOnPreferenceChangeListener((preference, value) -> setSize((Integer) value));
            group.addPreference(mSize);

            Preference note = new Preference(getActivity());
            note.setSummary(R.string.resolution_note);
            note.setSelectable(false);
            screen.addPreference(note);
        }

        @Override
        public void onResume() {
            super.onResume();
            if (PanelStretch.enabled()) mUi.postDelayed(mRefresh, 750);
            updateInternal();
            updateSize();
        }

        @Override
        public void onPause() {
            mUi.removeCallbacks(mRefresh);
            if (PanelStretch.pending()) PanelStretch.stop();
            if (mTrial != null) mTrial.dismiss();
            mTrial = null;
            super.onPause();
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
                Point size = ResolutionHelper.getCurrentSize();
                if (mStretch != null) {
                    boolean wide = "16:9".equals(ResolutionHelper.getRatio(size));
                    mStretch.setEnabled(wide && !ResolutionHelper.isPending(getActivity()));
                    mStretch.setChecked(wide && PanelStretch.enabled());
                }
                for (int i = 0; i < mOptions.length; i++) {
                    mInternal[i].setChecked(mOptions[i].equals(size));
                }
            } catch (RemoteException e) {
                Log.e(TAG, "Cannot read the resolution", e);
            }
        }

        private void setInternal(Point size, boolean reset) {
            try {
                ResolutionHelper.tryOut(getActivity().getApplicationContext(), size, reset);
            } catch (RemoteException e) {
                Log.e(TAG, "Cannot change the resolution", e);
            }
            updateInternal();
            updateSize();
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
    }
}
