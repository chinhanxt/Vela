package com.wangzan101.mika.velahub

import android.app.PendingIntent
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import com.wangzan101.mika.R
import com.wangzan101.mika.ui.MainActivity

/** "Gọi Vela" among the buttons under the pulled-down bar: one press from anywhere, and Vela listens. */
class VelaTileService : TileService() {
    override fun onStartListening() {
        qsTile?.apply { state = Tile.STATE_INACTIVE; label = LABEL; updateTile() }
    }

    override fun onClick() {
        super.onClick()
        if (isLocked) unlockAndRun(::open) else open()
    }

    // Vela's own page begins to listen as soon as it is up
    private fun open() {
        val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 7_432, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        else @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated") startActivityAndCollapse(i)
    }

    companion object {
        private const val LABEL = "Gọi Vela"

        /** Asks the phone to add it; before Android 13 only the person can, and is told how. */
        fun offer(context: Context) {
            val bar = if (Build.VERSION.SDK_INT >= 33) context.getSystemService(StatusBarManager::class.java) else null
            if (Build.VERSION.SDK_INT >= 33 && bar != null) runCatching {
                bar.requestAddTileService(ComponentName(context, VelaTileService::class.java), LABEL, Icon.createWithResource(context, R.drawable.ic_notification), context.mainExecutor) { r ->
                    if (r == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED) Toast.makeText(context, "Nút Gọi Vela đã có sẵn ở thanh kéo xuống.", Toast.LENGTH_LONG).show()
                }
            } else Toast.makeText(context, "Kéo thanh trên cùng xuống, bấm cây bút, rồi kéo nút Gọi Vela lên trên.", Toast.LENGTH_LONG).show()
        }
    }
}
