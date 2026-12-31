/*
 * Copyright (C) 2026 Faxcon
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.dby.parts;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

public class BootReceiver extends BroadcastReceiver {
    private static final String TAG = "DbyParts";

    @Override
    public void onReceive(Context context, Intent intent) {
        Log.i(TAG, "BootReceiver triggered: " + (intent != null ? intent.getAction() : "null"));
        context.startService(new Intent(context, PencilService.class));
        if (intent != null && Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            PerformanceHelper.apply(context);
        }
    }
}
