/*
 * Copyright (C) 2026 Faxcon
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.dby.accpair;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.util.Log;
import android.view.InputDevice;
import android.view.KeyEvent;

import com.android.internal.os.DeviceKeyHandler;

/**
 * Loaded by system_server (config_deviceKeyHandlerClasses).
 *
 * The M-Pencil recognises a double tap on its barrel itself and reports it as two F20 presses on
 * its Bluetooth keyboard. Like stock HwPhoneWindowManager, tell note apps about it with a
 * broadcast. What happens next is up to the app; the key itself is passed on as well.
 */
public class PencilKeyHandler implements DeviceKeyHandler {
    private static final String TAG = "PencilKeyHandler";

    private static final String ACTION_BUTTON_DOUBLE_PRESSED =
            "com.huawei.stylus.action.BUTTON_DOUBLE_PRESSED";
    private static final int SCANCODE_F20 = 190;
    private static final int VENDOR_HUAWEI = 0x12d1;
    private static final int PRODUCT_M_PENCIL = 0x10a5;
    private static final long DOUBLE_PRESS_TIMEOUT_NS = 250_000_000L;

    private final Context mContext;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private long mLastSeen;
    private long mFirstPress;

    public PencilKeyHandler(Context context) {
        mContext = context;
    }

    @Override
    public KeyEvent handleKeyEvent(KeyEvent event) {
        if (event.getScanCode() == SCANCODE_F20 && event.getAction() == KeyEvent.ACTION_DOWN
                && event.getRepeatCount() == 0 && isPencil(event.getDevice())
                && isDoublePress(event.getEventTimeNanos())) {
            mHandler.post(this::sendDoublePress);
        }
        return event;
    }

    private static boolean isPencil(InputDevice device) {
        return device != null && device.getVendorId() == VENDOR_HUAWEI
                && device.getProductId() == PRODUCT_M_PENCIL;
    }

    /** Every event arrives twice, before it is queued and before it is dispatched. */
    private synchronized boolean isDoublePress(long time) {
        if (time <= mLastSeen) {
            return false;
        }
        mLastSeen = time;
        if (mFirstPress != 0 && time - mFirstPress < DOUBLE_PRESS_TIMEOUT_NS) {
            mFirstPress = 0;
            return true;
        }
        mFirstPress = time;
        return false;
    }

    private void sendDoublePress() {
        Log.i(TAG, "Pencil double tap");
        mContext.sendBroadcastAsUser(new Intent(ACTION_BUTTON_DOUBLE_PRESSED)
                .addFlags(Intent.FLAG_RECEIVER_FOREGROUND), UserHandle.CURRENT);
    }
}
