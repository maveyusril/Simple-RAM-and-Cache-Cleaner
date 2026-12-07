package android.gamespace

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import java.util.Locale
import kotlin.math.min

private enum class MediaIcon { PLAY, PAUSE, PREV, NEXT, REPEAT, SHUFFLE }

/** A transport icon drawn with a canvas (or a drawable borrowed from the player app). */
private class IconView(ctx: Context, var icon: MediaIcon, var tint: Int) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    var badge = false            // "1" inside the repeat icon = repeat one
    var external: Drawable? = null

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val s = min(width, height) * 0.30f
        p.color = tint
        p.style = Paint.Style.FILL
        path.reset()

        external?.let {
            val h = (s * 2.2f).toInt()
            it.setBounds((cx - h / 2f).toInt(), (cy - h / 2f).toInt(), (cx + h / 2f).toInt(), (cy + h / 2f).toInt())
            it.draw(c)
            return
        }

        when (icon) {
            MediaIcon.PLAY -> {
                path.moveTo(cx - s * 0.62f, cy - s)
                path.lineTo(cx + s * 0.95f, cy)
                path.lineTo(cx - s * 0.62f, cy + s)
                path.close()
                p.strokeJoin = Paint.Join.ROUND
                p.style = Paint.Style.FILL_AND_STROKE
                p.strokeWidth = s * 0.25f
                c.drawPath(path, p)
            }
            MediaIcon.PAUSE -> {
                c.drawRoundRect(RectF(cx - s * 0.82f, cy - s, cx - s * 0.18f, cy + s), s * 0.3f, s * 0.3f, p)
                c.drawRoundRect(RectF(cx + s * 0.18f, cy - s, cx + s * 0.82f, cy + s), s * 0.3f, s * 0.3f, p)
            }
            MediaIcon.PREV -> {
                c.drawRoundRect(RectF(cx - s, cy - s, cx - s * 0.62f, cy + s), s * 0.15f, s * 0.15f, p)
                path.moveTo(cx + s, cy - s * 0.95f)
                path.lineTo(cx - s * 0.45f, cy)
                path.lineTo(cx + s, cy + s * 0.95f)
                path.close()
                p.strokeJoin = Paint.Join.ROUND
                p.style = Paint.Style.FILL_AND_STROKE
                p.strokeWidth = s * 0.2f
                c.drawPath(path, p)
            }
            MediaIcon.NEXT -> {
                c.drawRoundRect(RectF(cx + s * 0.62f, cy - s, cx + s, cy + s), s * 0.15f, s * 0.15f, p)
                path.moveTo(cx - s, cy - s * 0.95f)
                path.lineTo(cx + s * 0.45f, cy)
                path.lineTo(cx - s, cy + s * 0.95f)
                path.close()
                p.strokeJoin = Paint.Join.ROUND
                p.style = Paint.Style.FILL_AND_STROKE
                p.strokeWidth = s * 0.2f
                c.drawPath(path, p)
            }
            MediaIcon.REPEAT -> {
                p.style = Paint.Style.STROKE
                p.strokeWidth = s * 0.26f
                p.strokeCap = Paint.Cap.ROUND
                c.drawRoundRect(RectF(cx - s, cy - s * 0.62f, cx + s, cy + s * 0.62f), s * 0.5f, s * 0.5f, p)
                p.style = Paint.Style.FILL
                path.moveTo(cx + s * 0.1f, cy - s)
                path.lineTo(cx + s * 0.1f, cy - s * 0.24f)
                path.lineTo(cx + s * 0.78f, cy - s * 0.62f)
                path.close()
                path.moveTo(cx - s * 0.1f, cy + s * 0.24f)
                path.lineTo(cx - s * 0.1f, cy + s)
                path.lineTo(cx - s * 0.78f, cy + s * 0.62f)
                path.close()
                c.drawPath(path, p)
                if (badge) {
                    p.textSize = s * 0.95f
                    p.typeface = Typeface.DEFAULT_BOLD
                    p.textAlign = Paint.Align.CENTER
                    c.drawText("1", cx, cy + s * 0.32f, p)
                }
            }
            MediaIcon.SHUFFLE -> {
                p.style = Paint.Style.STROKE
                p.strokeWidth = s * 0.26f
                p.strokeCap = Paint.Cap.ROUND
                path.moveTo(cx - s, cy - s * 0.55f)
                path.cubicTo(cx, cy - s * 0.55f, cx, cy + s * 0.55f, cx + s * 0.7f, cy + s * 0.55f)
                path.moveTo(cx - s, cy + s * 0.55f)
                path.cubicTo(cx, cy + s * 0.55f, cx, cy - s * 0.55f, cx + s * 0.7f, cy - s * 0.55f)
                c.drawPath(path, p)
                p.style = Paint.Style.FILL
                path.reset()
                path.moveTo(cx + s * 0.55f, cy - s * 1.0f)
                path.lineTo(cx + s * 1.05f, cy - s * 0.55f)
                path.lineTo(cx + s * 0.55f, cy - s * 0.1f)
                path.close()
                path.moveTo(cx + s * 0.55f, cy + s * 0.1f)
                path.lineTo(cx + s * 1.05f, cy + s * 0.55f)
                path.lineTo(cx + s * 0.55f, cy + s * 1.0f)
                path.close()
                c.drawPath(path, p)
            }
        }
    }
}

