package com.rose.os.platform.system

import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat
import com.rose.os.platform.voice.RoseVoiceService

/**
 * Android Quick Settings tile so the user can summon ROSE single-shot listening or overlay
 * silently from anywhere in the OS without opening the main app first.
 */
class RoseTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        val intent = Intent(this, RoseVoiceService::class.java).apply {
            action = RoseVoiceService.ACTION_SINGLE_LISTEN
        }
        runCatching {
            ContextCompat.startForegroundService(this, intent)
        }
        refreshTile()
    }

    private fun refreshTile() {
        val tile = qsTile ?: return
        val running = RoseVoiceService.serviceRunning.value
        tile.state = if (running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "ROSE"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (running) "Ask / Active" else "Tap to Ask"
        }
        tile.updateTile()
    }
}
