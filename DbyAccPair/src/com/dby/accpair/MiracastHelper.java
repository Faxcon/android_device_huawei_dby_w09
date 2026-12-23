/*
 * Copyright (C) 2026 Faxcon
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.dby.accpair;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.display.DisplayManager;
import android.hardware.display.WifiDisplayStatus;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.util.Log;

/**
 * A TV that already runs its Miracast group on a 5 GHz channel is easily missed, because P2P scans
 * dwell there only briefly. wpa_supplicant also reads peers from regular scan results, so run
 * regular scans while the user looks for a display.
 */
class MiracastHelper extends BroadcastReceiver {
    private static final String TAG = "DbyMiracast";
    private static final long SCAN_INTERVAL_MS = 10_000;

    private final Context mContext;
    private final Handler mHandler;
    private final WifiManager mWifi;
    private boolean mScanning;

    private final Runnable mScan = new Runnable() {
        @Override
        public void run() {
            Log.i(TAG, "Extra Wi-Fi scan started: " + mWifi.startScan());
            mHandler.postDelayed(this, SCAN_INTERVAL_MS);
        }
    };

    MiracastHelper(Context context, Handler handler) {
        mContext = context;
        mHandler = handler;
        mWifi = context.getSystemService(WifiManager.class);
    }

    void start() {
        mContext.registerReceiver(this,
                new IntentFilter(DisplayManager.ACTION_WIFI_DISPLAY_STATUS_CHANGED), null,
                mHandler);
    }

    void stop() {
        mContext.unregisterReceiver(this);
        mHandler.removeCallbacks(mScan);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        WifiDisplayStatus status =
                intent.getParcelableExtra(DisplayManager.EXTRA_WIFI_DISPLAY_STATUS);
        // Scans disturb a running connection
        boolean scanning = status != null
                && status.getScanState() == WifiDisplayStatus.SCAN_STATE_SCANNING
                && status.getActiveDisplayState() == WifiDisplayStatus.DISPLAY_STATE_NOT_CONNECTED;
        if (scanning == mScanning) {
            return;
        }
        mScanning = scanning;
        mHandler.removeCallbacks(mScan);
        if (scanning) {
            mHandler.post(mScan);
        }
    }
}
