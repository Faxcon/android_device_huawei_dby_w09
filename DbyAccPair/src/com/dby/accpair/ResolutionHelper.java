/*
 * Copyright (C) 2026 Faxcon
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.dby.accpair;

import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.UserInfo;
import android.database.ContentObserver;
import android.graphics.Point;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.RemoteException;
import android.os.SystemClock;
import android.os.UserHandle;
import android.os.UserManager;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;
import android.view.Display;
import android.view.IWindowManager;
import android.view.WindowManagerGlobal;

/**
 * Draws the screen at a lower resolution, as "wm size" and "wm density" do. The panel keeps its
 * only mode. A change that the user does not confirm is undone, also after a restart.
 *
 * An external display mirrors the screen, so it can have its own resolution only by changing the
 * common one while it is connected. The user's choice for the screen is kept in SETTING_INTERNAL
 * and comes back when the display is disconnected.
 *
 * The display size in Settings is a density for the full resolution. It is scaled here to the
 * current resolution when the user changes it there.
 */
final class ResolutionHelper {
    private static final String TAG = "DbyResolution";
    /** Resolution to go back to, "width,height", while a change is not confirmed. */
    private static final String SETTING_REVERT = "dby_resolution_revert";
    /** Display size: density of the user at the full resolution. */
    private static final String SETTING_FULL_DENSITY = "dby_resolution_full_density";
    /** Resolution of the screen, "width,height", while an external display changes it. */
    private static final String SETTING_INTERNAL = "dby_resolution_internal";
    /** Resolution with an external display, "width,height", or empty for that of the screen. */
    static final String SETTING_EXTERNAL = "dby_resolution_external";
    /** Whether to take the aspect ratio of the external display. */
    static final String SETTING_FIT = "dby_resolution_fit";
    /** An external display comes and goes several times while it is being set up. */
    private static final long DISPLAY_DELAY_MS = 1_500;
    private static final long CONFIRM_MS = 15_000;
    /** Settings writes the density of one user after the other. */
    private static final long DENSITY_DELAY_MS = 300;
    /** Steps of the display size in percent of the default, as in Settings. */
    static final int MIN_PERCENT = 70;
    static final int MAX_PERCENT = 150;
    static final int PERCENT_STEP = 10;

    private static final Handler sHandler = new Handler(Looper.getMainLooper());
    private static final Handler sDisplayHandler = new Handler(Looper.getMainLooper());
    private static final Handler sDensityHandler = new Handler(Looper.getMainLooper());
    private static long sDeadline;

    private ResolutionHelper() {}

    /** A change that is still not confirmed now was interrupted. */
    static void start(Context context) {
        // The resolution is common to all users: one process looks after it
        if (UserHandle.myUserId() != UserHandle.USER_SYSTEM) return;
        revert(context);
        context.getContentResolver().registerContentObserver(
                Settings.Secure.getUriFor(Settings.Secure.DISPLAY_DENSITY_FORCED), false,
                new ContentObserver(sDensityHandler) {
                    @Override
                    public void onChange(boolean selfChange) {
                        sDensityHandler.removeCallbacksAndMessages(null);
                        sDensityHandler.postDelayed(
                                () -> correctDensity(context), DENSITY_DELAY_MS);
                    }
                }, UserHandle.USER_ALL);
        context.getSystemService(DisplayManager.class).registerDisplayListener(
                new DisplayManager.DisplayListener() {
                    @Override
                    public void onDisplayAdded(int displayId) {
                        updateLater(context, displayId);
                    }

                    @Override
                    public void onDisplayRemoved(int displayId) {
                        updateLater(context, displayId);
                    }

                    @Override
                    public void onDisplayChanged(int displayId) {
                        updateLater(context, displayId);
                    }
                }, sDisplayHandler);
        updateLater(context, Display.INVALID_DISPLAY);
    }

