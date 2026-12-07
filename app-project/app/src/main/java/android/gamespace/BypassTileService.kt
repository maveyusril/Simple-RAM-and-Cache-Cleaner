package android.gamespace

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast

/**
 * Android Quick Settings tile for Bypass Charging. Add it from the quick settings edit screen.
 * It shares its state with the Bypass Charging tool in the game panel ([BypassCharging]).
 */
class BypassTileService : TileService() {

    private val listener: () -> Unit = { refresh() }

    override fun onStartListening() {
        super.onStartListening()
        BypassCharging.listeners.add(listener)
        BypassCharging.reconcile(applicationContext)
        refresh()
    }

    override fun onStopListening() {
        BypassCharging.listeners.remove(listener)
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        if (BypassCharging.busy) return
        qsTile?.let {
            it.state = Tile.STATE_UNAVAILABLE // verifying takes a few seconds
            it.updateTile()
        }
        BypassCharging.toggle(applicationContext) { r ->
            refresh()
            val msg = when (r) {
                BypassCharging.Result.ON -> R.string.toast_bypass_on
                BypassCharging.Result.OFF -> R.string.toast_bypass_off
                BypassCharging.Result.NO_ROOT -> R.string.toast_bypass_noroot
                BypassCharging.Result.NO_NODE -> R.string.toast_bypass_nonode
                BypassCharging.Result.NOT_WORKING -> R.string.toast_bypass_notworking
            }
            Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
        }
    }

    private fun refresh() {
        val tile = qsTile ?: return
        val on = Prefs(applicationContext).bypassOn
        tile.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = getString(R.string.tool_bypass)
        if (Build.VERSION.SDK_INT >= 29) {
            tile.subtitle = getString(if (on) R.string.tile_on else R.string.tile_off)
        }
        tile.updateTile()
    }
}
