/*
 * Copyright (C) 2026 Faxcon
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.dby.parts;

import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Quick Settings: a tap goes to the next profile, a long press opens PerformanceActivity. */
public class PerformanceTileService extends TileService {
    @Override
    public void onStartListening() {
        refresh();
    }

    @Override
    public void onClick() {
        PerformanceHelper.set(this, PerformanceHelper.get().next());
        refresh();
    }

    private void refresh() {
        Tile tile = getQsTile();
        if (tile == null) return;
        PerformanceHelper.Profile profile = PerformanceHelper.get();
        tile.setState(profile == PerformanceHelper.Profile.BALANCED
                ? Tile.STATE_INACTIVE : Tile.STATE_ACTIVE);
        tile.setSubtitle(getString(profile.title));
        tile.updateTile();
    }
}
