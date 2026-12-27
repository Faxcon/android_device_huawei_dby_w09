/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.dby.accpair;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.hardware.display.DisplayManagerGlobal;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.ServiceManager;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.Log;
import android.view.Display;
import android.view.DisplayInfo;
import android.view.SurfaceControl;
import android.widget.Toast;

/** Main-thread-only experimental projection. Does not change the Android input viewport. */
final class PanelStretch implements DisplayManager.DisplayListener {
    private static final String TAG = "DbyStretch";
    private static final String DESCRIPTOR = "android.gui.ISurfaceComposer";
    // Private interface. Verify against generated BnSurfaceComposer.h on each platform update.
    private static final int GET_TOKEN = IBinder.FIRST_CALL_TRANSACTION + 6;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static PanelStretch active;
    private final Context app;
    private final DisplayManager displays;
    private final SharedPreferences prefs;
    private final DisplayInfo original;
    private final Runnable timeout = () -> stop();
    private boolean pending;

    private PanelStretch(Context context, DisplayInfo info) {
        app = context.getApplicationContext();
        displays = app.getSystemService(DisplayManager.class);
        prefs = storage(app);
        original = new DisplayInfo(info);
    }

    private static SharedPreferences storage(Context c) {
        return c.createDeviceProtectedStorageContext()
                .getSharedPreferences("panel_projection", Context.MODE_PRIVATE);
    }

    private static DisplayInfo info() {
        return DisplayManagerGlobal.getInstance().getDisplayInfo(Display.DEFAULT_DISPLAY);
    }

    static boolean available() {
        return UserHandle.myUserId() == UserHandle.USER_SYSTEM && Build.VERSION.SDK_INT == 37;
    }

    private static boolean eligible(DisplayInfo i) {
        if (i == null || i.type != Display.TYPE_INTERNAL || i.address == null
                || i.displayId != Display.DEFAULT_DISPLAY || i.getMode() == null
                || (i.flags & Display.FLAG_SCALING_DISABLED) != 0) return false;
        int w = Math.max(i.logicalWidth, i.logicalHeight);
        int h = Math.min(i.logicalWidth, i.logicalHeight);
        int x = i.getMode().getPhysicalWidth(), y = i.getMode().getPhysicalHeight();
        return ((w == 1920 && h == 1080) || (w == 1280 && h == 720))
                && Math.max(x, y) == 2560 && Math.min(x, y) == 1600
                && ((i.logicalWidth > i.logicalHeight) == ((i.rotation % 2 == 0) == (x > y)));
    }

    // LocalDisplayAdapter reports physical mode dimensions. LogicalDisplay uses its rotation.
    static Rect frame(int width, int height, int rotation, boolean stretch) {
        int w = rotation % 2 == 0 ? width : height;
        int h = rotation % 2 == 0 ? height : width;
        Rect result = new Rect(0, 0, w, h);
        if (!stretch) {
            if (w > h) result.inset(0, (h - w * 9 / 16) / 2);
            else result.inset((w - h * 9 / 16) / 2, 0);
        }
        return result;
    }

    private static IBinder token(long id) throws RemoteException {
        IBinder sf = ServiceManager.checkService("SurfaceFlingerAIDL");
        if (sf == null || !DESCRIPTOR.equals(sf.getInterfaceDescriptor())) {
            throw new IllegalStateException("Unexpected compositor interface");
        }
        Parcel request = Parcel.obtain(sf);
        Parcel reply = Parcel.obtain();
        try {
            request.writeInterfaceToken(DESCRIPTOR);
            request.writeLong(id);
            if (!sf.transact(GET_TOKEN, request, reply, 0)) {
                throw new IllegalStateException("No physical display token interface");
            }
            reply.readException();
            IBinder result = reply.readStrongBinder();
            if (result == null) throw new IllegalStateException("No internal display token");
            return result;
        } finally {
            reply.recycle();
            request.recycle();
        }
    }

    private static void project(DisplayInfo i, boolean stretch) throws RemoteException {
        IBinder panel = token(i.address.getPhysicalDisplayId());
        Display.Mode mode = i.getMode();
        Rect target = frame(mode.getPhysicalWidth(), mode.getPhysicalHeight(), i.rotation, stretch);
        try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
            tx.setDisplayProjection(panel, i.rotation,
                    new Rect(0, 0, i.logicalWidth, i.logicalHeight), target);
            tx.apply();
        }
        Log.i(TAG, "Requested projection " + target);
    }

    private static String key(Context c, DisplayInfo i) {
        return Settings.Global.getInt(c.getContentResolver(), Settings.Global.BOOT_COUNT, -1)
                + "/" + i.address.getPhysicalDisplayId() + "/" + i.rotation
                + "/" + i.logicalWidth + "/" + i.logicalHeight;
    }

    // A crash may leave a projection in SurfaceFlinger. Never re-enable it at startup.
    static void recover(Context c) {
        if (!available()) return;
        SharedPreferences p = storage(c);
        String saved = p.getString("restore", null);
        if (saved == null) return;
        try {
            DisplayInfo now = info();
            if (eligible(now) && saved.equals(key(c, now))) project(now, false);
            p.edit().remove("restore").apply();
        } catch (RemoteException | RuntimeException e) {
            Log.e(TAG, "Cannot restore after restart", e);
        }
    }

    static boolean enabled() { return active != null; }
    static boolean pending() { return enabled() && active.pending; }

    static void confirm() {
        if (!pending()) return;
        active.pending = false;
        MAIN.removeCallbacks(active.timeout);
    }

    static boolean begin(Context c) {
        if (!available() || enabled() || ResolutionHelper.isPending(c)) return false;
        try {
            DisplayInfo i = info();
            if (!eligible(i) || i.state != Display.STATE_ON) return false;
            PanelStretch session = new PanelStretch(c, i);
            if (!session.prefs.edit().putString("restore", key(c, i)).commit()) return false;
            session.displays.registerDisplayListener(session, MAIN);
            try {
                project(i, true);
            } catch (RemoteException | RuntimeException e) {
                session.displays.unregisterDisplayListener(session);
                session.prefs.edit().remove("restore").apply();
                throw e;
            }
            active = session;
            session.pending = true;
            MAIN.postDelayed(session.timeout, 15000);
            return true;
        } catch (RemoteException | RuntimeException e) {
            Log.e(TAG, "Projection unavailable", e);
            return false;
        }
    }

    static boolean stop() {
        PanelStretch s = active;
        if (s == null) return true;
        try {
            DisplayInfo now = info();
            // A geometry change causes Android to project the new mode itself.
            if (eligible(now) && key(s.app, now).equals(key(s.app, s.original))) {
                project(now, false);
            }
            s.displays.unregisterDisplayListener(s);
            MAIN.removeCallbacks(s.timeout);
            active = null;
            s.prefs.edit().remove("restore").apply();
            return true;
        } catch (RemoteException | RuntimeException e) {
            Log.e(TAG, "Restore failed", e);
            Toast.makeText(s.app, R.string.stretch_failure, Toast.LENGTH_LONG).show();
            return false;
        }
    }

    @Override public void onDisplayAdded(int id) {}
    @Override public void onDisplayRemoved(int id) {
        if (id == Display.DEFAULT_DISPLAY && active == this) stop();
    }
    @Override public void onDisplayChanged(int id) {
        if (id != Display.DEFAULT_DISPLAY || active != this) return;
        DisplayInfo now = info();
        if (!eligible(now) || now.state != Display.STATE_ON
                || now.rotation != original.rotation || now.logicalWidth != original.logicalWidth
                || now.logicalHeight != original.logicalHeight) stop();
    }
}
