package io.github.aedev.flow.widget.recognize

import android.app.PendingIntent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.github.aedev.flow.widget.core.action.WidgetDeepLink

/** Quick settings tile: opens the recognizer on the same route the launcher widget uses. */
class RecognitionTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        qsTile?.let { tile ->
            tile.state = Tile.STATE_INACTIVE
            tile.updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        val intent = WidgetDeepLink.openRoute(this, WidgetDeepLink.ROUTE_RECOGNIZE)
        val pending =
            PendingIntent.getActivity(
                this,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        startActivityAndCollapse(pending)
    }
}