/**
 * Media card at the bottom of the panel: cover, title, progress bar and
 * repeat-one / previous / play-pause / next (+ shuffle when the player offers it).
 * Works with any player that publishes a media session (YouTube Music, Spotify, ...).
 *
 * Session access needs MEDIA_CONTENT_CONTROL, which a privileged system app can hold (the module
 * whitelists it). Without it the buttons still work through media key events; only cover, title
 * and progress are unavailable.
 *
 * Repeat is done by GameSpace itself (seek to 0 just before the track ends, see [MediaRepeat]),
 * so it works with every player and always shows its real on/off state.
 */
class MediaPanel(
    private val ctx: Context,
    private val prefs: Prefs,
    private val theme: PanelTheme,
    /** Smaller layout for wing panels. */
    private val compact: Boolean = false
) {

    private val audio = ctx.getSystemService(AudioManager::class.java)

    /** Liquid Glass: called with the average colour of the cover (0 = none) so the card can glow in it. */
    var onAmbient: ((Int) -> Unit)? = null

    private var controller: MediaController? = null
    private var denied = false
    private var playing = false
    private var seeking = false
    private var shuffleAction: PlaybackState.CustomAction? = null
    private var shuffleKey = ""
    private var coverKey = ""

    private lateinit var cover: ImageView
    private lateinit var title: TextView
    private lateinit var artist: TextView
    private lateinit var posText: TextView
    private lateinit var durText: TextView
    private lateinit var seek: SeekBar
    private lateinit var seekRow: View
    private lateinit var playBtn: IconView
    private lateinit var repeatBtn: IconView
    private lateinit var shuffleBtn: IconView

    fun build(): View {
        val col = LinearLayout(ctx)
        col.orientation = LinearLayout.VERTICAL

        // ---- cover + title
        val top = LinearLayout(ctx)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL

        cover = ImageView(ctx)
        cover.scaleType = ImageView.ScaleType.CENTER_CROP
        cover.clipToOutline = true
        cover.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) {
                o.setRoundRect(0, 0, v.width, v.height, dp(if (theme.glass) 20 else 14).toFloat())
            }
        }
        cover.background = theme.coverBg()
        val coverSize = if (compact) 36 else if (theme.glass) 68 else 54
        top.addView(cover, LinearLayout.LayoutParams(dp(coverSize), dp(coverSize)))

        val texts = LinearLayout(ctx)
        texts.orientation = LinearLayout.VERTICAL
        title = TextView(ctx).apply {
            textSize = if (compact) 12f else if (theme.glass) 16f else 14f
            setTextColor(theme.text)
            typeface = if (theme.rich) theme.font(600) else Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        artist = TextView(ctx).apply {
            textSize = if (compact) 10f else 12f
            setTextColor(theme.text2)
            if (theme.rich) typeface = theme.font(400)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        texts.addView(title)
        texts.addView(artist)
        top.addView(texts, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dp(if (compact) 8 else if (theme.glass) 14 else 12) })
        col.addView(top)

        // ---- progress
        val row = LinearLayout(ctx)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        posText = timeLabel()
        durText = timeLabel()
        seek = SeekBar(ctx)
        styleSeek(seek)
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser) posText.text = fmt(p * 1000L)
            }

            override fun onStartTrackingTouch(bar: SeekBar?) {
                seeking = true
            }

            override fun onStopTrackingTouch(bar: SeekBar?) {
                seeking = false
                controller?.transportControls?.seekTo(seek.progress * 1000L)
            }
        })
        row.addView(posText)
        row.addView(seek, LinearLayout.LayoutParams(0, dp(28), 1f))
        row.addView(durText)
        seekRow = row
        col.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(if (compact) 0 else 8) })

        // ---- controls (glass pill)
        val pill = LinearLayout(ctx)
        pill.orientation = LinearLayout.HORIZONTAL
        pill.gravity = Gravity.CENTER
        if (compact) pill.setPadding(dp(8), dp(3), dp(8), dp(3))
        else if (theme.ego) pill.setPadding(dp(8), dp(6), dp(8), dp(6))
        else if (theme.glass) pill.setPadding(dp(14), dp(8), dp(14), dp(8))
        else pill.setPadding(dp(10), dp(8), dp(10), dp(8))
        pill.background = theme.pillBg()

        val glyph = if (theme.glass) theme.text else Color.WHITE
        repeatBtn = IconView(ctx, MediaIcon.REPEAT, theme.text2)
        shuffleBtn = IconView(ctx, MediaIcon.SHUFFLE, theme.text2)
        val prev = IconView(ctx, MediaIcon.PREV, glyph)
        val next = IconView(ctx, MediaIcon.NEXT, glyph)
        playBtn = IconView(ctx, MediaIcon.PLAY, Color.WHITE)

        prev.background = tonalCircle()
        next.background = tonalCircle()
        playBtn.background = theme.playBg()

        repeatBtn.setOnClickListener { onRepeat() }
        shuffleBtn.setOnClickListener { onShuffle() }
        prev.setOnClickListener { onPrev() }
        playBtn.setOnClickListener { onPlayPause() }
        next.setOnClickListener { onNext() }
        for (v in listOf(repeatBtn, shuffleBtn, prev, playBtn, next)) pressable(v)

        // Ego+ columns are narrow: small buttons, spread evenly over the pill (Liquid Glass spreads too)
        val spread = theme.ego || theme.glass
        fun add(v: View, size: Int, gap: Boolean = true) {
            pill.addView(v, LinearLayout.LayoutParams(dp(size), dp(size)).apply {
                if (gap && !spread) marginEnd = dp(8)
            })
            if (gap && spread) pill.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
        }
        if (compact || theme.ego) {
            add(repeatBtn, 28)
            add(prev, 32)
            add(playBtn, 40)
            add(next, 32)
            add(shuffleBtn, 28, gap = false)
        } else if (theme.glass) {
            add(repeatBtn, 38)
            add(prev, 48)
            add(playBtn, 66)
            add(next, 48)
            add(shuffleBtn, 38, gap = false)
        } else {
            add(repeatBtn, 40)
            add(prev, 46)
            add(playBtn, 58)
            add(next, 46)
            add(shuffleBtn, 40, gap = false)
        }
        col.addView(pill, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(if (compact) 4 else 10) })

        paintRepeat()
        refresh()
        return col
    }

    /** Called about once a second while the panel is open. */
    fun refresh() {
        paintRepeat()
        val c = MediaRepeat.pick(ctx).also { controller = it }
        if (c == null) {
            title.setText(R.string.media_none)
            artist.text = ""
            seekRow.visibility = View.GONE
            playing = false
            playBtn.icon = MediaIcon.PLAY
            playBtn.invalidate()
            shuffleBtn.visibility = View.INVISIBLE
            setCover(null, "")
            return
        }

        val md = c.metadata
        val t = md?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: c.packageName
        title.text = t
        artist.text = md?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: md?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST).orEmpty()
        setCover(
            md?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: md?.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: md?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON),
            t
        )

        val st = c.playbackState
        playing = st?.state == PlaybackState.STATE_PLAYING || st?.state == PlaybackState.STATE_BUFFERING
        playBtn.icon = if (playing) MediaIcon.PAUSE else MediaIcon.PLAY
        playBtn.invalidate()

        // shuffle: only if the player offers it as a custom action (its own icon shows the state)
        shuffleAction = st?.customActions?.firstOrNull {
            (it.action + " " + it.name).lowercase(Locale.ROOT).contains("shuffle")
        }
        val sa = shuffleAction
        if (sa == null) {
            shuffleBtn.visibility = View.INVISIBLE
            shuffleKey = ""
        } else {
            shuffleBtn.visibility = View.VISIBLE
            val key = c.packageName + "/" + sa.icon
            if (key != shuffleKey) {
                shuffleKey = key
                shuffleBtn.external = loadIcon(c.packageName, sa.icon)
            }
            shuffleBtn.invalidate()
        }

        val dur = md?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        seekRow.visibility = View.VISIBLE
        seek.isEnabled = dur > 0
        durText.text = if (dur > 0) fmt(dur) else "--:--"
        if (!seeking) {
            var pos = st?.position ?: 0L
            if (pos < 0) pos = 0L
            if (st != null && st.state == PlaybackState.STATE_PLAYING) {
                pos += ((SystemClock.elapsedRealtime() - st.lastPositionUpdateTime) * st.playbackSpeed).toLong()
            }
            if (dur > 0) pos = pos.coerceIn(0L, dur)
            seek.max = (dur / 1000).toInt().coerceAtLeast(1)
            seek.progress = (pos / 1000).toInt().coerceIn(0, seek.max)
            posText.text = fmt(pos)
        }
    }

    // ------------------------------------------------------------ actions

    private fun onPlayPause() {
        val c = controller
        if (c == null) sendKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        else if (playing) c.transportControls.pause()
        else c.transportControls.play()
    }

    private fun onNext() {
        controller?.transportControls?.skipToNext() ?: sendKey(KeyEvent.KEYCODE_MEDIA_NEXT)
    }

    private fun onPrev() {
        controller?.transportControls?.skipToPrevious() ?: sendKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
    }

    private fun onRepeat() {
        prefs.repeatOne = !prefs.repeatOne
        paintRepeat()
        // the overlay starts / stops its repeat watcher on its own tick
    }

    private fun onShuffle() {
        val a = shuffleAction ?: return
        controller?.transportControls?.sendCustomAction(a, null)
        shuffleBtn.postDelayed({ refresh() }, 400)
    }

    private fun sendKey(code: Int) {
        try {
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        } catch (_: Exception) {
        }
    }

    // ------------------------------------------------------------ look

    private fun paintRepeat() {
        val on = prefs.repeatOne
        repeatBtn.badge = on
        repeatBtn.tint = if (on) theme.accent else theme.text2
        repeatBtn.background = if (on) GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor((theme.accent and 0x00FFFFFF) or 0x33000000)
            setStroke(dp(1), (theme.accent and 0x00FFFFFF) or 0x88000000.toInt())
        } else null
        repeatBtn.invalidate()
    }

    private fun tonalCircle(): Drawable = if (theme.glass) theme.orbBg(false, -1) else GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(0x26FFFFFF)
    }

    /** Small squish on touch, so every button gives feedback. */
    private fun pressable(v: View) = PanelFx.attach(v, prefs, 0.88f)

    private fun styleSeek(sb: SeekBar) {
        if (theme.rich) {
            theme.styleSlider(sb, trackDp = 4, thumbDp = if (theme.ego) 18 else if (theme.glass) 16 else 14)
            return
        }
        val track = GradientDrawable().apply {
            cornerRadius = dp(2).toFloat()
            setColor(0x33FFFFFF)
            setSize(0, dp(4))
        }
        val fill = GradientDrawable().apply {
            cornerRadius = dp(2).toFloat()
            setColor(GS.ACCENT)
            setSize(0, dp(4))
        }
        val layers = LayerDrawable(arrayOf<Drawable>(track, ClipDrawable(fill, Gravity.START, ClipDrawable.HORIZONTAL)))
        layers.setId(0, android.R.id.background)
        layers.setId(1, android.R.id.progress)
        sb.progressDrawable = layers
        sb.thumb = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.WHITE)
            setSize(dp(14), dp(14))
        }
        sb.splitTrack = false
        sb.setPadding(dp(10), 0, dp(10), 0)
    }

    private fun setCover(bmp: Bitmap?, key: String) {
        val k = key + (bmp?.generationId ?: 0)
        if (k == coverKey) return
        coverKey = k
        cover.setImageBitmap(bmp)
        if (theme.glass) onAmbient?.invoke(averageColor(bmp))
    }

    /** One-pixel average of the cover, used as the glow colour of the Liquid Glass media card. */
    private fun averageColor(bmp: Bitmap?): Int {
        if (bmp == null) return 0
        return try {
            val px = Bitmap.createScaledBitmap(bmp, 1, 1, true)
            val c = px.getPixel(0, 0)
            if (px !== bmp) px.recycle()
            c or 0xFF000000.toInt()
        } catch (_: Throwable) {
            0
        }
    }

    /** Icon drawable from the player's own app (so it matches what that app shows), white-tinted. */
    private fun loadIcon(pkg: String, id: Int): Drawable? = try {
        val d = ctx.packageManager.getResourcesForApplication(pkg).getDrawable(id, null).mutate()
        d.colorFilter = PorterDuffColorFilter(if (theme.glass) theme.text2 else 0xFFE8E8F0.toInt(), PorterDuff.Mode.SRC_IN)
        d
    } catch (_: Exception) {
        null
    }

    private fun timeLabel() = TextView(ctx).apply {
        textSize = 11f
        setTextColor(theme.text2)
        if (theme.rich) typeface = theme.font(400)
        minWidth = dp(36)
        gravity = Gravity.CENTER
        text = "0:00"
    }

    private fun fmt(ms: Long): String {
        val t = ms / 1000
        return if (t >= 3600) String.format(Locale.US, "%d:%02d:%02d", t / 3600, (t % 3600) / 60, t % 60)
        else String.format(Locale.US, "%d:%02d", t / 60, t % 60)
    }

    private fun dp(v: Int) = (v * ctx.resources.displayMetrics.density).toInt()

    companion object {
        private const val MATCH = LinearLayout.LayoutParams.MATCH_PARENT
        private const val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT
    }
}
