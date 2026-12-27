/*
 * Copyright (C) 2026 Faxcon
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.dby.accpair;

import android.app.Application;
import android.content.Intent;
import android.util.Log;

public class AccPairApp extends Application {
    private static final String TAG = "DbyAccPair";

    @Override
    public void onCreate() {
        super.onCreate();
        Log.i(TAG, "AccPairApp starting PencilService");
        startService(new Intent(this, PencilService.class));
        ResolutionHelper.start(this);
        PanelStretch.recover(this);
    }
}
