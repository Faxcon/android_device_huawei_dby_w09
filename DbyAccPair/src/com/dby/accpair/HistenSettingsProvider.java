/*
 * Copyright (C) 2026 Faxcon
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.dby.accpair;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;

import com.android.settingslib.drawer.EntryController;
import com.android.settingslib.drawer.SwitchController;
import com.android.settingslib.drawer.SwitchesProvider;

import java.util.Collections;
import java.util.List;

/** Settings > Sound: Histen for the speakers. The Quick Settings tile is HistenTileService. */
public class HistenSettingsProvider extends SwitchesProvider {
    private static final String CATEGORY_SOUND = "com.android.settings.category.ia.sound";

    static void setVisible(Context context, boolean visible) {
        for (Class<?> component : new Class<?>[] {
                HistenSettingsProvider.class, HistenHeadphonesActivity.class,
                HistenTileService.class}) {
            context.getPackageManager().setComponentEnabledSetting(
                    new ComponentName(context, component),
                    visible ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                            : PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP);
        }
    }

    @Override
    protected List<SwitchController> createSwitchControllers() {
        return Collections.singletonList(new HistenController());
    }

    private final class HistenController extends SwitchController {
        @Override
        public String getSwitchKey() {
            return "dby_histen";
        }

        @Override
        protected EntryController.MetaData getMetaData() {
            // Android 15: the MetaData setters return EntryController.MetaData, so a
            // SwitchController.MetaData cannot be built by chaining them.
            EntryController.MetaData metaData = new EntryController.MetaData(CATEGORY_SOUND);
            metaData.setTitle(R.string.histen_title);
            metaData.setSummary(R.string.histen_summary);
            return metaData;
        }

        @Override
        protected boolean isChecked() {
            return HistenHelper.isOn(getContext());
        }

        @Override
        protected boolean onCheckedChanged(boolean checked) {
            return HistenHelper.setOn(getContext(), checked);
        }

        @Override
        protected String getErrorMessage(boolean attemptedChecked) {
            return null;
        }
    }
}