    private static void updateLater(Context context, int displayId) {
        if (displayId == Display.DEFAULT_DISPLAY) return;
        sDisplayHandler.removeCallbacksAndMessages(null);
        sDisplayHandler.postDelayed(() -> update(context), DISPLAY_DELAY_MS);
    }

    /** Applies the settings for the external display, or removes them if there is none. */
    static void update(Context context) {
        if (isPending(context)) return;
        ContentResolver resolver = context.getContentResolver();
        try {
            Point internal = getInternalSize(context);
            Display external = findExternalDisplay(context);
            Point size = external == null ? internal : getExternalSize(context, internal, external);
            boolean override = !size.equals(internal);
            // Saved before the change: a restart must not lose the choice for the screen
            if (override && !Settings.Global.putString(resolver, SETTING_INTERNAL,
                    format(internal))) {
                Log.e(TAG, "Cannot save the resolution of the screen, nothing changed");
                return;
            }
            if (!size.equals(getCurrentSize())) setSize(context, size);
            if (!override) Settings.Global.putString(resolver, SETTING_INTERNAL, null);
        } catch (RemoteException | RuntimeException e) {
            Log.e(TAG, "Cannot follow the external display", e);
        }
    }

    private static Display findExternalDisplay(Context context) {
        for (Display display : context.getSystemService(DisplayManager.class).getDisplays()) {
            int type = display.getType();
            if (type == Display.TYPE_EXTERNAL || type == Display.TYPE_WIFI) return display;
        }
        return null;
    }

    private static Point getExternalSize(Context context, Point internal, Display external)
            throws RemoteException {
        ContentResolver resolver = context.getContentResolver();
        Point chosen = parse(Settings.Global.getString(resolver, SETTING_EXTERNAL));
        Point size = new Point(internal);
        for (Point option : getOptions()) {
            if (option.equals(chosen)) size = option;
        }
        if (Settings.Global.getInt(resolver, SETTING_FIT, 0) == 0) return size;
        Display.Mode mode = external.getMode();
        return fit(size, mode.getPhysicalWidth(), mode.getPhysicalHeight());
    }

    /** The largest size in the given one with the aspect ratio of the external display. */
    static Point fit(Point size, int width, int height) {
        if (width <= 0 || height <= 0) return size;
        int longSide = Math.max(size.x, size.y);
        int shortSide = Math.min(size.x, size.y);
        float ratio = (float) Math.max(width, height) / Math.min(width, height);
        if (ratio > (float) longSide / shortSide) {
            shortSide = roundToEven(longSide / ratio);
        } else {
            longSide = roundToEven(shortSide * ratio);
        }
        return size.x <= size.y ? new Point(shortSide, longSide) : new Point(longSide, shortSide);
    }

    private static int roundToEven(float value) {
        return Math.round(value / 2) * 2;
    }

    /** The user's choice for the screen, also while an external display changes it. */
    static Point getInternalSize(Context context) throws RemoteException {
        Point saved = parse(Settings.Global.getString(
                context.getContentResolver(), SETTING_INTERNAL));
        return saved != null ? saved : getCurrentSize();
    }

    static void setInternalSize(Context context, Point size) throws RemoteException {
        Context app = context.getApplicationContext();
        if (findExternalDisplay(app) == null) {
            tryOut(app, size);
        } else if (Settings.Global.putString(app.getContentResolver(), SETTING_INTERNAL,
                format(size))) {
            update(app);
        }
    }

    /** The panel's resolution first, then the lower ones, with its aspect ratio and with 16:9. */
    static Point[] getOptions() throws RemoteException {
        Point full = getFullSize();
        Point high = new Point(full.x * 3 / 4, full.y * 3 / 4);
        Point low = new Point(full.x / 2, full.y / 2);
        return new Point[] {full, high, low, fit(high, 16, 9), fit(low, 16, 9)};
    }

    static Point getFullSize() throws RemoteException {
        Point size = new Point();
        windowManager().getInitialDisplaySize(Display.DEFAULT_DISPLAY, size);
        return size;
    }

