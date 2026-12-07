package android.gamespace

import android.os.SystemClock
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter

/** Minimal root shell helper (Magisk / KernelSU `su`). Never call on the main thread. */
object Root {

    fun run(cmd: String): String? = try {
        val p = ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        p.waitFor()
        out
    } catch (e: Exception) {
        null
    }

    /** Fire and forget (for long running commands such as screenrecord). */
    fun spawn(cmd: String) {
        try {
            ProcessBuilder("su", "-c", "$cmd > /dev/null 2>&1").start()
        } catch (_: Exception) {
        }
    }

    fun available(): Boolean = run("id")?.contains("uid=0") == true
}

/**
 * One long-lived root shell for frequent calls (HUD sampling, slider writes),
 * so we do not spawn a new `su` process every second.
 */
object RootSession {
    private const val MARK = "__GS_END__"

    private var proc: Process? = null
    private var writer: OutputStreamWriter? = null
    private var reader: BufferedReader? = null
    private var retryAfter = 0L

    @Synchronized
    fun exec(cmd: String): String? {
        if (SystemClock.elapsedRealtime() < retryAfter) return null
        return try {
            if (proc?.isAlive != true) open()
            val w = writer ?: throw IOException("no shell")
            val r = reader ?: throw IOException("no shell")
            w.write(cmd + "\necho " + MARK + "\n")
            w.flush()
            val sb = StringBuilder()
            while (true) {
                val line = r.readLine() ?: throw IOException("eof")
                if (line == MARK) break
                sb.append(line).append('\n')
            }
            sb.toString()
        } catch (e: Exception) {
            close()
            retryAfter = SystemClock.elapsedRealtime() + 15_000
            null
        }
    }

    private fun open() {
        val p = ProcessBuilder("su").redirectErrorStream(true).start()
        proc = p
        writer = OutputStreamWriter(p.outputStream)
        reader = BufferedReader(InputStreamReader(p.inputStream))
    }

    @Synchronized
    fun close() {
        try {
            proc?.destroy()
        } catch (_: Exception) {
        }
        proc = null
        writer = null
        reader = null
    }
}
