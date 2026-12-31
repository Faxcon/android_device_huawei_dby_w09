/*
 * Copyright (C) 2026 Faxcon
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.dby.parts;

import android.app.Application;
import android.content.Intent;
import android.provider.Settings;
import android.util.Log;

public class PartsApp extends Application {
    private static final String TAG = "DbyParts";
    // Settings.System.MIN_REFRESH_RATE, which is hidden
    private static final String MIN_REFRESH_RATE = "min_refresh_rate";
    private static final float DEFAULT_MIN_REFRESH_RATE = 24f;

    @Override
    public void onCreate() {
        super.onCreate();
        Log.i(TAG, "PartsApp starting PencilService");
        startService(new Intent(this, PencilService.class));
        ResolutionHelper.start(this);
        PerformanceHelper.start(this);
        setDefaultMinRefreshRate();
    }

    /**
     * The panel also has 12 Hz, but it flickers slightly there. Keep it off until somebody asks
     * for it: write the minimum only if it was never set, so that the choice of the user stays.
     */
    private void setDefaultMinRefreshRate() {
        if (Settings.System.getString(getContentResolver(), MIN_REFRESH_RATE) == null) {
            Settings.System.putFloat(getContentResolver(), MIN_REFRESH_RATE,
                    DEFAULT_MIN_REFRESH_RATE);
            Log.i(TAG, "Minimum refresh rate set to " + DEFAULT_MIN_REFRESH_RATE);
        }
    }
}
