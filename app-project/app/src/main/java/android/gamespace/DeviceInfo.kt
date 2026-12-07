package android.gamespace

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20
import android.os.Build
import android.os.Environment
import android.os.StatFs

/** Static device facts (name, full chipset name, GPU, Android) and storage usage. */
object DeviceInfo {

    @Volatile
    var gpu: String = ""
        private set

    private var gpuLoading = false

    val name: String by lazy {
        val market = listOf(
            "ro.product.marketname", "ro.product.vendor.marketname", "ro.product.odm.marketname",
            "ro.config.marketing_name", "ro.vivo.market.name", "ro.oppo.market.name"
        ).map { prop(it) }.firstOrNull { it.isNotBlank() }
        val brand = Build.MANUFACTURER.replaceFirstChar { it.uppercase() }
        val model = market ?: Build.MODEL
        if (model.startsWith(brand, ignoreCase = true)) model else "$brand $model"
    }

    val android: String get() = "Android ${Build.VERSION.RELEASE}"

    val chipset: String by lazy { resolveChipset() }

    /** Reads the GPU name through a throw-away EGL context (no root needed). */
    fun loadGpu(done: () -> Unit) {
        if (gpu.isNotEmpty() || gpuLoading) {
            done()
            return
        }
        gpuLoading = true
        Thread {
            gpu = eglRenderer().replace("(TM)", "").replace("  ", " ").trim()
            gpuLoading = false
            done()
        }.start()
    }

    /** Used share of the internal storage, 0..100, and "used / total" text. */
    fun storage(): Pair<Int, String> {
        return try {
            val st = StatFs(Environment.getDataDirectory().path)
            val total = st.totalBytes
            val used = total - st.availableBytes
            val pct = if (total > 0) (used * 100 / total).toInt().coerceIn(0, 100) else 0
            Pair(pct, "${gb(used)} / ${gb(total)}")
        } catch (e: Exception) {
            Pair(0, "--")
        }
    }

    fun gb(bytes: Long): String {
        val g = bytes / 1_073_741_824.0
        return if (g >= 100) "%.0f GB".format(g) else "%.1f GB".format(g)
    }

    // ------------------------------------------------------------ internals

    private fun prop(key: String): String = try {
        val c = Class.forName("android.os.SystemProperties")
        (c.getMethod("get", String::class.java).invoke(null, key) as? String).orEmpty().trim()
    } catch (_: Throwable) {
        ""
    }

    private fun eglRenderer(): String = try {
        val d = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val ver = IntArray(2)
        EGL14.eglInitialize(d, ver, 0, ver, 1)
        val attrs = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_NONE
        )
        val cfgs = arrayOfNulls<EGLConfig>(1)
        val n = IntArray(1)
        EGL14.eglChooseConfig(d, attrs, 0, cfgs, 0, 1, n, 0)
        val ctx = EGL14.eglCreateContext(
            d, cfgs[0], EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0
        )
        val surf = EGL14.eglCreatePbufferSurface(
            d, cfgs[0], intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0
        )
        EGL14.eglMakeCurrent(d, surf, surf, ctx)
        val r = GLES20.glGetString(GLES20.GL_RENDERER) ?: ""
        EGL14.eglMakeCurrent(d, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(d, surf)
        EGL14.eglDestroyContext(d, ctx)
        r
    } catch (_: Throwable) {
        ""
    }

    // ------------------------------------------------------------ chipset names

    private fun resolveChipset(): String {
        val cands = ArrayList<String>()
        if (Build.VERSION.SDK_INT >= 31) cands.add(Build.SOC_MODEL)
        cands.addAll(
            listOf(
                prop("ro.soc.model"), prop("ro.board.platform"), prop("ro.hardware"),
                prop("ro.hardware.chipname"), Build.HARDWARE, Build.BOARD
            )
        )
        val keys = cands.map { it.trim().uppercase() }.filter { it.isNotEmpty() && it != "UNKNOWN" }

        for (k in keys) {
            MEDIATEK[k]?.let {
                val ultra = k == "MT6899" &&
                    Build.MANUFACTURER.lowercase() in setOf("xiaomi", "redmi", "poco")
                return "MediaTek $it" + if (ultra) " Ultra" else ""
            }
            QUALCOMM[k]?.let { return "Qualcomm Snapdragon $it" }
            EXYNOS[k]?.let { return "Samsung Exynos $it" }
            TENSOR[k]?.let { return "Google Tensor$it" }
            if (k.startsWith("TENSOR")) return "Google " + k.lowercase().replaceFirstChar { it.uppercase() }
        }
        // not in the tables: vendor + raw model, never an empty string
        val vendor = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MANUFACTURER else ""
        val raw = keys.firstOrNull().orEmpty()
        return listOf(vendor.takeIf { it.isNotBlank() && !it.equals("unknown", true) }, raw.ifEmpty { Build.HARDWARE })
            .filterNotNull().joinToString(" ")
    }

    private val MEDIATEK = mapOf(
        "MT6993" to "Dimensity 9500", "MT6991" to "Dimensity 9400", "MT6989" to "Dimensity 9300",
        "MT6985" to "Dimensity 9200", "MT6983" to "Dimensity 9000", "MT6899" to "Dimensity 8400",
        "MT6897" to "Dimensity 8300", "MT6895" to "Dimensity 8100", "MT6886" to "Dimensity 7200",
        "MT6878" to "Dimensity 7300", "MT6893" to "Dimensity 1200", "MT6891" to "Dimensity 1100",
        "MT6889" to "Dimensity 1000", "MT6877" to "Dimensity 900", "MT6785" to "Helio G90T",
        "MT6789" to "Helio G99", "MT6781" to "Helio G96"
    )

    private val QUALCOMM = mapOf(
        "SM8850" to "8 Elite Gen 5", "SM8750" to "8 Elite", "SUN" to "8 Elite",
        "SM8650" to "8 Gen 3", "PINEAPPLE" to "8 Gen 3", "SM8635" to "8s Gen 3", "SM8735" to "8s Gen 4",
        "SM8550" to "8 Gen 2", "KALAMA" to "8 Gen 2", "SM8475" to "8+ Gen 1", "SM8450" to "8 Gen 1",
        "TARO" to "8 Gen 1", "SM8350" to "888", "LAHAINA" to "888", "SM8250" to "865", "KONA" to "865",
        "SM7675" to "7+ Gen 3", "SM7550" to "7 Gen 3", "SM7475" to "7+ Gen 2", "SM7450" to "7 Gen 1",
        "SM7435" to "7s Gen 2", "SM7325" to "778G", "SM6475" to "6 Gen 3", "SM6450" to "6 Gen 1",
        "SM6375" to "695 5G", "SM6225" to "680 4G", "SM6115" to "662", "SM4450" to "4 Gen 2"
    )

    private val EXYNOS = mapOf(
        "S5E9955" to "2500", "S5E9945" to "2400", "S5E9925" to "2200", "S5E9840" to "2100",
        "S5E9830" to "990", "S5E8855" to "1580", "S5E8845" to "1480", "S5E8835" to "1380",
        "S5E8825" to "1280", "S5E8535" to "1330"
    )

    private val TENSOR = mapOf(
        "GS101" to "", "GS201" to " G2", "ZUMA" to " G3", "ZUMAPRO" to " G4", "LAGUNA" to " G5"
    )
}
