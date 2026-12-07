package android.gamespace

import android.content.Context
import java.io.File

/**
 * Root scripts that ship inside the APK (files in `assets`, named `gs_*.sh`). A script always matches this version of the
 * app. It is copied to /data/adb/gamespace with root, where root can run it whatever SELinux does
 * to app files, and only copied again when its content changed.
 */
object RootScripts {

    const val DIR = "/data/adb/gamespace"

    private val ready = HashSet<String>()

    /** Path of an asset script as root sees it, or null when there is no root / it cannot be copied. */
    @Synchronized
    fun path(ctx: Context, asset: String): String? {
        val dst = "$DIR/$asset"
        if (asset in ready) return dst
        val app = ctx.applicationContext
        val src = File(app.filesDir, asset)
        try {
            val bytes = app.assets.open(asset).use { it.readBytes() }
            if (!src.exists() || !src.readBytes().contentEquals(bytes)) src.writeBytes(bytes)
        } catch (e: Exception) {
            return null
        }
        val from = src.absolutePath
        val out = Root.run(
            "mkdir -p $DIR && { cmp -s '$from' $dst || cp -f '$from' $dst; } && chmod 755 $dst && echo GS_OK"
        )
        if (out?.contains("GS_OK") != true) return null
        ready.add(asset)
        return dst
    }

    /** Runs `sh <script> <args>` as root and returns its output (null = no root). Blocking. */
    fun run(ctx: Context, asset: String, args: String): String? {
        val script = path(ctx, asset) ?: return null
        return Root.run("sh $script $args")
    }
}
