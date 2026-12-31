// SPDX-FileCopyrightText: The LineageOS Project
// SPDX-License-Identifier: Apache-2.0

package com.android.server.display.plugin;

import android.content.Context;
import android.database.ContentObserver;
import android.hardware.display.DisplayManagerInternal;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Slog;
import android.view.Display;

import com.android.server.LocalServices;

import java.io.PrintWriter;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Limits the refresh rate of the built-in screen for the power saving profile of DbyParts.
 *
 * DisplayModeDirector limits all displays to 60 Hz in Battery Saver, with a global vote. A vote of
 * the same priority for one display replaces the global one (VotesStorage.getVotes). So this limit
 * works with and without Battery Saver, and can be higher than 60 Hz. There is no API for it, hence
 * the reflection. If a name changes in a newer Android, only this limit is missing.
 */
final class RefreshRateCapPlugin implements Plugin {
    private static final String TAG = "DbyRefreshRateCap";
    // Same as in DbyParts, PerformanceHelper.java
    private static final String SETTING = "dby_refresh_rate_cap";
    private static final String PRIORITY = "PRIORITY_LOW_POWER_MODE_RENDER_RATE";
    private static final int MAX_PRIORITIES = 64;
    private static final int MIN_CAP = 60;

    private final Context mContext;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private boolean mStarted;
    private volatile String mState = "none";

    RefreshRateCapPlugin(Context context) {
        mContext = context;
    }

    @Override
    public void onBootCompleted() {
        mHandler.post(() -> {
            if (mStarted) return;
            mStarted = true;
            mContext.getContentResolver().registerContentObserver(
                    Settings.Global.getUriFor(SETTING), false, new ContentObserver(mHandler) {
                        @Override
                        public void onChange(boolean selfChange) {
                            apply();
                        }
                    });
            apply();
        });
    }

    private void apply() {
        int cap = Settings.Global.getInt(mContext.getContentResolver(), SETTING, 0);
        try {
            Object service = get(LocalServices.getService(DisplayManagerInternal.class), "this$0");
            Object votes = get(get(service, "mDisplayModeDirector"), "mVotesStorage");
            Class<?> vote = Class.forName("com.android.server.display.mode.Vote", true,
                    votes.getClass().getClassLoader());
            int priority = findPriority(vote);
            Object value = null;
            if (cap >= MIN_CAP) {
                Method create = vote.getDeclaredMethod("forRenderFrameRates",
                        float.class, float.class);
                create.setAccessible(true);
                value = create.invoke(null, 0f, (float) cap);
            }
            Method update = votes.getClass().getDeclaredMethod("updateVote",
                    int.class, int.class, vote);
            update.setAccessible(true);
            update.invoke(votes, Display.DEFAULT_DISPLAY, priority, value);
            mState = value != null ? cap + " Hz" : "none";
            Slog.i(TAG, "Refresh rate limit: " + mState);
        } catch (ReflectiveOperationException | RuntimeException e) {
            mState = "failed";
            Slog.e(TAG, "Cannot limit the refresh rate", e);
        }
    }

    /** R8 removes the constants of Vote, but keeps their names for dumpsys. */
    private static int findPriority(Class<?> vote) throws ReflectiveOperationException {
        Method toName = vote.getDeclaredMethod("priorityToString", int.class);
        toName.setAccessible(true);
        for (int i = 0; i < MAX_PRIORITIES; i++) {
            if (PRIORITY.equals(toName.invoke(null, i))) return i;
        }
        throw new NoSuchFieldException(PRIORITY);
    }

    private static Object get(Object object, String name) throws ReflectiveOperationException {
        Field field = object.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(object);
    }

    @Override
    public void dump(PrintWriter pw) {
        pw.println("DbyRefreshRateCap: " + mState);
    }
}
