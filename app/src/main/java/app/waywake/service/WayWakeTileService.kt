// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.service

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.waywake.WayWakeApp
import app.waywake.engine.AlarmScheduleController

/**
 * Quick-settings tile: shows how many presets are active and toggles
 * between "all enabled presets paused" and "restore last active presets".
 */
class WayWakeTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        val repo = WayWakeApp.from(this).repository
        val enabled = repo.presets.value.filter { it.isEnabled }

        if (enabled.isNotEmpty()) {
            repo.saveLastActiveIds(enabled.map { it.id }.toSet())
            repo.disableAllPresets()
        } else {
            val savedIds = repo.getLastActiveIds()
            val restoreIds = when {
                savedIds.isNotEmpty() -> savedIds
                repo.presets.value.isNotEmpty() -> setOf(repo.presets.value.first().id)
                else -> emptySet()
            }
            restoreIds.forEach { id -> repo.togglePreset(id, enabled = true) }
        }

        AlarmScheduleController.sync(this)
        refreshTile()
    }

    private fun refreshTile() {
        val tile = qsTile ?: return
        val app = WayWakeApp.from(this)
        val activeCount = app.repository.presets.value.count { it.isEnabled }
        val skiActive = app.skiRepository.config.value.isEnabled

        tile.label = "WayWake"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val base = if (activeCount > 0) "$activeCount aktiv" else "Pausiert"
            tile.subtitle = if (skiActive) "$base + Ski" else base
        }
        tile.state = if (activeCount > 0 || skiActive) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }
}
