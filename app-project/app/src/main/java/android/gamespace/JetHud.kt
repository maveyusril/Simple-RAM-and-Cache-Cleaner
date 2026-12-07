package android.gamespace

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import android.view.View
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Fighter-jet style HUD crosshair. The instruments are driven by the phone's real sensors:
 * attitude (pitch ladder + roll), compass heading tape, G-meter and barometric altitude.
 * Sensors are only registered while the view is attached, i.e. while a game is open.
 * Gimmick by design: it shows how the phone is held, it is not game information.
 */
class JetHudView(ctx: Context) : View(ctx), SensorEventListener {
    var color: Int = 0xFF39FF6A.toInt()
        set(v) {
            field = v
            invalidate()
        }

    private val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val sGrav = sm.getDefaultSensor(Sensor.TYPE_GRAVITY)
        ?: sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val sAccel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val sRot = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val sBaro = sm.getDefaultSensor(Sensor.TYPE_PRESSURE)

    private val grav = FloatArray(3)
    private var haveGrav = false
    private var rollDeg = 0f
    private var pitchDeg = 0f
    private var headingDeg = 0f
    private var haveHeading = false
    private var g = 1f
    private var gMax = 1f
    private var altM = Float.NaN
    private val rot = FloatArray(9)
    private var lastInvalidate = 0L

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        sGrav?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        if (sGrav?.type != Sensor.TYPE_ACCELEROMETER) {
            sAccel?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        }
        sRot?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        sBaro?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
    }

    override fun onDetachedFromWindow() {
        sm.unregisterListener(this)
        super.onDetachedFromWindow()
    }

    override fun onAccuracyChanged(s: Sensor?, a: Int) {}

    private fun screenRotation(): Int = try {
        @Suppress("DEPRECATION")
        (context.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager)
            .defaultDisplay.rotation
    } catch (e: Exception) {
        1
    }

    override fun onSensorChanged(e: SensorEvent) {
        when (e.sensor.type) {
            Sensor.TYPE_GRAVITY, Sensor.TYPE_ACCELEROMETER -> {
                // accelerometer also feeds the G meter; gravity (if present) feeds attitude
                if (e.sensor.type == Sensor.TYPE_ACCELEROMETER) {
                    val m = sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]) / 9.81f
                    g += (m - g) * 0.2f
                    if (g > gMax) gMax = g
                }
                if (e.sensor.type == sGrav?.type) {
                    for (i in 0..2) grav[i] += (e.values[i] - grav[i]) * (if (haveGrav) 0.25f else 1f)
                    haveGrav = true
                    // device axes -> screen axes for the current rotation
                    val ax = grav[0]
                    val ay = grav[1]
                    val az = grav[2]
                    val sx: Float
                    val sy: Float
                    when (screenRotation()) {
                        1 -> { sx = -ay; sy = ax }
                        2 -> { sx = -ax; sy = -ay }
                        3 -> { sx = ay; sy = -ax }
                        else -> { sx = ax; sy = ay }
                    }
                    rollDeg = Math.toDegrees(atan2(sx.toDouble(), sy.toDouble())).toFloat()
                    pitchDeg = Math.toDegrees(atan2(az.toDouble(), hypot(sx.toDouble(), sy.toDouble()))).toFloat()
                }
            }
            Sensor.TYPE_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(rot, e.values)
                // direction the back of the phone points to, in world coordinates (x=East, y=North)
                val h = Math.toDegrees(atan2((-rot[2]).toDouble(), (-rot[5]).toDouble())).toFloat()
                headingDeg = (h + 360f) % 360f
                haveHeading = true
            }
            Sensor.TYPE_PRESSURE -> altM = SensorManager.getAltitude(SensorManager.PRESSURE_STANDARD_ATMOSPHERE, e.values[0])
        }
        val now = SystemClock.elapsedRealtime()
        if (now - lastInvalidate >= 33) {
            lastInvalidate = now
            invalidate()
        }
    }

    override fun onDraw(c: Canvas) {
        p.typeface = Typeface.MONOSPACE
        // dark outline pass, then the coloured pass (readable on any background)
        pass(c, 0xCC000000.toInt(), 2.2f)
        pass(c, color, 0f)
    }

    private fun pass(c: Canvas, col: Int, extra: Float) {
        val s = width.toFloat()
        val d = resources.displayMetrics.density
        val cx = s / 2f
        val cy = s / 2f
        p.color = col
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        val t = maxOf(1.4f * d, s * 0.006f) + extra * d * 0.6f
        p.strokeWidth = t
        p.style = Paint.Style.STROKE

        // --- pitch ladder, rotated with the roll, clipped to a circle
        c.save()
        val clip = Path().apply { addCircle(cx, cy, s * 0.33f, Path.Direction.CW) }
        c.clipPath(clip)
        c.rotate(-rollDeg, cx, cy)
        val ppd = s * 0.0115f // pixels per degree
        val off = pitchDeg * ppd // nose up -> ladder moves down
        for (deg in -40..40 step 10) {
            val y = cy + off - deg * ppd
            if (y < cy - s * 0.4f || y > cy + s * 0.4f) continue
            if (deg == 0) {
                c.drawLine(cx - s * 0.45f, y, cx - s * 0.07f, y, p)
                c.drawLine(cx + s * 0.07f, y, cx + s * 0.45f, y, p)
            } else {
                val inner = s * 0.06f
                val outer = s * 0.17f
                val tick = if (deg > 0) s * 0.02f else -s * 0.02f
                if (deg > 0) {
                    c.drawLine(cx - outer, y, cx - inner, y, p)
                    c.drawLine(cx + inner, y, cx + outer, y, p)
                } else { // negative = dashed
                    val seg = (outer - inner) / 5f
                    for (k in 0 until 5 step 2) {
                        c.drawLine(cx - inner - seg * k, y, cx - inner - seg * (k + 1), y, p)
                        c.drawLine(cx + inner + seg * k, y, cx + inner + seg * (k + 1), y, p)
                    }
                }
                c.drawLine(cx - outer, y, cx - outer, y + tick, p)
                c.drawLine(cx + outer, y, cx + outer, y + tick, p)
                text(c, abs(deg).toString(), cx - outer - s * 0.03f, y + s * 0.012f, s * 0.04f, Paint.Align.RIGHT)
                text(c, abs(deg).toString(), cx + outer + s * 0.03f, y + s * 0.012f, s * 0.04f, Paint.Align.LEFT)
            }
        }
        c.restore()

        // --- centre pipper + wings (aircraft reference)
        c.drawCircle(cx, cy, s * 0.028f, p)
        c.drawLine(cx - s * 0.11f, cy, cx - s * 0.05f, cy, p)
        c.drawLine(cx + s * 0.05f, cy, cx + s * 0.11f, cy, p)
        c.drawLine(cx, cy - s * 0.05f, cx, cy - s * 0.085f, p)
        p.style = Paint.Style.FILL
        c.drawCircle(cx, cy, t * 0.5f, p)
        p.style = Paint.Style.STROKE

        // --- roll scale on top with moving pointer
        val rr = s * 0.4f
        for (a in intArrayOf(-45, -30, -20, -10, 0, 10, 20, 30, 45)) {
            val rad = Math.toRadians((a - 90).toDouble())
            val len = if (a % 30 == 0) s * 0.035f else s * 0.02f
            c.drawLine(
                cx + (rr * cos(rad)).toFloat(), cy + (rr * sin(rad)).toFloat(),
                cx + ((rr - len) * cos(rad)).toFloat(), cy + ((rr - len) * sin(rad)).toFloat(), p
            )
        }
        val pr = Math.toRadians((-rollDeg.coerceIn(-60f, 60f) - 90).toDouble())
        val px = cx + ((rr - s * 0.05f) * cos(pr)).toFloat()
        val py = cy + ((rr - s * 0.05f) * sin(pr)).toFloat()
        path.reset()
        path.moveTo(px, py)
        path.lineTo(px - s * 0.02f, py + s * 0.032f)
        path.lineTo(px + s * 0.02f, py + s * 0.032f)
        path.close()
        c.save()
        c.rotate(-rollDeg.coerceIn(-60f, 60f), px, py)
        c.drawPath(path, p)
        c.restore()

        // --- heading tape (bottom)
        val ty = s * 0.93f
        val half = s * 0.3f
        c.save()
        c.clipRect(cx - half, ty - s * 0.1f, cx + half, ty + s * 0.07f)
        val ppdH = s * 0.009f
        val base = (headingDeg / 5f).toInt() * 5
        for (k in -40..40) {
            val a = base + k * 5
            val x = cx + (a - headingDeg) * ppdH
            if (x < cx - half || x > cx + half) continue
            val norm = ((a % 360) + 360) % 360
            val major = norm % 10 == 0
            c.drawLine(x, ty, x, ty - if (major) s * 0.035f else s * 0.02f, p)
            if (norm % 30 == 0) {
                val lbl = when (norm) { 0 -> "N"; 90 -> "E"; 180 -> "S"; 270 -> "W"; else -> (norm / 10).toString().padStart(2, '0') }
                text(c, lbl, x, ty + s * 0.045f, s * 0.04f, Paint.Align.CENTER)
            }
        }
        c.restore()
        path.reset()
        path.moveTo(cx, ty - s * 0.04f)
        path.lineTo(cx - s * 0.02f, ty - s * 0.075f)
        path.lineTo(cx + s * 0.02f, ty - s * 0.075f)
        path.close()
        c.drawPath(path, p)
        val hdg = if (haveHeading) headingDeg.roundToInt() % 360 else -1
        text(c, if (hdg < 0) "---" else hdg.toString().padStart(3, '0'), cx, ty - s * 0.095f, s * 0.045f, Paint.Align.CENTER)

        // --- G meter (left) and altitude (right)
        val bx = s * 0.02f
        val by = cy - s * 0.04f
        box(c, bx, by, s * 0.2f, s * 0.085f)
        text(c, String.format(java.util.Locale.US, "%.1fG", g), bx + s * 0.1f, by + s * 0.062f, s * 0.045f, Paint.Align.CENTER)
        text(c, String.format(java.util.Locale.US, "MAX %.1f", gMax), bx + s * 0.1f, by + s * 0.14f, s * 0.033f, Paint.Align.CENTER)
        val ax = s - s * 0.22f
        box(c, ax, by, s * 0.2f, s * 0.085f)
        val alt = if (altM.isNaN()) "---" else altM.roundToInt().toString()
        text(c, alt, ax + s * 0.1f, by + s * 0.062f, s * 0.045f, Paint.Align.CENTER)
        text(c, "ALT m", ax + s * 0.1f, by + s * 0.14f, s * 0.033f, Paint.Align.CENTER)
    }

    private fun box(c: Canvas, x: Float, y: Float, w: Float, h: Float) {
        c.drawRect(x, y, x + w, y + h, p)
    }

    private fun text(c: Canvas, s: String, x: Float, y: Float, size: Float, align: Paint.Align) {
        val oldStyle = p.style
        val oldW = p.strokeWidth
        p.textSize = size
        p.textAlign = align
        val outline = (p.color ushr 24) == 0xCC
        if (outline) {
            p.style = Paint.Style.FILL_AND_STROKE
            p.strokeWidth = oldW
        } else {
            p.style = Paint.Style.FILL
        }
        c.drawText(s, x, y, p)
        p.style = oldStyle
        p.strokeWidth = oldW
    }
}

