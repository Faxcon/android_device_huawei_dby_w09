/*
 * Copyright (C) 2026 Faxcon
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.dby.accpair;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Display;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.text.NumberFormat;

/** Small overlay with the pen's battery level, shown for a moment when the pen is docked. */
final class BatteryPopup {
    private static final String TAG = "DbyPencilPopup";
    private static final long SHOW_MS = 3000;
    private static final int LOW_PCT = 20;

    private final Context mContext;
    private final WindowManager mWm;
    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final Runnable mHide = this::hideOnMain;

    // Main thread only.
    private LinearLayout mView;
    private TextView mText;
    private ProgressBar mBar;

    BatteryPopup(Context context) {
        Display display = context.getSystemService(DisplayManager.class)
                .getDisplay(Display.DEFAULT_DISPLAY);
        mContext = context.createDisplayContext(display)
                .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null);
        mWm = mContext.getSystemService(WindowManager.class);
    }

    void show(int pct, boolean charging) {
        mMain.post(() -> {
            try {
                if (mView == null) {
                    addView();
                }
                bind(pct, charging);
                mMain.removeCallbacks(mHide);
                mMain.postDelayed(mHide, SHOW_MS);
                Log.i(TAG, "show " + pct + "% charging=" + charging);
            } catch (RuntimeException e) {
                Log.e(TAG, "Cannot show popup", e);
                mView = null;
            }
        });
    }

    /** Refreshes the popup if it is on screen. */
    void update(int pct, boolean charging) {
        mMain.post(() -> {
            if (mView != null) {
                bind(pct, charging);
            }
        });
    }

    void hide() {
        mMain.post(mHide);
    }

    private void bind(int pct, boolean charging) {
        mText.setText("M-Pencil   " + (charging ? "\u26A1 " : "")
                + NumberFormat.getPercentInstance().format(pct / 100.0));
        mBar.setProgress(pct);
        mBar.setProgressTintList(ColorStateList.valueOf(
                !charging && pct <= LOW_PCT ? 0xFFFF5252 : 0xFF4CAF50));
    }

    private void addView() {
        LinearLayout view = new LinearLayout(mContext);
        view.setOrientation(LinearLayout.VERTICAL);
        view.setPadding(dp(24), dp(14), dp(24), dp(16));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF0262626);
        bg.setCornerRadius(dp(24));
        view.setBackground(bg);

        mText = new TextView(mContext);
        mText.setTextColor(Color.WHITE);
        mText.setTextSize(18);
        mText.setGravity(Gravity.CENTER);
        view.addView(mText, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        mBar = new ProgressBar(mContext, null, android.R.attr.progressBarStyleHorizontal);
        mBar.setMax(100);
        mBar.setProgressBackgroundTintList(ColorStateList.valueOf(0xFF9E9E9E));
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        barLp.topMargin = dp(8);
        view.addView(mBar, barLp);

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                dp(260), WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.y = dp(24);
        lp.windowAnimations = android.R.style.Animation_Toast;
        lp.setTrustedOverlay();
        lp.setTitle("M-Pencil battery");
        mWm.addView(view, lp);
        mView = view;
    }

    private void hideOnMain() {
        mMain.removeCallbacks(mHide);
        if (mView != null) {
            mWm.removeView(mView);
            mView = null;
        }
    }

    private int dp(int v) {
        return Math.round(v * mContext.getResources().getDisplayMetrics().density);
    }
}
