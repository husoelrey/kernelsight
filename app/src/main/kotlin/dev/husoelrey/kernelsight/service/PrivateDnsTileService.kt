package dev.husoelrey.kernelsight.service

import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dev.husoelrey.kernelsight.R
import dev.husoelrey.kernelsight.data.PrivateDnsManager
import dev.husoelrey.kernelsight.data.PrivateDnsMode
import dev.husoelrey.kernelsight.data.PrivateDnsSystemStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class PrivateDnsTileService : TileService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartListening() {
        super.onStartListening()
        PrivateDnsManager.ensureInit(applicationContext)
        serviceScope.launch {
            val status = PrivateDnsManager.refreshSystemStatus()
            updateTileFromStatus(status)
        }
    }

    override fun onClick() {
        super.onClick()
        PrivateDnsManager.ensureInit(applicationContext)
        serviceScope.launch {
            val current = PrivateDnsManager.refreshSystemStatus()
            val entries = PrivateDnsManager.entries.value
            val next = PrivateDnsManager.nextEntry(entries, current)
            val result = PrivateDnsManager.applyEntry(next)
            if (result.isSuccess) {
                updateTileState(
                    active = next.mode != PrivateDnsMode.OFF,
                    subtitle = next.label
                )
            } else {
                updateTileFromStatus(PrivateDnsManager.systemStatus.value)
            }
        }
    }

    private fun updateTileFromStatus(status: PrivateDnsSystemStatus) {
        val entries = PrivateDnsManager.entries.value
        val matched = PrivateDnsManager.findMatchingEntry(entries, status)
        val subtitle = matched?.label ?: when (status.mode) {
            PrivateDnsMode.OFF -> "Off"
            PrivateDnsMode.AUTO -> "Auto"
            PrivateDnsMode.HOSTNAME -> status.specifier.ifBlank { "Custom" }
        }
        updateTileState(active = status.mode != PrivateDnsMode.OFF, subtitle = subtitle)
    }

    private fun updateTileState(active: Boolean, subtitle: String) {
        val tile = qsTile ?: return
        tile.icon = Icon.createWithResource(this, R.drawable.ic_qs_dns)
        tile.label = "Private DNS"
        tile.subtitle = subtitle
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }
}
