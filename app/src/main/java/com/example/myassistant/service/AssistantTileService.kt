package com.example.myassistant.service

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.example.myassistant.ui.MainActivity

/**
 * Quick Settings tile that opens the assistant and starts listening (T-034).
 * The mic can only start from a visible activity, so the tile launches MainActivity with
 * ACTION_ASSIST_TRIGGER rather than listening from the background.
 *
 * On Android 14+ (targetSdk 34+) startActivityAndCollapse(Intent) throws, so we use the
 * PendingIntent overload there and keep the Intent overload for older releases (verified 2026-11-28).
 */
class AssistantTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        val intent = Intent(this, MainActivity::class.java).apply {
            action = MainActivity.ACTION_ASSIST_TRIGGER
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (Build.VERSION.SDK_INT >= 34) {
            val pending = PendingIntent.getActivity(
                this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            startActivityAndCollapse(pending)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
