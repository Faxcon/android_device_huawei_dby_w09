/*
 * Copyright (C) 2026 Faxcon
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.dby.accpair;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.provider.Settings;

import com.android.settingslib.drawer.SwitchController;
import com.android.settingslib.drawer.SwitchesProvider;

import java.util.Collections;
import java.util.List;

/** Settings > Sound: Histen for the speakers. */
public class HistenSettingsProvider extends SwitchesProvider {
    private static final String CATEGORY_SOUND = "com.android.settings.category.ia.sound";

    static void setVisible(Context context, boolean visible) {
        context.getPackageManager().setComponentEnabledSetting(
                new ComponentName(context, HistenSettingsProvider.class),
                visible ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                        : PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP);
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
        protected MetaData getMetaData() {
            return new MetaData(CATEGORY_SOUND)
                    .setTitle(R.string.histen_title)
                    .setSummary(R.string.histen_summary);
        }

        @Override
        protected boolean isChecked() {
            return HistenHelper.isOn(getContext());
        }

        @Override
        protected boolean onCheckedChanged(boolean checked) {
            return Settings.Global.putInt(getContext().getContentResolver(),
                    HistenHelper.SETTING, checked ? 1 : 0);
        }

        @Override
        protected String getErrorMessage(boolean attemptedChecked) {
            return null;
        }
    }
}