/**
 * Vector icons used by Quick Tools: screenshot, record, clean, network, mic, bypass, alert,
 * sniper, heads-up, DND, gesture guard, keep-screen-on and performance. [active] marks on state.
 */
class ToolIconView(ctx: Context, private val kind: Int) : View(ctx), Toggleable {
    override var active = false
        set(v) {
            field = v
            invalidate()
        }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(c: Canvas) {
        val s = minOf(width, height).toFloat()
        val cx = width / 2f
        val cy = height / 2f
        val x0 = cx - s / 2f
        val y0 = cy - s / 2f
        p.style = Paint.Style.STROKE
        p.strokeWidth = s * 0.08f
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        p.color = 0xFFFFFFFF.toInt()
        // helpers: map a 0..100 design grid onto the icon square
        fun gx(v: Float) = x0 + s * v / 100f
        fun gy(v: Float) = y0 + s * v / 100f
        when (kind) {
            0 -> { // viewfinder corners + centre dot
                val a = s * 0.22f
                val l = x0 + s * 0.12f
                val r = x0 + s * 0.88f
                val t = y0 + s * 0.12f
                val b = y0 + s * 0.88f
                for ((px, py, dx, dy) in listOf(
                    arrayOf(l, t, 1f, 1f), arrayOf(r, t, -1f, 1f),
                    arrayOf(l, b, 1f, -1f), arrayOf(r, b, -1f, -1f)
                )) {
                    c.drawLine(px, py, px + dx * a, py, p)
                    c.drawLine(px, py, px, py + dy * a, p)
                }
                p.style = Paint.Style.FILL
                p.color = GS.ACCENT
                c.drawCircle(cx, cy, s * 0.13f, p)
            }
            1 -> { // record: ring + dot (square while recording)
                c.drawCircle(cx, cy, s * 0.4f, p)
                p.style = Paint.Style.FILL
                p.color = GS.ACCENT
                if (active) c.drawRoundRect(cx - s * 0.16f, cy - s * 0.16f, cx + s * 0.16f, cy + s * 0.16f, s * 0.04f, s * 0.04f, p)
                else c.drawCircle(cx, cy, s * 0.2f, p)
            }
            3 -> { // Dual Internet: Wi-Fi fan + mobile signal bars (bars light up when on)
                for (r in floatArrayOf(14f, 26f, 38f)) {
                    c.drawArc(
                        android.graphics.RectF(gx(36f - r), gy(80f - r), gx(36f + r), gy(80f + r)),
                        225f, 90f, false, p
                    )
                }
                p.style = Paint.Style.FILL
                c.drawCircle(gx(36f), gy(80f), s * 0.05f, p)
                p.style = Paint.Style.STROKE
                p.strokeWidth = s * 0.13f
                p.color = if (active) GS.ACCENT else 0x99FFFFFF.toInt()
                val heights = floatArrayOf(16f, 30f, 44f)
                for (i in 0..2) {
                    val bx = 66f + i * 11f
                    c.drawLine(gx(bx), gy(90f), gx(bx), gy(90f - heights[i]), p)
                }
            }
            4 -> { // Microphone (slashed while muted)
                c.drawRoundRect(gx(38f), gy(12f), gx(62f), gy(52f), s * 0.12f, s * 0.12f, p)
                c.drawArc(android.graphics.RectF(gx(26f), gy(32f), gx(74f), gy(70f)), 0f, 180f, false, p)
                c.drawLine(gx(50f), gy(70f), gx(50f), gy(86f), p)
                c.drawLine(gx(38f), gy(88f), gx(62f), gy(88f), p)
                if (active) {
                    p.color = GS.ACCENT
                    p.strokeWidth = s * 0.11f
                    c.drawLine(gx(20f), gy(14f), gx(80f), gy(90f), p)
                }
            }
            5 -> { // Bypass Charging: battery + bolt with an arrow arching over it (bolt turns green when on)
                c.drawArc(android.graphics.RectF(gx(14f), gy(12f), gx(86f), gy(84f)), 200f, 140f, false, p)
                val th = Math.toRadians(340.0)
                val ex = 50f + 36f * cos(th).toFloat()
                val ey = 48f + 36f * sin(th).toFloat()
                val back = atan2(cos(th).toFloat(), (-sin(th)).toFloat()) + Math.PI.toFloat()
                for (sgn in floatArrayOf(-1f, 1f)) {
                    val a = back + sgn * 0.5f
                    c.drawLine(gx(ex), gy(ey), gx(ex + 11f * cos(a)), gy(ey + 11f * sin(a)), p)
                }
                c.drawRoundRect(gx(14f), gy(44f), gx(80f), gy(80f), s * 0.1f, s * 0.1f, p)
                p.style = Paint.Style.FILL
                c.drawRoundRect(gx(80f), gy(54f), gx(88f), gy(70f), s * 0.03f, s * 0.03f, p)
                p.color = if (active) 0xFF39FF6A.toInt() else GS.ACCENT
                val bolt = Path()
                bolt.moveTo(gx(50f), gy(48f))
                bolt.lineTo(gx(38f), gy(65f))
                bolt.lineTo(gx(47f), gy(65f))
                bolt.lineTo(gx(43f), gy(78f))
                bolt.lineTo(gx(60f), gy(60f))
                bolt.lineTo(gx(51f), gy(60f))
                bolt.lineTo(gx(56f), gy(48f))
                bolt.close()
                c.drawPath(bolt, p)
            }
            6 -> { // notification bell
                c.drawCircle(gx(50f), gy(48f), s * 0.27f, p)
                c.drawLine(gx(30f), gy(73f), gx(70f), gy(73f), p)
                c.drawLine(gx(42f), gy(82f), gx(58f), gy(82f), p)
                if (active) { p.color = GS.ACCENT; p.style = Paint.Style.FILL; c.drawCircle(gx(72f), gy(26f), s * 0.10f, p) }
            }
            7 -> { // scope reticle
                c.drawCircle(cx, cy, s * 0.32f, p)
                c.drawLine(gx(50f), gy(8f), gx(50f), gy(28f), p)
                c.drawLine(gx(50f), gy(72f), gx(50f), gy(92f), p)
                c.drawLine(gx(8f), gy(50f), gx(28f), gy(50f), p)
                c.drawLine(gx(72f), gy(50f), gx(92f), gy(50f), p)
            }
            8 -> { // two overlapping app windows
                c.drawRoundRect(gx(18f), gy(22f), gx(72f), gy(76f), s * 0.08f, s * 0.08f, p)
                c.drawRoundRect(gx(34f), gy(38f), gx(86f), gy(90f), s * 0.08f, s * 0.08f, p)
            }
            9 -> { // blocked notification banner
                c.drawRoundRect(gx(14f), gy(22f), gx(86f), gy(78f), s * 0.08f, s * 0.08f, p)
                c.drawLine(gx(26f), gy(40f), gx(60f), gy(40f), p)
                p.color = GS.ACCENT
                p.strokeWidth = s * 0.11f
                c.drawLine(gx(22f), gy(18f), gx(78f), gy(84f), p)
            }
            10 -> { // Do Not Disturb moon
                p.style = Paint.Style.FILL
                c.drawCircle(gx(46f), gy(50f), s * 0.30f, p)
                p.color = GS.CHIP
                c.drawCircle(gx(60f), gy(38f), s * 0.27f, p)
            }
            11 -> { // gesture guard: edge with protected arrows
                c.drawLine(gx(28f), gy(14f), gx(28f), gy(86f), p)
                c.drawLine(gx(42f), gy(34f), gx(76f), gy(34f), p)
                c.drawLine(gx(76f), gy(34f), gx(66f), gy(24f), p)
                c.drawLine(gx(76f), gy(34f), gx(66f), gy(44f), p)
                c.drawLine(gx(42f), gy(66f), gx(76f), gy(66f), p)
                c.drawLine(gx(42f), gy(66f), gx(52f), gy(56f), p)
                c.drawLine(gx(42f), gy(66f), gx(52f), gy(76f), p)
            }
            12 -> { // screen with lock
                c.drawRoundRect(gx(16f), gy(18f), gx(84f), gy(82f), s * 0.08f, s * 0.08f, p)
                c.drawRect(gx(42f), gy(44f), gx(58f), gy(66f), p)
                c.drawArc(android.graphics.RectF(gx(43f), gy(34f), gx(57f), gy(52f)), 180f, 180f, false, p)
            }
            13 -> { // performance gauge
                c.drawArc(android.graphics.RectF(gx(18f), gy(18f), gx(82f), gy(82f)), 180f, 180f, false, p)
                c.drawLine(gx(50f), gy(50f), gx(70f), gy(28f), p)
                p.style = Paint.Style.FILL
                p.color = if (active) GS.ACCENT else 0xFFFFFFFF.toInt()
                c.drawCircle(gx(50f), gy(50f), s * 0.08f, p)
            }
            14 -> { // Color Inversion: circle with the right half filled
                val r = s * 0.36f
                c.drawCircle(cx, cy, r, p)
                p.style = Paint.Style.FILL
                p.color = if (active) GS.ACCENT else 0xFFFFFFFF.toInt()
                val half = Path()
                half.moveTo(cx, cy - r)
                half.arcTo(android.graphics.RectF(cx - r, cy - r, cx + r, cy + r), -90f, 180f)
                half.close()
                c.drawPath(half, p)
            }
            15 -> { // SIM card: cut corner, chip (filled while a SIM option is active)
                val sim = Path()
                sim.moveTo(gx(26f), gy(10f))
                sim.lineTo(gx(60f), gy(10f))
                sim.lineTo(gx(76f), gy(27f))
                sim.lineTo(gx(76f), gy(90f))
                sim.lineTo(gx(26f), gy(90f))
                sim.close()
                c.drawPath(sim, p)
                if (active) {
                    p.style = Paint.Style.FILL
                    p.color = GS.ACCENT
                    c.drawRoundRect(gx(38f), gy(46f), gx(64f), gy(74f), s * 0.05f, s * 0.05f, p)
                    p.style = Paint.Style.STROKE
                    p.color = 0xFFFFFFFF.toInt()
                }
                c.drawRoundRect(gx(38f), gy(46f), gx(64f), gy(74f), s * 0.05f, s * 0.05f, p)
                c.drawLine(gx(38f), gy(60f), gx(64f), gy(60f), p)
                c.drawLine(gx(51f), gy(46f), gx(51f), gy(74f), p)
            }
            17 -> { // touch sampling rate: a fingertip with waves above it
                c.drawArc(android.graphics.RectF(gx(30f), gy(52f), gx(70f), gy(92f)), 220f, 100f, false, p)
                c.drawArc(android.graphics.RectF(gx(12f), gy(34f), gx(88f), gy(110f)), 220f, 100f, false, p)
                p.style = Paint.Style.FILL
                p.color = if (active) GS.ACCENT else 0xFFFFFFFF.toInt()
                c.drawCircle(gx(50f), gy(72f), s * 0.08f, p)
            }
            16 -> { // apps: three squares and a diamond (Floating Window panel button)
                p.strokeWidth = s * 0.10f
                p.color = 0xFFE8E8EE.toInt()
                c.drawRect(gx(10f), gy(10f), gx(42f), gy(42f), p)
                c.drawRect(gx(10f), gy(58f), gx(42f), gy(90f), p)
                c.drawRect(gx(58f), gy(58f), gx(90f), gy(90f), p)
                val dia = Path()
                dia.moveTo(gx(74f), gy(8f))
                dia.lineTo(gx(92f), gy(26f))
                dia.lineTo(gx(74f), gy(44f))
                dia.lineTo(gx(56f), gy(26f))
                dia.close()
                c.drawPath(dia, p)
            }
            else -> { // RAM chip with pins
                val l = x0 + s * 0.22f
                val r = x0 + s * 0.78f
                val t = y0 + s * 0.22f
                val b = y0 + s * 0.78f
                c.drawRoundRect(l, t, r, b, s * 0.08f, s * 0.08f, p)
                for (i in 0..2) {
                    val f = 0.36f + i * 0.14f
                    c.drawLine(x0 + s * f, t, x0 + s * f, y0 + s * 0.08f, p)
                    c.drawLine(x0 + s * f, b, x0 + s * f, y0 + s * 0.92f, p)
                }
                p.style = Paint.Style.FILL
                p.color = GS.ACCENT
                c.drawRect(cx - s * 0.1f, cy - s * 0.1f, cx + s * 0.1f, cy + s * 0.1f, p)
            }
        }
    }
}
