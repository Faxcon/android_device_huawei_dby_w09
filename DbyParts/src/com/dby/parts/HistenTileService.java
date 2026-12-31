/*
 * Copyright (C) 2026 Faxcon
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.dby.parts;

import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Quick Settings: the switch of TabletSettingsActivity. HistenHelper applies the setting. */
public class HistenTileService extends TileService {
    @Override
    public void onStartListening() {
        refresh();
    }

    @Override
    public void onClick() {
        HistenHelper.setOn(this, !HistenHelper.isOn(this));
        refresh();
    }

    private void refresh() {
        Tile tile = getQsTile();
        if (tile == null) return;
        tile.setState(HistenHelper.isOn(this) ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.updateTile();
    }
}
