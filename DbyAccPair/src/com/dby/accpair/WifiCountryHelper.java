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
import android.icu.util.TimeZone;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.util.Log;

/**
 * Android learns the Wi-Fi country from the mobile network. This tablet has none, and without a
 * country the hotspot is limited to 2.4 GHz. Use the country of the time zone instead.
 */
class WifiCountryHelper extends BroadcastReceiver {
    private static final String TAG = "DbyWifiCountry";

    private final Context mContext;
    private final Handler mHandler;

    WifiCountryHelper(Context context, Handler handler) {
        mContext = context;
        mHandler = handler;
    }

    void start() {
        mContext.registerReceiver(this, new IntentFilter(Intent.ACTION_TIMEZONE_CHANGED), null,
                mHandler);
        mHandler.post(this::update);
    }

    void stop() {
        mContext.unregisterReceiver(this);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        update();
    }

    private void update() {
        String zone = java.util.TimeZone.getDefault().getID();
        String country;
        try {
            country = TimeZone.getRegion(zone);
        } catch (IllegalArgumentException e) {
            country = "";
        }
        // "001" (world) for zones like UTC
        if (!country.matches("[A-Z]{2}")) {
            Log.i(TAG, "No country for " + zone);
            return;
        }
        WifiManager wifi = mContext.getSystemService(WifiManager.class);
        if (!country.equals(wifi.getCountryCode())) {
            Log.i(TAG, "Setting default country " + country);
            wifi.setDefaultCountryCode(country);
        }
    }
}
