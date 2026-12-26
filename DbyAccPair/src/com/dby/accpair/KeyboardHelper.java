/*
 * Copyright (C) 2026 Faxcon
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.dby.accpair;

import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothHidHost;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.util.Log;

import java.util.ArrayDeque;
import java.util.UUID;

/**
 * The MatePad keyboard forgets which reports it should notify when the link drops, but the
 * Bluetooth stack writes that setting only the first time. Write it again on every connection.
 */
class KeyboardHelper extends BluetoothGattCallback {
    private static final String TAG = "DbyKeyboard";
    // "HUAWEI MatePad Keyboard", or "HUAWEI MatePad Keyb": the short name of its advertising, which
    // Android 15 may keep
    private static final String KEYBOARD_NAME = "matepad key";

    private static final UUID HID_SERVICE = UUID.fromString("00001812-0000-1000-8000-00805f9b34fb");
    private static final UUID HID_REPORT = UUID.fromString("00002a4d-0000-1000-8000-00805f9b34fb");
    private static final UUID CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    private static final long GIVE_UP_MS = 10_000;

    private final Context mContext;
    private final Handler mHandler;
    private final Runnable mGiveUp = () -> close("timeout");
    // Only used on mHandler
    private final ArrayDeque<BluetoothGattDescriptor> mPending = new ArrayDeque<>();
    private BluetoothGatt mGatt;
    private int mWritten;

    private final BroadcastReceiver mReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            BluetoothDevice device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            if (!isKeyboard(device)) {
                return;
            }
            int state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1);
            Log.i(TAG, "HID state " + state);
            if (state == BluetoothProfile.STATE_CONNECTED) {
                connect(device);
            } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                close("keyboard disconnected");
            }
        }
    };

    KeyboardHelper(Context context, Handler handler) {
        mContext = context;
        mHandler = handler;
    }

    void start() {
        mContext.registerReceiver(mReceiver,
                new IntentFilter(BluetoothHidHost.ACTION_CONNECTION_STATE_CHANGED), null, mHandler);
    }

    void stop() {
        mContext.unregisterReceiver(mReceiver);
        mHandler.post(() -> close("service stopped"));
    }

    private static boolean isKeyboard(BluetoothDevice device) {
        String name = device != null ? device.getName() : null;
        return name != null && name.toLowerCase(java.util.Locale.ROOT).contains(KEYBOARD_NAME);
    }

    private void connect(BluetoothDevice device) {
        close(null);
        mWritten = 0;
        mGatt = device.connectGatt(mContext, false, this, BluetoothDevice.TRANSPORT_LE,
                BluetoothDevice.PHY_LE_1M_MASK, mHandler);
        mHandler.postDelayed(mGiveUp, GIVE_UP_MS);
    }

    private void close(String reason) {
        mHandler.removeCallbacks(mGiveUp);
        mPending.clear();
        if (mGatt != null) {
            Log.i(TAG, "Done (" + reason + "), reports enabled: " + mWritten);
            mGatt.close();
            mGatt = null;
        }
    }

    @Override
    public void onConnectionStateChange(BluetoothGatt gatt, int status, int newState) {
        if (gatt != mGatt) {
            return;
        }
        if (newState == BluetoothProfile.STATE_CONNECTED) {
            gatt.discoverServices();
        } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
            close("link lost, status " + status);
        }
    }

    @Override
    public void onServicesDiscovered(BluetoothGatt gatt, int status) {
        if (gatt != mGatt) {
            return;
        }
        for (BluetoothGattService service : gatt.getServices()) {
            if (!HID_SERVICE.equals(service.getUuid())) {
                continue;
            }
            for (BluetoothGattCharacteristic report : service.getCharacteristics()) {
                BluetoothGattDescriptor cccd = report.getDescriptor(CCCD);
                if (HID_REPORT.equals(report.getUuid()) && cccd != null && (report.getProperties()
                        & BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0) {
                    mPending.add(cccd);
                }
            }
        }
        writeNext();
    }

    @Override
    public void onDescriptorWrite(BluetoothGatt gatt, BluetoothGattDescriptor descriptor,
            int status) {
        if (gatt != mGatt) {
            return;
        }
        if (status == BluetoothGatt.GATT_SUCCESS) {
            mWritten++;
        } else {
            Log.w(TAG, "Write failed, status " + status);
        }
        writeNext();
    }

    private void writeNext() {
        BluetoothGattDescriptor cccd;
        while ((cccd = mPending.poll()) != null) {
            cccd.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
            if (mGatt.writeDescriptor(cccd)) {
                return;
            }
            Log.w(TAG, "Write not accepted");
        }
        close("finished");
    }
}
