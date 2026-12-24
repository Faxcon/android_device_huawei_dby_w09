/*
 * Copyright (C) 2026 Faxcon
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.dby.accpair;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.Display;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.HashMap;
import java.util.Map;

/** Asks to turn on Bluetooth when the pen or the keyboard is attached while it is off. */
final class BluetoothPrompt {
    private static final String TAG = "DbyBtPrompt";
    private static final long SHOW_MS = 30_000;
    /** The keyboard is attached again each time the cover opens. Do not ask every time. */
    private static final long QUIET_MS = 10 * 60_000;

    /** Follows the language of the system. */
    private final Context mService;
    private final Context mContext;
    private final WindowManager mWm;
    private final PowerManager mPm;
    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final Runnable mTimeout = this::close;

    // Main thread only.
    private final Map<String, Long> mQuietUntil = new HashMap<>();
    private LinearLayout mView;
    private String mMac;

    BluetoothPrompt(Context context) {
        mService = context;
        Display display = context.getSystemService(DisplayManager.class)
                .getDisplay(Display.DEFAULT_DISPLAY);
        mContext = context.createDisplayContext(display)
                .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null);
        mWm = mContext.getSystemService(WindowManager.class);
        mPm = context.getSystemService(PowerManager.class);
    }

    void show(String mac, boolean pen, Runnable onConnect) {
        mMain.post(() -> {
            Long quietUntil = mQuietUntil.get(mac);
            if (quietUntil != null && SystemClock.elapsedRealtime() < quietUntil) {
                Log.i(TAG, "Closed a short time ago, not asking again");
                return;
            }
            if (!mPm.isInteractive()) {
                Log.i(TAG, "Screen is off, not asking");
                return;
            }
            try {
                removeView();
                addView(pen, onConnect);
                mMac = mac;
                mMain.postDelayed(mTimeout, SHOW_MS);
                Log.i(TAG, "show pen=" + pen);
            } catch (RuntimeException e) {
                Log.e(TAG, "Cannot show prompt", e);
                mView = null;
            }
        });
    }

    /** Bluetooth is on, or the service stops: nothing to ask, and later prompts are welcome. */
    void reset() {
        mMain.post(() -> {
            mQuietUntil.clear();
            removeView();
        });
    }

    private void close() {
        Log.i(TAG, "closed");
        mQuietUntil.put(mMac, SystemClock.elapsedRealtime() + QUIET_MS);
        removeView();
    }

    private void addView(boolean pen, Runnable onConnect) {
        LinearLayout view = new LinearLayout(mContext);
        view.setOrientation(LinearLayout.VERTICAL);
        view.setPadding(dp(24), dp(18), dp(24), dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF0262626);
        bg.setCornerRadius(dp(24));
        view.setBackground(bg);

        TextView text = new TextView(mContext);
        text.setText(mService.getText(
                pen ? R.string.bt_prompt_pen : R.string.bt_prompt_keyboard));
        text.setTextColor(Color.WHITE);
        text.setTextSize(18);
        text.setGravity(Gravity.CENTER);
        view.addView(text, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout buttons = new LinearLayout(mContext);
        addButton(buttons, R.string.bt_prompt_close, 0xFFBDBDBD, this::close);
        addButton(buttons, R.string.bt_prompt_connect, 0xFF64B5F6, () -> {
            Log.i(TAG, "connect");
            removeView();
            onConnect.run();
        });
        LinearLayout.LayoutParams buttonsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        buttonsLp.topMargin = dp(8);
        view.addView(buttons, buttonsLp);

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                dp(360), WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.y = dp(24);
        lp.windowAnimations = android.R.style.Animation_Toast;
        lp.setTitle("Bluetooth prompt");
        mWm.addView(view, lp);
        mView = view;
    }

    private void addButton(LinearLayout parent, int text, int color, Runnable onClick) {
        Button button = new Button(mContext, null, android.R.attr.borderlessButtonStyle);
        button.setText(mService.getText(text));
        button.setTextColor(color);
        button.setTextSize(16);
        button.setAllCaps(false);
        button.setOnClickListener(v -> onClick.run());
        parent.addView(button, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
    }

    private void removeView() {
        mMain.removeCallbacks(mTimeout);
        if (mView != null) {
            mWm.removeView(mView);
            mView = null;
        }
    }

    private int dp(int v) {
        return Math.round(v * mContext.getResources().getDisplayMetrics().density);
    }
}
