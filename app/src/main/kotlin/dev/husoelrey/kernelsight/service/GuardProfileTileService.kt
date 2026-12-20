package dev.husoelrey.kernelsight.service

import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dev.husoelrey.kernelsight.R
import dev.husoelrey.kernelsight.data.GuardProfileStore

class GuardProfileTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        GuardSession.ensureInit(applicationContext)
        val active = GuardSession.status.value.active
        val profile = GuardProfileStore.activeProfile()
        updateTileState(active = active, profileName = profile.name)
    }

    override fun onClick() {
        super.onClick()
        GuardSession.ensureInit(applicationContext)
        val isActive = GuardSession.status.value.active
        if (!isActive) {
            GuardService.start(applicationContext)
            val profile = GuardProfileStore.activeProfile()
            updateTileState(active = true, profileName = profile.name)
        } else {
            val profiles = GuardSession.profiles.value
            val currentIdx = profiles.indexOfFirst { it.id == GuardProfileStore.activeProfileId.value }
            val isLastProfile = profiles.size <= 1 || currentIdx < 0 || currentIdx >= profiles.lastIndex
            if (isLastProfile) {
                if (profiles.isNotEmpty()) {
                    GuardSession.selectProfile(applicationContext, profiles.first().id)
                }
                GuardService.stop(applicationContext)
                updateTileState(active = false, profileName = profiles.firstOrNull()?.name ?: "Default")
            } else {
                val nextProfile = GuardSession.cycleNextProfile(applicationContext)
                updateTileState(active = true, profileName = nextProfile.name)
            }
        }
    }

    private fun updateTileState(active: Boolean, profileName: String) {
        val tile = qsTile ?: return
        tile.icon = Icon.createWithResource(this, R.drawable.ic_qs_guard)
        tile.label = "KernelSight Guard"
        tile.subtitle = if (active) profileName else "$profileName (Off)"
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }
}
