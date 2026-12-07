package android.gamespace

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator

/**
 * Touch feedback for the GameSpace panels: a button squishes while it is pressed and springs back
 * when released, and gives a short vibration tick on touch. Both can be switched off in
 * Settings > Panel ([Prefs.panelAnim], [Prefs.panelHaptic]). The touch listener never consumes the
 * event, so clicks, scrolling and long presses work exactly as before.
 */
object PanelFx {

    @SuppressLint("ClickableViewAccessibility")
    fun attach(v: View, prefs: Prefs, pressedScale: Float = 0.9f) {
        val anim = prefs.panelAnim
        val haptic = prefs.panelHaptic
        if (!anim && !haptic) return
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (anim) press(view, pressedScale)
                    if (haptic) tick(view.context)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (anim) release(view)
            }
            false
        }
    }

    private fun press(v: View, scale: Float) {
        v.animate().cancel()
        v.animate().scaleX(scale).scaleY(scale).alpha(0.85f)
            .setDuration(70).setInterpolator(DecelerateInterpolator()).start()
    }

    private fun release(v: View) {
        v.animate().cancel()
        v.animate().scaleX(1f).scaleY(1f).alpha(1f)
            .setDuration(220).setInterpolator(OvershootInterpolator(2.4f)).start()
    }

    private fun vibrator(ctx: Context): Vibrator? = try {
        if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else ctx.getSystemService(Vibrator::class.java)
    } catch (_: Exception) {
        null
    }

    private fun tick(ctx: Context) {
        try {
            val vib = vibrator(ctx) ?: return
            if (!vib.hasVibrator()) return
            vib.vibrate(
                if (Build.VERSION.SDK_INT >= 29) VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
                else VibrationEffect.createOneShot(12, 90)
            )
        } catch (_: Exception) {
        }
    }
}
