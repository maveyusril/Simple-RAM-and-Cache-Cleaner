package android.gamespace

import java.util.Locale

/** Display filters. One engine: colour matrix via SurfaceFlinger transaction 1015 (root). */
object Filters {

    class Filter(val id: String, val nameRes: Int, val matrix: FloatArray?)

    private const val LR = 0.3086f
    private const val LG = 0.6094f
    private const val LB = 0.0820f

    /** rows are [r, g, b, offset]; result is the column-major 4x4 SurfaceFlinger expects */
    private fun pack(r: FloatArray, g: FloatArray, b: FloatArray) = floatArrayOf(
        r[0], g[0], b[0], 0f,
        r[1], g[1], b[1], 0f,
        r[2], g[2], b[2], 0f,
        r[3], g[3], b[3], 1f
    )

    private fun build(
        sat: Float, contrast: Float,
        gr: Float, gg: Float, gb: Float, bright: Float
    ): FloatArray {
        val s = sat
        val off = 0.5f * (1f - contrast) + bright
        fun row(a: Float, b: Float, c: Float, gain: Float) = floatArrayOf(
            a * contrast * gain, b * contrast * gain, c * contrast * gain, off * gain
        )
        return pack(
            row(LR * (1 - s) + s, LG * (1 - s), LB * (1 - s), gr),
            row(LR * (1 - s), LG * (1 - s) + s, LB * (1 - s), gg),
            row(LR * (1 - s), LG * (1 - s), LB * (1 - s) + s, gb)
        )
    }

    private val nightVision = pack(
        floatArrayOf(0.036f, 0.071f, 0.013f, 0f),
        floatArrayOf(0.510f, 1.003f, 0.187f, 0.04f),
        floatArrayOf(0.054f, 0.106f, 0.020f, 0f)
    )

    private val negative = pack(
        floatArrayOf(-1f, 0f, 0f, 1f),
        floatArrayOf(0f, -1f, 0f, 1f),
        floatArrayOf(0f, 0f, -1f, 1f)
    )

    // Night vision in bright light blue: the luminance is boosted (like the green version) and
    // spread over all channels with weights R 0.45 / G 0.85 / B 1.0, so it reads as sky blue
    // instead of a dark, purple-ish blue.
    private val nightBlue = pack(
        floatArrayOf(0.236f, 0.466f, 0.063f, 0.03f),
        floatArrayOf(0.446f, 0.881f, 0.119f, 0.05f),
        floatArrayOf(0.525f, 1.036f, 0.139f, 0.08f)
    )

    // Eye+: lifts the shadows (dark corners), a bit more contrast and colour separation, and a
    // lower green gain so green foliage no longer swallows skin / clothing / gear colours.
    // Tune the numbers: build(saturation, contrast, redGain, greenGain, blueGain, brightness).
    private val eyePlus = build(1.30f, 1.15f, 1.08f, 0.92f, 1.05f, 0.16f)

    val ALL: List<Filter> = listOf(
        Filter("off", R.string.filter_off, null),
        Filter("eyeplus", R.string.filter_eyeplus, eyePlus),
        Filter("night", R.string.filter_night, nightVision),
        Filter("nightblue", R.string.filter_nightblue, nightBlue),
        Filter("bw", R.string.filter_bw, build(0f, 1f, 1f, 1f, 1f, 0f)),
        Filter("negative", R.string.filter_negative, negative),
        Filter("eye", R.string.filter_eye, build(0.95f, 1.0f, 1.0f, 0.92f, 0.72f, 0f))
    )

    fun find(id: String): Filter = ALL.firstOrNull { it.id == id } ?: ALL[0]

    /** Call off the main thread. */
    fun applyMatrix(m: FloatArray) {
        val sb = StringBuilder("service call SurfaceFlinger 1015 i32 1")
        for (v in m) sb.append(" f ").append(String.format(Locale.US, "%.4f", v))
        Root.run(sb.toString())
    }

    /** Call off the main thread. */
    fun clearMatrix() {
        Root.run("service call SurfaceFlinger 1015 i32 0")
    }
}
