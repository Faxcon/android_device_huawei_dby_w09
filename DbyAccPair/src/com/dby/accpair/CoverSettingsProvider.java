/*
 * Copyright (C) 2026 Faxcon
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.dby.accpair;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.provider.Settings;
import android.util.Log;
import android.view.InputDevice;

import com.android.settingslib.drawer.EntryController;
import com.android.settingslib.drawer.SwitchController;
import com.android.settingslib.drawer.SwitchesProvider;

import java.util.Collections;
import java.util.List;

/** Settings > Display: turn off the screen when the cover is closed. */
public class CoverSettingsProvider extends SwitchesProvider {
    private static final String TAG = "DbyCover";
    private static final String CATEGORY_DISPLAY = "com.android.settings.category.ia.display";
    /** Name of the input device of the kernel's ak8789 driver. Older kernels do not have it. */
    private static final String COVER_INPUT = "hall_cover";

    // WindowManagerPolicy.WindowManagerFuncs.LID_BEHAVIOR_*
    private static final int LID_BEHAVIOR_NONE = 0;
    private static final int LID_BEHAVIOR_SLEEP = 1;

    /** Shows the setting only if the kernel reports the cover. */
    static void updateVisibility(Context context) {
        boolean found = false;
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice device = InputDevice.getDevice(id);
            if (device != null && COVER_INPUT.equals(device.getName())) {
                found = true;
                break;
            }
        }
        Log.i(TAG, "Cover switch found: " + found);
        context.getPackageManager().setComponentEnabledSetting(
                new ComponentName(context, CoverSettingsProvider.class),
                found ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                        : PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP);
    }

    @Override
    protected List<SwitchController> createSwitchControllers() {
        return Collections.singletonList(new CoverController());
    }

    private final class CoverController extends SwitchController {
        @Override
        public String getSwitchKey() {
            return "dby_cover_sleep";
        }

        @Override
        protected EntryController.MetaData getMetaData() {
            // Android 15: the MetaData setters return EntryController.MetaData, so a
            // SwitchController.MetaData cannot be built by chaining them.
            EntryController.MetaData metaData = new EntryController.MetaData(CATEGORY_DISPLAY);
            metaData.setTitle(R.string.cover_sleep_title);
            metaData.setSummary(R.string.cover_sleep_summary);
            return metaData;
        }

        @Override
        protected boolean isChecked() {
            return Settings.Global.getInt(getContext().getContentResolver(),
                    Settings.Global.LID_BEHAVIOR, LID_BEHAVIOR_NONE) == LID_BEHAVIOR_SLEEP;
        }

        @Override
        protected boolean onCheckedChanged(boolean checked) {
            Log.i(TAG, "Sleep when the cover is closed: " + checked);
            return Settings.Global.putInt(getContext().getContentResolver(),
                    Settings.Global.LID_BEHAVIOR,
                    checked ? LID_BEHAVIOR_SLEEP : LID_BEHAVIOR_NONE);
        }

        @Override
        protected String getErrorMessage(boolean attemptedChecked) {
            return null;
        }
    }
}