    static Point getCurrentSize() throws RemoteException {
        Point size = new Point();
        windowManager().getBaseDisplaySize(Display.DEFAULT_DISPLAY, size);
        return size;
    }

    static String format(Point size) {
        return size.x + "," + size.y;
    }

    static String describe(Point size) {
        return Math.max(size.x, size.y) + " × " + Math.min(size.x, size.y);
    }

    static String describeWithRatio(Point size) {
        String ratio = getRatio(size);
        return ratio.isEmpty() ? describe(size) : describe(size) + " (" + ratio + ")";
    }

    /** Usual name of the aspect ratio, or empty if it has none. */
    static String getRatio(Point size) {
        int longSide = Math.max(size.x, size.y);
        int shortSide = Math.min(size.x, size.y);
        if (longSide * 10 == shortSide * 16) return "16:10";
        if (longSide * 9 == shortSide * 16) return "16:9";
        return "";
    }

    /** Changes the resolution until confirm() or the end of the countdown. */
    private static void tryOut(Context context, Point size) throws RemoteException {
        Point previous = getCurrentSize();
        if (previous.equals(size)) return;
        // Without this the change could not be undone after a crash
        if (!Settings.Global.putString(context.getContentResolver(), SETTING_REVERT,
                format(previous))) {
            Log.e(TAG, "Cannot save the old resolution, nothing changed");
            return;
        }
        sHandler.removeCallbacksAndMessages(null);
        sDeadline = SystemClock.elapsedRealtime() + CONFIRM_MS;
        sHandler.postDelayed(() -> undo(context), CONFIRM_MS);
        try {
            setSize(context, size);
        } catch (RemoteException | RuntimeException e) {
            Log.e(TAG, "Cannot change the resolution", e);
            undo(context);
        }
    }

    static boolean isPending(Context context) {
        return !TextUtils.isEmpty(Settings.Global.getString(
                context.getContentResolver(), SETTING_REVERT));
    }

    static int getSecondsLeft() {
        long left = sDeadline - SystemClock.elapsedRealtime();
        return (int) Math.max(0, (left + 999) / 1000);
    }

    static void confirm(Context context) {
        sHandler.removeCallbacksAndMessages(null);
        Settings.Global.putString(context.getContentResolver(), SETTING_REVERT, null);
        Log.i(TAG, "Confirmed");
        // A display may have been connected in the meantime
        update(context.getApplicationContext());
    }

    static void undo(Context context) {
        revert(context);
        update(context);
    }

    private static void revert(Context context) {
        sHandler.removeCallbacksAndMessages(null);
        ContentResolver resolver = context.getContentResolver();
        String saved = Settings.Global.getString(resolver, SETTING_REVERT);
        if (TextUtils.isEmpty(saved)) return;
        try {
            Point size = parse(saved);
            setSize(context, size != null ? size : getFullSize());
            Settings.Global.putString(resolver, SETTING_REVERT, null);
            Log.i(TAG, "Reverted to " + saved);
        } catch (RemoteException | RuntimeException e) {
            Log.e(TAG, "Cannot revert to " + saved, e);
        }
    }

    private static Point parse(String text) {
        if (TextUtils.isEmpty(text)) return null;
        String[] parts = text.split(",");
        if (parts.length != 2) return null;
        try {
            Point size = new Point(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]));
            return size.x > 0 && size.y > 0 ? size : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static void setSize(Context context, Point size) throws RemoteException {
        IWindowManager wm = windowManager();
        ContentResolver resolver = context.getContentResolver();
        Point full = getFullSize();
        Point old = getCurrentSize();
        int defaultDensity = wm.getInitialDisplayDensity(Display.DEFAULT_DISPLAY);

        if (size.equals(full)) {
            wm.clearForcedDisplaySize(Display.DEFAULT_DISPLAY);
        } else {
            wm.setForcedDisplaySize(Display.DEFAULT_DISPLAY, size.x, size.y);
        }

        // The resolution is common to all users, the density is not
        for (UserInfo user : context.getSystemService(UserManager.class).getUsers()) {
            int density = getDensity(resolver, user.id, defaultDensity);
            int fullDensity = Settings.Secure.getIntForUser(
                    resolver, SETTING_FULL_DENSITY, 0, user.id);
            if (fullDensity <= 0 || scale(fullDensity, old.x, full.x) != density) {
                fullDensity = scale(density, full.x, old.x);
            }
            setDensity(resolver, user.id, fullDensity, size, full);
        }
        Log.i(TAG, "Now " + size.x + "x" + size.y);
        resolver.notifyChange(ResolutionSummaryProvider.URI, null);
    }

