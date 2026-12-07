package android.gamespace

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val p = Prefs(context)
        if (p.serviceEnabled || p.sidebarMode) {
            try {
                GameMonitorService.start(context)
            } catch (_: Exception) {
            }
        }
    }
}
