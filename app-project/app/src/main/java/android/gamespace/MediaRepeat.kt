package android.gamespace

import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock

/**
 * "Repeat one" for any player: shortly before the current track ends it seeks back to 0.
 * Needs the same MEDIA_CONTENT_CONTROL access as [MediaPanel]; it quietly does nothing without it.
 * The overlay calls [check] about once a second, only while a game is open and repeat is on.
 */
object MediaRepeat {
    private var lastSeek = 0L

    fun pick(ctx: Context): MediaController? {
        val msm = ctx.getSystemService(MediaSessionManager::class.java) ?: return null
        val list = try {
            msm.getActiveSessions(null)
        } catch (e: Exception) {
            return null
        }
        if (list.isEmpty()) return null
        fun playing(c: MediaController) = c.playbackState?.state == PlaybackState.STATE_PLAYING
        return list.firstOrNull { it.packageName == YT_MUSIC && playing(it) }
            ?: list.firstOrNull { playing(it) }
            ?: list.firstOrNull { it.packageName == YT_MUSIC }
            ?: list[0]
    }

    fun check(ctx: Context) {
        val c = pick(ctx) ?: return
        val st = c.playbackState ?: return
        if (st.state != PlaybackState.STATE_PLAYING) return
        val dur = c.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        if (dur < 5_000L) return
        val now = SystemClock.elapsedRealtime()
        var pos = st.position
        if (pos < 0) return
        pos += ((now - st.lastPositionUpdateTime) * st.playbackSpeed).toLong()
        if (dur - pos <= 1_800L && now - lastSeek > 4_000L) {
            lastSeek = now
            c.transportControls.seekTo(0L)
        }
    }

    const val YT_MUSIC = "com.google.android.apps.youtube.music"
}
