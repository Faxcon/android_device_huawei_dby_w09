/*
 * Copyright (C) 2026 Faxcon
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.dby.accpair;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;
import android.widget.Toast;

import java.util.Locale;

public class AccPairReceiver extends BroadcastReceiver {
    private static final String TAG = "DbyAccPair";
    public static final String ACTION_ACC_PAIR = "com.dby.action.ACC_PAIR";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !ACTION_ACC_PAIR.equals(intent.getAction())) {
            return;
        }
        final String rawMac = intent.getStringExtra("mac");
        final String model = intent.getStringExtra("model");
        final String devno = intent.getStringExtra("devno");

        if (rawMac == null || rawMac.length() != 17) {
            Log.w(TAG, "Ignoring invalid MAC: " + rawMac);
            return;
        }

        final String mac = rawMac.toUpperCase(Locale.ROOT);
        Log.i(TAG, "Received ACC_PAIR: devno=" + devno + " model=" + model + " mac=" + mac);

        final BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null || !adapter.isEnabled()) {
            Log.w(TAG, "Bluetooth adapter unavailable or disabled; cannot pair " + mac);
            return;
        }

        try {
            final BluetoothDevice device = adapter.getRemoteDevice(mac);
            final int bondState = device.getBondState();
            if (bondState == BluetoothDevice.BOND_NONE) {
                Log.i(TAG, "Initiating createBond(TRANSPORT_AUTO) for " + mac);
                final boolean ok = device.createBond(BluetoothDevice.TRANSPORT_AUTO);
                Log.i(TAG, "createBond(" + mac + ") returned " + ok);
                Toast.makeText(context,
                        context.getString(R.string.pairing_accessory, model != null ? model : mac),
                        Toast.LENGTH_SHORT).show();
            } else {
                Log.i(TAG, "Device " + mac + " bondState=" + bondState + " (skipping createBond)");
            }
        } catch (Throwable t) {
            Log.e(TAG, "Failed to initiate bond for " + mac, t);
        }
    }
}
