// SPDX-FileCopyrightText: The LineageOS Project
// SPDX-License-Identifier: Apache-2.0

package com.android.server.display.plugin;

import android.content.Context;
import android.database.ContentObserver;
import android.hardware.display.BrightnessInfo;
import android.hardware.display.DisplayManager;
import android.hardware.display.DisplayManagerInternal;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.MathUtils;
import android.util.Slog;
import android.view.Display;

import com.android.internal.display.BrightnessUtils;
import com.android.server.LocalServices;
import com.android.server.display.DisplayDeviceConfig;

import java.io.PrintWriter;
import java.util.List;
import java.util.Set;

public final class PluginsProviderImpl implements PluginsProvider {
    @Override
    public List<Plugin> getPlugins(Context context, PluginStorage storage,
            PluginManager.PluginProviderDependencies dependencies,
            Set<PluginType<?>> enabledTypes) {
        Plugin refreshRate = new RefreshRateCapPlugin(context);
        if (!enabledTypes.contains(PluginType.MAX_BRIGHTNESS_CAP_OVERRIDE)) {
            return List.of(refreshRate);
        }
        return List.of(new BrightnessCapPlugin(context, dependencies), refreshRate);
    }

    private static final class BrightnessCapPlugin implements Plugin {
        private static final String TAG = "DbyBrightnessCap";
        private static final String SETTING = "dby_brightness_cap_percent";
        private static final int DEFAULT_SETTING = -70;

        private final Context mContext;
        private final PluginManager.PluginProviderDependencies mDependencies;
        private final Handler mHandler = new Handler(Looper.getMainLooper());
        private DisplayManager mDisplayManager;
        private DisplayManagerInternal mDisplayManagerInternal;
        private volatile String mAppliedDisplay;
        private volatile float mAppliedCap = 1f;
        private boolean mStarted;

        BrightnessCapPlugin(Context context,
                PluginManager.PluginProviderDependencies dependencies) {
            mContext = context;
            mDependencies = dependencies;
        }

        @Override
        public void onBootCompleted() {
            mHandler.post(() -> {
                if (mStarted) return;
                mStarted = true;
                try {
                    mDisplayManager = mContext.getSystemService(DisplayManager.class);
                    mDisplayManagerInternal = LocalServices.getService(DisplayManagerInternal.class);
                    if (mDisplayManager == null || mDisplayManagerInternal == null) {
                        Slog.e(TAG, "Display services unavailable");
                        return;
                    }
                    mContext.getContentResolver().registerContentObserver(
                            Settings.Global.getUriFor(SETTING), false,
                            new ContentObserver(mHandler) {
                                @Override
                                public void onChange(boolean selfChange) {
                                    apply();
                                }
                            });
                    mDisplayManager.registerDisplayListener(new DisplayManager.DisplayListener() {
                        @Override
                        public void onDisplayAdded(int id) {
                            if (id == Display.DEFAULT_DISPLAY) apply();
                        }

                        @Override
                        public void onDisplayRemoved(int id) {
                            if (id == Display.DEFAULT_DISPLAY) apply();
                        }

                        @Override
                        public void onDisplayChanged(int id) {
                            if (id == Display.DEFAULT_DISPLAY) apply();
                        }
                    }, mHandler);
                    apply();
                } catch (RuntimeException e) {
                    Slog.e(TAG, "Cannot initialize brightness cap", e);
                }
            });
        }

        private void publish(float cap) {
            // The current AOSP BrightnessPluginModifier only changes the
            // reported maximum, not the brightness used by the panel. The
            // system-server LocalServices API routes through ExternalBrightnessModifier,
            // which clamps both the current value and its maximum. Use our own
            // reason so thermal, Modes and other limits are never overwritten.
            mDisplayManagerInternal.setBrightnessCap(Display.DEFAULT_DISPLAY, cap,
                    BrightnessInfo.BRIGHTNESS_MAX_REASON_PLUGIN);
        }

        private void apply() {
            try {
                Display display = mDisplayManager.getDisplay(Display.DEFAULT_DISPLAY);
                String id = display != null && display.getType() == Display.TYPE_INTERNAL
                        ? display.getUniqueId() : null;
                if (mAppliedDisplay != null && !mAppliedDisplay.equals(id)) {
                    publish(1f);
                    mAppliedDisplay = null;
                    mAppliedCap = 1f;
                }
                if (id == null) return;

                int percent = Settings.Global.getInt(mContext.getContentResolver(),
                        SETTING, DEFAULT_SETTING);
                float cap = 1f;
                if (percent >= 50 && percent <= 95) {
                    DisplayDeviceConfig config = mDependencies.getDisplayDeviceConfigs().get(id);
                    if (config == null) return;
                    // Match the original, uncapped Android brightness-slider gamma scale.
                    cap = MathUtils.lerp(config.getBrightnessMinimum(),
                            config.getBrightnessMaximum(),
                            BrightnessUtils.convertGammaToLinear(percent / 100f));
                    if (!Float.isFinite(cap) || cap <= 0f || cap > 1f) cap = 1f;
                }
                if (!id.equals(mAppliedDisplay) || Float.compare(cap, mAppliedCap) != 0) {
                    publish(cap);
                    mAppliedDisplay = id;
                    mAppliedCap = cap;
                }
            } catch (RuntimeException e) {
                Slog.e(TAG, "Cannot apply brightness cap", e);
            }
        }

        @Override
        public void dump(PrintWriter pw) {
            pw.println("DbyBrightnessCap: applied=" + mAppliedCap
                    + " nativeExternalClamp=true"
                    + " internalDisplay=" + (mAppliedDisplay != null));
        }
    }
}
