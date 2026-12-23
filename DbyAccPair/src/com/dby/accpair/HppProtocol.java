/*
 * Copyright (C) 2026 Faxcon
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.dby.accpair;

import android.util.Log;

import java.util.Arrays;

/**
 * Exact BLE GATT HPP protocol framing reverse-engineered from stock HO4
 * HwBluetoothPencilManager.apk (HppHelper.java / Utils.java).
 */
final class HppProtocol {
    private static final String TAG = "DbyPencilHpp";

    private HppProtocol() {}

    static byte[] hexStrToByteArray(String hex) {
        if (hex == null || hex.isEmpty()) return new byte[0];
        String s = hex.trim();
        if ((s.length() % 2) == 1) {
            s = "0" + s;
        }
        byte[] out = new byte[s.length() / 2];
        try {
            for (int i = 0; i < out.length; i++) {
                out[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
            }
        } catch (NumberFormatException e) {
            Log.w(TAG, "hexStrToByteArray error for '" + hex + "'");
        }
        return out;
    }

    /** HppHelper.setFrequency (eventClass == 1): 5 bytes [0x40, 0x03, code, p0_dec, p1_dec] */
    static byte[] encodeSetFrequency(int eventCode, String extraInfo) {
        if (extraInfo == null) return null;
        String[] parts = extraInfo.split(",");
        if (parts.length < 2) {
            Log.w(TAG, "setFrequency: invalid extraInfo=" + extraInfo);
            return null;
        }
        byte[] buf = new byte[5];
        buf[0] = 0x40;
        buf[1] = 0x03;
        buf[2] = (byte) eventCode;
        try {
            buf[3] = (byte) Integer.parseInt(parts[0].trim(), 10);
            buf[4] = (byte) Integer.parseInt(parts[1].trim(), 10);
        } catch (NumberFormatException e) {
            Log.e(TAG, "setFrequency: parse error extraInfo=" + extraInfo);
            return null;
        }
        return buf;
    }

    /** HppHelper.setTpParam (eventClass == 2): 17 bytes [0x53, 0x0f, ...] */
    static byte[] encodeSetTpParam(int eventCode, String extraInfo) {
        byte[] buf = new byte[17];
        Arrays.fill(buf, (byte) 0);
        buf[0] = 0x53; // HPP_CMD_TP_PARAM (83)
        buf[1] = 0x0f; // 15
        buf[12] = 0x1a;
        buf[13] = 0x41;

        if (eventCode == 1) {
            buf[15] = 0;
        } else if (eventCode == 2) {
            buf[15] = 1;
        } else if (eventCode == 4) {
            buf[15] = 2;
        } else {
            Log.w(TAG, "setTpParam: unknown tp type " + eventCode);
            return null;
        }

        if (extraInfo != null && extraInfo.length() > 2) {
            String[] parts = extraInfo.split(",");
            if (parts.length < 7 || !parseIncellTpParam(buf, parts)) {
                Log.w(TAG, "setTpParam: invalid param, using defaults: " + extraInfo);
            }
        } else if (extraInfo != null && extraInfo.length() == 2) {
            byte[] b = hexStrToByteArray(extraInfo);
            if (b.length >= 1) buf[16] = b[0];
        }
        return buf;
    }

    private static boolean parseIncellTpParam(byte[] buf, String[] parts) {
        byte[] p0 = hexStrToByteArray(parts[0]);
        byte[] p1 = hexStrToByteArray(parts[1]);
        byte[] p2 = hexStrToByteArray(parts[2]);
        byte[] p3 = hexStrToByteArray(parts[3]);
        byte[] p4 = hexStrToByteArray(parts[4]);
        byte[] p5 = hexStrToByteArray(parts[5]);
        if (p0.length != 2 || p1.length != 2 || p2.length != 2 ||
                p3.length < 1 || p4.length != 2 || p5.length != 2) {
            return false;
        }
        buf[6] = p0[1];
        buf[7] = p0[0];
        buf[8] = p1[1];
        buf[9] = p1[0];
        buf[10] = p2[1];
        buf[11] = p2[0];
        buf[2] = p4[1];
        buf[3] = p4[0];
        buf[4] = p5[1];
        buf[5] = p5[0];
        buf[16] = p3[0];
        if (parts.length > 7) {
            byte[] p7 = hexStrToByteArray(parts[7]);
            if (p7.length == 2) {
                buf[12] = p7[1];
                buf[13] = p7[0];
            }
        }
        try {
            buf[14] = (byte) Integer.parseInt(parts[6].trim(), 16);
        } catch (NumberFormatException e) {
            return false;
        }
        return true;
    }

    /** HppHelper.setTpBrightState (eventClass == 3): 4 bytes [0x59, 0x02, state&3, state&4] */
    static byte[] encodeSetTpBrightState(int state) {
        return new byte[] {
                0x59,
                0x02,
                (byte) (state & 3),
                (byte) (state & 4)
        };
    }

    static byte[] encodeTpEvent(int eventClass, int eventCode, String extraInfo) {
        switch (eventClass) {
            case 1: return encodeSetFrequency(eventCode, extraInfo);
            case 2: return encodeSetTpParam(eventCode, extraInfo);
            case 3: return encodeSetTpBrightState(eventCode);
            default: return null;
        }
    }

    /**
     * HwPencilController.onGetChargingState: [0x2d, 0x04, 0x01, len, state], state 0 = not charging.
     * Returns null for any other packet.
     */
    static Boolean parseChargingState(byte[] data) {
        if (data == null || data.length < 5 || data[0] != 0x2d || data[1] != 0x04
                || data[2] != 0x01) {
            return null;
        }
        return data[4] != 0;
    }

    /**
     * MbbHelper.sendTimestamp: [0x2d, 0x03, 0x01, 6, 48-bit big-endian ms, 0x02, 2, sign, tz / 15 min].
     */
    static byte[] encodeTimestamp(long nowMs, int tzOffsetMin) {
        byte[] buf = new byte[14];
        buf[0] = 0x2d;
        buf[1] = 0x03;
        buf[2] = 0x01;
        buf[3] = 0x06;
        for (int i = 0; i < 6; i++) {
            buf[4 + i] = (byte) (nowMs >>> (8 * (5 - i)));
        }
        buf[10] = 0x02;
        buf[11] = 0x02;
        buf[12] = (byte) (tzOffsetMin > 0 ? 0 : 1);
        buf[13] = (byte) Math.abs(tzOffsetMin / 15);
        return buf;
    }

    /** MbbHelper.sendGetDeviceInfoCmd: hardware version (3), software version (7), serial number (9). */
    static byte[] encodeGetDeviceInfo() {
        return new byte[] {0x01, 0x07, 0x03, 0x01, 0x07, 0x01, 0x09, 0x01};
    }

    /** MbbHelper.sendSupportFeature: whether the host supports Huawei multi-screen. */
    static byte[] encodeSupportFeature(boolean multiScreen) {
        return new byte[] {0x2d, 0x06, 0x01, 0x01, (byte) (multiScreen ? 1 : 0)};
    }

    static String toHex(byte[] data) {
        if (data == null) return "null";
        StringBuilder sb = new StringBuilder(data.length * 3);
        for (byte b : data) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(String.format("%02x", b & 0xff));
        }
        return sb.toString();
    }
}
