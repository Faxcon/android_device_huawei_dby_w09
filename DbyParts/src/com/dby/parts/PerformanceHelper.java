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
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemProperties;
import android.provider.Settings;
import android.service.quicksettings.TileService;
import android.util.Log;

/** The performance profile. init applies its CPU part, see rootdir/etc/dby_performance.rc. */
final class PerformanceHelper {
    private static final String TAG = "DbyPerformance";
    private static final String PROPERTY = "persist.sys.dby.perf_profile";

    /** Refresh rates of the panel that the power saving profile can be limited to. */
    static final int[] MAX_RATES = {60, 72, 90, 96, 120};
    private static final int DEFAULT_MAX_RATE = 120;

    // The choices for the power saving profile
    private static final String SETTING_MAX_RATE = "dby_saving_max_hz";
    private static final String SETTING_BATTERY_SAVER = "dby_saving_battery_saver";
    /** The limit in use, 0 without one. Read by RefreshRateCapPlugin in system_server. */
    private static final String SETTING_CAP = "dby_refresh_rate_cap";
    /** Battery Saver was turned on here, so it is turned off here too. */
    private static final String SETTING_SAVER_OWNED = "dby_battery_saver_owned";
    /** Android handles the end of charging first. */
    private static final long UNPLUG_DELAY_MS = 3000;

    /** In the order of the list and of the Quick Settings tile. */
    enum Profile {
        SAVING("saving", R.string.perf_saving, R.string.perf_saving_summary),
        BALANCED("balanced", R.string.perf_balanced, R.string.perf_balanced_summary),
        PERFORMANCE("performance", R.string.perf_performance, R.string.perf_performance_summary);

        final String value;
        final int title;
        final int summary;

        Profile(String value, int title, int summary) {
            this.value = value;
            this.title = title;
            this.summary = summary;
        }

        Profile next() {
            return values()[(ordinal() + 1) % values().length];
        }
    }

    private PerformanceHelper() {}

    static Profile get() {
        String value = SystemProperties.get(PROPERTY);
        for (Profile profile : Profile.values()) {
            if (profile.value.equals(value)) return profile;
        }
        return Profile.BALANCED;
    }

    static void set(Context context, Profile profile) {
        if (profile == get()) return;
        try {
            SystemProperties.set(PROPERTY, profile.value);
            Log.i(TAG, "Profile: " + profile.value);
        } catch (RuntimeException e) {
            Log.e(TAG, "Cannot change the profile", e);
        }
        apply(context);
        TileService.requestListeningState(context,
                new ComponentName(context, PerformanceTileService.class));
    }

    /** Battery Saver cannot be on while charging, so look at it again after that. */
    static void start(Context context) {
        Handler handler = new Handler(Looper.getMainLooper());
        context.registerReceiver(new BroadcastReceiver() {
            @Override
            public void onReceive(Context receiverContext, Intent intent) {
                handler.postDelayed(() -> apply(context), UNPLUG_DELAY_MS);
            }
        }, new IntentFilter(Intent.ACTION_POWER_DISCONNECTED));
    }

    static int getMaxRate(Context context) {
        int rate = getInt(context, SETTING_MAX_RATE, DEFAULT_MAX_RATE);
        for (int allowed : MAX_RATES) {
            if (rate == allowed) return rate;
        }
        return DEFAULT_MAX_RATE;
    }

    static void setMaxRate(Context context, int rate) {
        putInt(context, SETTING_MAX_RATE, rate);
        apply(context);
    }

    static boolean isWithBatterySaver(Context context) {
        return getInt(context, SETTING_BATTERY_SAVER, 0) != 0;
    }

    static void setWithBatterySaver(Context context, boolean on) {
        putInt(context, SETTING_BATTERY_SAVER, on ? 1 : 0);
        apply(context);
    }

    /** The parts of the power saving profile that init does not do. */
    static void apply(Context context) {
        boolean saving = get() == Profile.SAVING;
        putInt(context, SETTING_CAP, saving ? getMaxRate(context) : 0);

        PowerManager power = context.getSystemService(PowerManager.class);
        if (saving && isWithBatterySaver(context)) {
            if (!power.isPowerSaveMode() && power.setPowerSaveModeEnabled(true)) {
                putInt(context, SETTING_SAVER_OWNED, 1);
                Log.i(TAG, "Battery Saver on");
            }
        } else if (getInt(context, SETTING_SAVER_OWNED, 0) != 0
                && power.setPowerSaveModeEnabled(false)) {
            // Fails while charging; Android could turn it on again after that, see start()
            putInt(context, SETTING_SAVER_OWNED, 0);
            Log.i(TAG, "Battery Saver off");
        }
    }

    private static int getInt(Context context, String setting, int def) {
        return Settings.Global.getInt(context.getContentResolver(), setting, def);
    }

    private static void putInt(Context context, String setting, int value) {
        Settings.Global.putInt(context.getContentResolver(), setting, value);
    }
}
