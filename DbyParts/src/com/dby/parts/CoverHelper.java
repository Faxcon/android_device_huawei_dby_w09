/*
 * Copyright (C) 2026 Faxcon
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.dby.parts;

import android.content.Context;
import android.provider.Settings;
import android.util.Log;
import android.view.InputDevice;

/** Turns off the screen when the cover is closed. */
final class CoverHelper {
    private static final String TAG = "DbyCover";
    /** Name of the input device of the kernel's ak8789 driver. Older kernels do not have it. */
    private static final String COVER_INPUT = "hall_cover";

    // WindowManagerPolicy.WindowManagerFuncs.LID_BEHAVIOR_*
    private static final int LID_BEHAVIOR_NONE = 0;
    private static final int LID_BEHAVIOR_SLEEP = 1;

    private CoverHelper() {}

    /** Whether the kernel reports the cover. */
    static boolean isAvailable() {
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice device = InputDevice.getDevice(id);
            if (device != null && COVER_INPUT.equals(device.getName())) return true;
        }
        return false;
    }

    static boolean isOn(Context context) {
        return Settings.Global.getInt(context.getContentResolver(),
                Settings.Global.LID_BEHAVIOR, LID_BEHAVIOR_NONE) == LID_BEHAVIOR_SLEEP;
    }

    static boolean setOn(Context context, boolean on) {
        Log.i(TAG, "Sleep when the cover is closed: " + on);
        return Settings.Global.putInt(context.getContentResolver(),
                Settings.Global.LID_BEHAVIOR, on ? LID_BEHAVIOR_SLEEP : LID_BEHAVIOR_NONE);
    }
}
