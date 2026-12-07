package android.gamespace

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.MagnificationConfig
import android.content.Context
import android.content.Intent
import android.graphics.Region
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import kotlin.math.abs

/** System partial-screen magnification used by the Sniper Scope quick tile. */
object SniperScope {
    private var enabled = false
    private var service: ScopeAccessibilityService? = null
    private var centerX = 0f
    private var centerY = 0f
    private var applyingLock = false

    fun attach(value: ScopeAccessibilityService) {
        service = value
    }

    fun detach(value: ScopeAccessibilityService) {
        if (service === value) service = null
        enabled = false
    }

    fun isOn(): Boolean = enabled

    fun disable() {
        if (!enabled) return
        service?.magnificationController?.resetCurrentMagnification(true)
        applyingLock = false
        enabled = false
    }

    /** Re-applies the locked center if the user/OEM moves the magnification window. */
    fun keepCentered(value: ScopeAccessibilityService, scale: Float, actualX: Float, actualY: Float) {
        if (!enabled || applyingLock || service !== value || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        if (abs(actualX - centerX) < 2f && abs(actualY - centerY) < 2f) return
        apply(value, if (scale > 1f) scale else 2f, animate = false)
    }

    /** Returns null when the accessibility service is not enabled. */
    fun toggle(ctx: Context): Boolean? {
        val s = service ?: run {
            ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return null
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        enabled = !enabled
        if (enabled) {
            val dm = ctx.resources.displayMetrics
            centerX = dm.widthPixels / 2f
            centerY = dm.heightPixels / 2f
            apply(s, 2f, animate = true)
        } else {
            s.magnificationController.resetCurrentMagnification(true)
        }
        return enabled
    }

    private fun apply(value: ScopeAccessibilityService, scale: Float, animate: Boolean) {
        applyingLock = true
        Handler(Looper.getMainLooper()).postDelayed({ applyingLock = false }, 300L)
        val config = MagnificationConfig.Builder()
            // Android's window/partial magnification mode is value 2. Some SDK stubs
            // omit MagnificationConfig.MODE_WINDOW even though the API is available.
            .setMode(2)
            .setScale(scale.coerceIn(1f, 5f))
            .setCenterX(centerX)
            .setCenterY(centerY)
            .build()
        value.magnificationController.setMagnificationConfig(config, animate)
    }
}

class ScopeAccessibilityService : AccessibilityService() {
    private val lockListener = object : AccessibilityService.MagnificationController.OnMagnificationChangedListener {
        override fun onMagnificationChanged(
            controller: AccessibilityService.MagnificationController,
            region: Region,
            scale: Float,
            centerX: Float,
            centerY: Float
        ) {
            SniperScope.keepCentered(this@ScopeAccessibilityService, scale, centerX, centerY)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        SniperScope.attach(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            magnificationController.addListener(lockListener)
        }
    }

    override fun onDestroy() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            magnificationController.removeListener(lockListener)
        }
        SniperScope.detach(this)
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: android.view.accessibility.AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit
}
