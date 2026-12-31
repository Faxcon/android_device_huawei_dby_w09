/*
 * Copyright (C) 2026 Faxcon
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.dby.parts;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.audiofx.AudioEffect;
import android.os.Handler;
import android.provider.Settings;
import android.util.Log;

import java.util.UUID;

/** Keeps the Histen effect of the audio HAL on the music output while the setting is on. */
final class HistenHelper {
    private static final String TAG = "DbyHisten";
    static final String SETTING = "dby_histen";
    static final String SETTING_HEADPHONE_MODE = "dby_histen_headphone_mode";
    static final String SETTING_HEADPHONE_FIELD = "dby_histen_headphone_field";
    static final int DEFAULT_HEADPHONE_MODE = 0;
    static final int DEFAULT_HEADPHONE_FIELD = 1;

    // Same as in histen/HistenEffect.cpp
    private static final UUID TYPE = UUID.fromString("09e8ede0-ddde-11db-b4f6-0002a5d5c51b");
    private static final UUID EFFECT = UUID.fromString("2b9d6e52-7c84-4d0e-8f3a-51c0d7e4b902");
    private static final int PARAM_VOLUME = 0;
    private static final int PARAM_HEADPHONE_MODE = 1;
    private static final int PARAM_HEADPHONE_FIELD = 2;
    private static final int OUTPUT_MIX = 0;
    private static final float MIN_DB = -96f;

    private final Context mContext;
    private final Handler mHandler;
    private final AudioManager mAudio;
    private final ContentObserver mObserver;
    private boolean mStarted;
    private AudioEffect mEffect;

    private final BroadcastReceiver mVolumeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent.getIntExtra(AudioManager.EXTRA_VOLUME_STREAM_TYPE, -1)
                    == AudioManager.STREAM_MUSIC) {
                sendVolume();
            }
        }
    };

    private final AudioManager.AudioServerStateCallback mServerCallback =
            new AudioManager.AudioServerStateCallback() {
                @Override
                public void onAudioServerUp() {
                    Log.i(TAG, "Audio server restarted");
                    release();
                    update();
                }
            };

    HistenHelper(Context context, Handler handler) {
        mContext = context;
        mHandler = handler;
        mAudio = context.getSystemService(AudioManager.class);
        mObserver = new ContentObserver(handler) {
            @Override
            public void onChange(boolean selfChange) {
                update();
            }
        };
    }

    void start() {
        mHandler.post(() -> {
            boolean available = isAvailable();
            Log.i(TAG, "Effect found: " + available);
            setVisible(available);
            if (!available) return;
            for (String setting : new String[] {
                    SETTING, SETTING_HEADPHONE_MODE, SETTING_HEADPHONE_FIELD}) {
                mContext.getContentResolver().registerContentObserver(
                        Settings.Global.getUriFor(setting), false, mObserver);
            }
            mAudio.setAudioServerStateCallback(mHandler::post, mServerCallback);
            IntentFilter filter = new IntentFilter(AudioManager.VOLUME_CHANGED_ACTION);
            filter.addAction(AudioManager.STREAM_DEVICES_CHANGED_ACTION);
            mContext.registerReceiver(mVolumeReceiver, filter, null, mHandler);
            mStarted = true;
            update();
        });
    }

    void stop() {
        mContext.getContentResolver().unregisterContentObserver(mObserver);
        mAudio.clearAudioServerStateCallback();
        mHandler.post(() -> {
            if (mStarted) mContext.unregisterReceiver(mVolumeReceiver);
            mStarted = false;
            release();
        });
    }

    static boolean isOn(Context context) {
        return Settings.Global.getInt(context.getContentResolver(), SETTING, 0) != 0;
    }

    static boolean setOn(Context context, boolean on) {
        return Settings.Global.putInt(context.getContentResolver(), SETTING, on ? 1 : 0);
    }

    private void setVisible(boolean visible) {
        for (Class<?> component : new Class<?>[] {
                HistenHeadphonesActivity.class, HistenTileService.class}) {
            mContext.getPackageManager().setComponentEnabledSetting(
                    new ComponentName(mContext, component),
                    visible ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                            : PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP);
        }
    }

    static boolean isAvailable() {
        AudioEffect.Descriptor[] effects = AudioEffect.queryEffects();
        if (effects == null) return false;
        for (AudioEffect.Descriptor effect : effects) {
            if (EFFECT.equals(effect.uuid)) return true;
        }
        return false;
    }

    private void update() {
        boolean on = isOn(mContext);
        if (on == (mEffect != null)) {
            sendHeadphones();
            return;
        }
        if (!on) {
            release();
            return;
        }
        try {
            mEffect = new AudioEffect(TYPE, EFFECT, 0 /* priority */, OUTPUT_MIX);
            sendVolume();
            sendHeadphones();
            Log.i(TAG, "On, result " + mEffect.setEnabled(true));
        } catch (RuntimeException e) {
            Log.e(TAG, "Cannot turn on Histen", e);
            release();
        }
    }

    /** Histen has a tuning for each range of the volume. */
    private void sendVolume() {
        if (mEffect == null) return;
        float db = mAudio.getStreamVolumeDb(AudioManager.STREAM_MUSIC,
                mAudio.getStreamVolume(AudioManager.STREAM_MUSIC),
                AudioDeviceInfo.TYPE_BUILTIN_SPEAKER);
        db = Math.max(MIN_DB, Math.min(0f, db));
        int result = mEffect.setParameter(PARAM_VOLUME, Math.round(db * 100));
        Log.i(TAG, "Volume " + db + " dB, result " + result);
    }

    private void sendHeadphones() {
        if (mEffect == null) return;
        int mode = Settings.Global.getInt(mContext.getContentResolver(),
                SETTING_HEADPHONE_MODE, DEFAULT_HEADPHONE_MODE);
        int field = Settings.Global.getInt(mContext.getContentResolver(),
                SETTING_HEADPHONE_FIELD, DEFAULT_HEADPHONE_FIELD);
        Log.i(TAG, "Headphones: mode " + mode + ", field " + field + ", result "
                + mEffect.setParameter(PARAM_HEADPHONE_MODE, mode) + " "
                + mEffect.setParameter(PARAM_HEADPHONE_FIELD, field));
    }

    private void release() {
        if (mEffect == null) return;
        mEffect.release();
        mEffect = null;
        Log.i(TAG, "Off");
    }
}
