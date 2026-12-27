/*
 * Copyright (C) 2026 Faxcon
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.dby.accpair;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.graphics.Point;
import android.net.Uri;
import android.os.Bundle;
import android.os.RemoteException;
import android.util.Log;

/** The current resolution, for the summary of the item in Settings > Display. */
public class ResolutionSummaryProvider extends ContentProvider {
    /** Same as in the manifest. */
    static final Uri URI =
            Uri.parse("content://com.dby.accpair.resolution/summary/dby_resolution");
    private static final String KEY_SUMMARY = "com.android.settings.summary";

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        Bundle result = new Bundle();
        try {
            Point size = ResolutionHelper.getCurrentSize();
            result.putString(KEY_SUMMARY, ResolutionHelper.describeWithRatio(size));
        } catch (RemoteException e) {
            Log.e("DbyResolution", "Cannot read the resolution", e);
        }
        return result;
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] args,
            String order) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] args) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] args) {
        return 0;
    }
}