    private static int getDensity(ContentResolver resolver, int userId, int defaultDensity) {
        String forced = Settings.Secure.getStringForUser(
                resolver, Settings.Secure.DISPLAY_DENSITY_FORCED, userId);
        if (TextUtils.isEmpty(forced)) return defaultDensity;
        try {
            return Integer.parseInt(forced);
        } catch (NumberFormatException e) {
            Log.w(TAG, "Bad density of user " + userId);
            return defaultDensity;
        }
    }

    private static void setDensity(ContentResolver resolver, int userId, int fullDensity,
            Point size, Point full) throws RemoteException {
        IWindowManager wm = windowManager();
        // Saved first: correctDensity() must recognize the new density
        Settings.Secure.putIntForUser(resolver, SETTING_FULL_DENSITY, fullDensity, userId);
        if (Build.VERSION.SDK_INT > Build.VERSION_CODES.S_V2) {
            // Newer versions also save a ratio to the default density, which would win after a
            // restart. Only this removes it.
            wm.clearForcedDisplayDensityForUser(Display.DEFAULT_DISPLAY, userId);
        }
        wm.setForcedDisplayDensityForUser(
                Display.DEFAULT_DISPLAY, scale(fullDensity, size.x, full.x), userId);
    }

    /** Scales a display size that was set in Settings to the current resolution. */
    private static void correctDensity(Context context) {
        ContentResolver resolver = context.getContentResolver();
        try {
            Point full = getFullSize();
            Point size = getCurrentSize();
            int defaultDensity =
                    windowManager().getInitialDisplayDensity(Display.DEFAULT_DISPLAY);
            for (UserInfo user : context.getSystemService(UserManager.class).getUsers()) {
                int density = getDensity(resolver, user.id, defaultDensity);
                int fullDensity = Settings.Secure.getIntForUser(
                        resolver, SETTING_FULL_DENSITY, 0, user.id);
                // At the full resolution setSize() reads the density itself
                if (size.equals(full) || scale(fullDensity, size.x, full.x) == density) continue;
                setDensity(resolver, user.id, density, size, full);
                Log.i(TAG, "Scaled the display size of user " + user.id);
            }
        } catch (RemoteException | RuntimeException e) {
            Log.e(TAG, "Cannot scale the display size", e);
        }
    }

    /** Display size of the user in percent of the default, whatever the resolution is. */
    static int getSizePercent(Context context) throws RemoteException {
        int defaultDensity = windowManager().getInitialDisplayDensity(Display.DEFAULT_DISPLAY);
        int density = getDensity(
                context.getContentResolver(), context.getUserId(), defaultDensity);
        return Math.round(100f * density * getFullSize().x
                / getCurrentSize().x / defaultDensity);
    }

    static void setSizePercent(Context context, int percent) throws RemoteException {
        int defaultDensity = windowManager().getInitialDisplayDensity(Display.DEFAULT_DISPLAY);
        // Even, as the steps in Settings
        int fullDensity = defaultDensity * percent / 100 & ~1;
        setDensity(context.getContentResolver(), context.getUserId(), fullDensity,
                getCurrentSize(), getFullSize());
    }

    private static int scale(int value, int numerator, int denominator) {
        return Math.round((float) value * numerator / denominator);
    }

    private static IWindowManager windowManager() {
        return WindowManagerGlobal.getWindowManagerService();
    }
}
