package com.yyplayer.elder.player

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.yyplayer.elder.data.BaiduApi
import com.yyplayer.elder.data.BaiduFile
import com.yyplayer.elder.data.Store
import com.yyplayer.elder.data.friendlyMessage
import com.yyplayer.elder.ui.Navigator
import com.yyplayer.elder.ui.OAuthSafeToken
import com.yyplayer.elder.ui.ThemeUi
import java.util.Locale

/**
 * 适老化音视频播放页。
 *
 * 布局：FrameLayout 全屏叠加（视频/音频封面铺满，上下容器全透明，仅控件自身半透明），
 * 避免竖向 LinearLayout 挤压导致封面裁切，也不遮住画面。
 * 控件：固定尺寸真圆按钮（GradientDrawable.OVAL），图标居中，文字标签独立在圆外，不溢出。
 * 交互：遥控器左/右 = 快退/快进 15 秒；进度条不抢焦点；进入时只恢复一次续播位置。
 */
class MediaPlayerView(
    private val ctx: Context,
    private val nav: Navigator,
    private val file: BaiduFile,
    private val isTv: Boolean
) {
    private val root = FrameLayout(ctx).apply {
        setBackgroundColor(Color.BLACK)
        clipChildren = false
        clipToPadding = false
        layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        )
        keepScreenOn = true
    }

    private val videoStage = FrameLayout(ctx).apply {
        setBackgroundColor(Color.BLACK)
        clipChildren = false
        clipToPadding = false
        layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        )
    }

    private val surface = TextureView(ctx).apply {
        layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER
        )
        keepScreenOn = true
    }

    private val topBar = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(ThemeUi.pad(ctx, 28f, 12f), ThemeUi.pad(ctx, 24f, 14f) + ThemeUi.statusBarHeight(ctx),
            ThemeUi.pad(ctx, 28f, 12f), ThemeUi.pad(ctx, 24f, 14f))
        clipChildren = false
        clipToPadding = false
        setBackgroundColor(Color.TRANSPARENT) // 容器全透明，不盖住画面
        layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP
        )
    }

    private val topTitle = ThemeUi.text(ctx, file.name, ThemeUi.smallSp(ctx), ThemeUi.INK, true, 1).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(ThemeUi.pad(ctx, 20f, 12f), ThemeUi.pad(ctx, 10f, 6f),
            ThemeUi.pad(ctx, 20f, 12f), ThemeUi.pad(ctx, 10f, 6f))
        background = pillDrawable(0xB3, ThemeUi.EMERALD, 999f) // 半透明深墨绿标题胶囊
        maxWidth = if (isTv) ThemeUi.dp(ctx, 760f) else
            (ctx.resources.displayMetrics.widthPixels - ThemeUi.dp(ctx, 140f)).coerceAtLeast(160)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { leftMargin = ThemeUi.dp(ctx, if (isTv) 16 else 8) }
    }

    private val controls = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(ThemeUi.pad(ctx, 40f, 12f), ThemeUi.pad(ctx, 16f, 10f),
            ThemeUi.pad(ctx, 40f, 12f), ThemeUi.pad(ctx, 28f, 18f) + ThemeUi.navBarHeight(ctx))
        clipChildren = false
        clipToPadding = false
        setBackgroundColor(Color.TRANSPARENT) // 容器全透明，不盖住画面
        layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM
        )
    }

    private val statusView = ThemeUi.text(ctx, "正在准备…", ThemeUi.smallSp(ctx), ThemeUi.INK, false, 1).apply {
        gravity = Gravity.CENTER
        setPadding(ThemeUi.pad(ctx, 20f, 12f), ThemeUi.dp(ctx, 6f), ThemeUi.pad(ctx, 20f, 12f), ThemeUi.dp(ctx, 6f))
        background = pillDrawable(0xB3, ThemeUi.EMERALD, 999f)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = ThemeUi.dp(ctx, 10f); gravity = Gravity.CENTER_HORIZONTAL }
    }

    private val timeRow = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = ThemeUi.dp(ctx, 8f) }
    }
    private val posView = ThemeUi.text(ctx, "00:00", ThemeUi.smallSp(ctx), ThemeUi.INK, true, 1).apply {
        setPadding(ThemeUi.dp(ctx, 16f), ThemeUi.dp(ctx, 5f), ThemeUi.dp(ctx, 16f), ThemeUi.dp(ctx, 5f))
        background = pillDrawable(0xA8, ThemeUi.EMERALD, 999f)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        )
    }
    private val durView = ThemeUi.text(ctx, "--:--", ThemeUi.smallSp(ctx), ThemeUi.INK_SUB, false, 1).apply {
        setPadding(ThemeUi.dp(ctx, 16f), ThemeUi.dp(ctx, 5f), ThemeUi.dp(ctx, 16f), ThemeUi.dp(ctx, 5f))
        background = pillDrawable(0xA8, ThemeUi.EMERALD, 999f)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        )
    }

    private val seekTrack = ProgressTrack(ctx).apply {
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, ThemeUi.dp(ctx, if (isTv) 44f else 36f)
        ).apply {
            topMargin = ThemeUi.dp(ctx, 4f)
            bottomMargin = ThemeUi.dp(ctx, if (isTv) 16 else 10)
        }
    }

    private val btnRow = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        clipChildren = false
        clipToPadding = false
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        )
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var player: ExoPlayer? = null
    private var triedFallback = false
    private var lastSourceKind = ""
    private var destroyed = false
    private var lastToken = ""
    private var resumeApplied = false
    private var resumePosition = 0L
    private var dragging = false
    private var lastBufferingPos = -1L
    private var bufferingSince = 0L
    private var startedAt = 0L
    private var controlsVisible = true
    private var videoAspect = 0f

    /** 播放中 6 秒无操作自动收起进度条与按钮，还画面干净 */
    private val hideControlsTask = Runnable { hideControls() }

    fun showControls(autoHide: Boolean = true) {
        if (destroyed) return
        val wasHidden = !controlsVisible
        controlsVisible = true
        topBar.visibility = View.VISIBLE
        controls.visibility = View.VISIBLE
        mainHandler.removeCallbacks(hideControlsTask)
        if (autoHide && player?.isPlaying == true) {
            mainHandler.postDelayed(hideControlsTask, 6000L)
        }
        if (wasHidden && ThemeUi.isTv) {
            btnRow.findViewWithTag<View>("play_control")?.requestFocus()
        }
    }

    private fun hideControls() {
        if (destroyed || player?.isPlaying != true) return
        controlsVisible = false
        topBar.visibility = View.GONE
        controls.visibility = View.GONE
    }

    /** 按视频原始宽高比居中适配，横竖屏切换后重新计算，不拉伸画面 */
    private fun fitVideoSurface() {
        videoStage.post {
            val sw = videoStage.width
            val sh = videoStage.height
            val aspect = videoAspect
            if (sw <= 0 || sh <= 0 || aspect <= 0) return@post
            val (w, h) = if (sw.toFloat() / sh > aspect) {
                (sh * aspect).toInt().coerceAtLeast(1) to sh
            } else {
                sw to (sw / aspect).toInt().coerceAtLeast(1)
            }
            surface.layoutParams = FrameLayout.LayoutParams(w, h, Gravity.CENTER)
        }
    }

    /** 手机横竖屏切换：不重建播放器，仅刷新画面比例、控件安全区与标题宽度 */
    fun onConfigurationChanged() {
        if (destroyed) return
        topTitle.maxWidth = if (isTv) ThemeUi.dp(ctx, 760f) else
            (ctx.resources.displayMetrics.widthPixels - ThemeUi.dp(ctx, 140f)).coerceAtLeast(160)
        topBar.setPadding(ThemeUi.pad(ctx, 28f, 12f),
            ThemeUi.pad(ctx, 24f, 14f) + ThemeUi.statusBarHeight(ctx),
            ThemeUi.pad(ctx, 28f, 12f), ThemeUi.pad(ctx, 24f, 14f))
        controls.setPadding(ThemeUi.pad(ctx, 40f, 12f), ThemeUi.pad(ctx, 16f, 10f),
            ThemeUi.pad(ctx, 40f, 12f), ThemeUi.pad(ctx, 28f, 18f) + ThemeUi.navBarHeight(ctx))
        fitVideoSurface()
        showControls()
    }

    /** MainActivity 转发遥控器按键时唤醒控件 */
    fun onAnyKey() = showControls()

    private val startWatchdog = Runnable {
        val p = player
        if (destroyed || p == null || resumeApplied) return@Runnable
        if (p.playbackState == Player.STATE_BUFFERING || p.playbackState == Player.STATE_IDLE) {
            Log.w("YYPlayer", "start watchdog fired for $lastSourceKind")
            handlePlaybackError(null, lastToken)
        }
    }

    private val stallWatchdog = object : Runnable {
        override fun run() {
            if (destroyed) return
            val p = player
            if (p != null && p.playbackState == Player.STATE_BUFFERING && !dragging) {
                if (p.currentPosition != lastBufferingPos) {
                    lastBufferingPos = p.currentPosition
                    bufferingSince = System.currentTimeMillis()
                } else if (System.currentTimeMillis() - bufferingSince > 12_000L) {
                    Log.w("YYPlayer", "stalled buffering at ${p.currentPosition}, reconnect source")
                    bufferingSince = System.currentTimeMillis()
                    lastBufferingPos = -1L
                    reconnect(lastToken)
                    return
                }
            } else {
                lastBufferingPos = -1L
                bufferingSince = System.currentTimeMillis()
            }
            mainHandler.postDelayed(this, 2000L)
        }
    }

    private val progressTicker = object : Runnable {
        override fun run() {
            if (destroyed) return
            player?.let { p ->
                val d = p.duration
                val pos = p.currentPosition
                if (d > 0 && !dragging) {
                    seekTrack.max = d.toInt()
                    seekTrack.progress = pos.coerceIn(0L, d).toInt()
                }
                posView.text = fmt(pos)
                durView.text = if (d > 0) fmt(d) else "--:--"
                setStatus(when {
                    p.playbackState == Player.STATE_BUFFERING -> "正在缓冲…"
                    p.playbackState == Player.STATE_ENDED -> "已播完"
                    !p.isPlaying -> "已暂停"
                    else -> ""
                })
                if (p.isPlaying && d > 0 && System.currentTimeMillis() - startedAt > 3000L) {
                    Store.saveProgress(file.path, pos, fsId = file.fsId)
                }
            }
            mainHandler.postDelayed(this, 500L)
        }
    }

    private val resumeHintHide = Runnable { setStatus("") }

    /** 状态提示为空时收起胶囊，避免画面上出现空底 */
    private fun setStatus(msg: String) {
        statusView.text = msg
        statusView.visibility = if (msg.isBlank()) View.GONE else View.VISIBLE
    }

    val view: View get() = root

    init {
        resumePosition = Store.getPosition(file.path)
        videoStage.setOnClickListener { if (controlsVisible) hideControls() else showControls() }
        // 透明区域点击可切换显隐，点标题只唤醒控件
        topBar.setOnClickListener { if (controlsVisible) hideControls() else showControls() }
        controls.setOnClickListener { if (controlsVisible) hideControls() else showControls() }
        topTitle.isClickable = true
        topTitle.setOnClickListener { showControls() }
        topBar.addView(circleButton("back", "退出播放", if (isTv) 56 else 44, null, false) { confirmExit() })
        topBar.addView(topTitle)

        if (file.isAudio) {
            surface.visibility = View.GONE
            videoStage.background = GradientDrawable().apply {
                orientation = GradientDrawable.Orientation.TOP_BOTTOM
                colors = intArrayOf(ThemeUi.rgb(ThemeUi.PINE), ThemeUi.rgb(ThemeUi.EMERALD))
            }
            videoStage.addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
                )
                // 底部控制栏按端型上移封面中心，避免与控制栏重叠
                setPadding(ThemeUi.dp(ctx, 16f), ThemeUi.dp(ctx, 24f), ThemeUi.dp(ctx, 16f),
                    ThemeUi.dp(ctx, if (isTv) 240f else 180f))
                val artSize = if (isTv) 88 else 68
                addView(ThemeUi.icon(ctx, "audio", artSize, ThemeUi.CREAM).apply {
                    layoutParams = LinearLayout.LayoutParams(ThemeUi.dp(ctx, artSize), ThemeUi.dp(ctx, artSize)).apply {
                        bottomMargin = ThemeUi.dp(ctx, 24f)
                    }
                    alpha = 0.8f
                })
                addView(ThemeUi.text(ctx, file.name.substringBeforeLast('.'), ThemeUi.bodySp(ctx) * 1.15f, ThemeUi.INK, true, 2, 1.3f).apply {
                    gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(
                        (ctx.resources.displayMetrics.widthPixels - ThemeUi.dp(ctx, 48f)).coerceAtLeast(160),
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    )
                })
                addView(ThemeUi.text(ctx, "正在播放", ThemeUi.smallSp(ctx), ThemeUi.INK_MUTED, false, 1).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, ThemeUi.dp(ctx, 10f), 0, 0)
                })
            })
        }
        videoStage.addView(surface)
        root.addView(videoStage)

        timeRow.addView(posView)
        timeRow.addView(View(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        })
        timeRow.addView(durView)
        controls.addView(statusView)
        controls.addView(timeRow)
        controls.addView(seekTrack)

        val gap = ThemeUi.dp(ctx, if (isTv) 36f else 14f)
        val sideSize = if (isTv) 76 else 56
        val mainSize = if (isTv) 92 else 72
        btnRow.addView(circleButton("replay", "后退15秒", sideSize, "退15秒", false) { seekBy(-15_000L) }.apply {
            (layoutParams as LinearLayout.LayoutParams).rightMargin = gap
        })
        val playBtn = circleButton("pause", "播放或暂停", mainSize, null, true) { togglePlay() }.apply {
            tag = "play_control"
        }
        btnRow.addView(playBtn)
        btnRow.addView(circleButton("forward", "前进15秒", sideSize, "进15秒", false) { seekBy(15_000L) }.apply {
            (layoutParams as LinearLayout.LayoutParams).leftMargin = gap
        })
        controls.addView(btnRow)
        root.addView(topBar)
        root.addView(controls)

        seekTrack.onSeek = { ms, done ->
            dragging = !done
            if (done) showControls() else showControls(false)
            if (done) {
                player?.let { p ->
                    val d = p.duration.coerceAtLeast(0L)
                    val target = ms.coerceIn(0L, d)
                    p.seekTo(target)
                    Store.saveProgress(file.path, target, fsId = file.fsId)
                }
            }
        }

        nav.runBusy("正在准备播放，请稍候…") {
            val token = OAuthSafeToken.get()
            lastToken = token
            val src = resolveFirstSource(token)
            mainHandler.post { startPlayback(src, token) }
        }
    }

    /** 由 MainActivity 转发的遥控器方向键：左/右固定快退/快进 15 秒 */
    fun onSeekKey(keyCode: Int): Boolean {
        if (destroyed || player == null) return false
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> { seekBy(-15_000L); true }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { seekBy(15_000L); true }
            else -> false
        }
    }

    /** 固定尺寸正圆按钮：圆用 OVAL 绘制，图标居中，标签独立在圆外，永不裁切/溢出 */
    private fun circleButton(
        icon: String, desc: String, sizeDp: Int, caption: String?,
        primary: Boolean, click: () -> Unit
    ): View {
        val sizePx = ThemeUi.dp(ctx, sizeDp)
        // 半透明圆底：视频亮画面下仍压得住，又不形成整块黑条
        val normal = circleDrawable(
            if (primary) 0xD9 else 0xB3,
            if (primary) ThemeUi.FOREST else ThemeUi.EMERALD
        )
        val focused = circleDrawable(0xE6, ThemeUi.MOSS)
        val circle = FrameLayout(ctx).apply {
            layoutParams = FrameLayout.LayoutParams(sizePx, sizePx)
            clipChildren = false
            clipToPadding = false
            background = normal
            addView(ThemeUi.icon(ctx, icon, (sizeDp * 0.44).toInt(), ThemeUi.INK).apply {
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER
                )
            })
        }
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            isFocusable = true
            isClickable = true
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setOnFocusChangeListener { v, has ->
                circle.background = if (has) focused else normal
                v.animate().scaleX(if (has) 1.04f else 1f).scaleY(if (has) 1.04f else 1f).setDuration(160).start()
            }
            setOnClickListener { click() }
            contentDescription = desc
            addView(circle)
            if (caption != null) {
                addView(ThemeUi.text(ctx, caption, ThemeUi.microSp(ctx), ThemeUi.INK, false, 1).apply {
                    gravity = Gravity.CENTER
                    setPadding(ThemeUi.dp(ctx, 10f), ThemeUi.dp(ctx, 4f), ThemeUi.dp(ctx, 10f), ThemeUi.dp(ctx, 4f))
                    background = pillDrawable(0xB3, ThemeUi.EMERALD, 999f)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = ThemeUi.dp(ctx, 8f) }
                })
            }
        }
    }

    /** 半透明圆角胶囊：alpha 为 0..255，仅控件自身着色，容器透明 */
    private fun pillDrawable(alpha: Int, fill: Int, radiusDp: Float): GradientDrawable =
        GradientDrawable().apply {
            setColor(ThemeUi.argb(alpha, fill))
            cornerRadius = ThemeUi.dp(ctx, radiusDp).toFloat()
        }

    private fun circleDrawable(alpha: Int, fill: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(ThemeUi.argb(alpha, fill))
        }

    private fun updatePlayIcon(playing: Boolean) {
        val btn = btnRow.findViewWithTag<View>("play_control") ?: return
        val circle = (btn as LinearLayout).getChildAt(0) as? FrameLayout ?: return
        val icon = circle.getChildAt(0) as? android.widget.ImageView ?: return
        val d = ctx.resources.getDrawable(
            if (playing) com.yyplayer.elder.R.drawable.ic_pause else com.yyplayer.elder.R.drawable.ic_play, ctx.theme
        ).mutate()
        d.colorFilter = android.graphics.PorterDuffColorFilter(
            ThemeUi.rgb(ThemeUi.INK), android.graphics.PorterDuff.Mode.SRC_IN
        )
        icon.setImageDrawable(d)
    }

    private class Source(
        val url: String, val ua: String, val kind: String,
        val finalUrl: String, val hostHeader: String?
    ) {
        companion object {
            fun of(url: String, ua: String, kind: String): Source {
                val (finalUrl, host) = if (kind == "dlink") {
                    com.yyplayer.elder.data.IPv4Net.resolveForPlayer(url, mapOf("User-Agent" to ua))
                } else {
                    com.yyplayer.elder.data.IPv4Net.toIpv4Url(url)
                }
                Log.d("YYPlayer", "resolved $kind host=$host url=${finalUrl.substringBefore('?')}")
                return Source(url, ua, kind, finalUrl, host)
            }
        }
    }

    private val nativePlayable: Boolean
        get() = file.ext in setOf("mp4", "m4v", "mov", "mp3", "m4a", "aac", "flac", "wav", "ogg", "webm")

    private fun resolveFirstSource(token: String): Source {
        if (nativePlayable) {
            try {
                val dlink = BaiduApi.getDlink(resolveFsId(token), token)
                return Source.of(dlink, BaiduApi.DLINK_UA, "dlink")
            } catch (e: Exception) {
                Log.w("YYPlayer", "dlink failed: ${e.message}")
            }
        }
        val type = if (file.isAudio) BaiduApi.STREAM_AUDIO else BaiduApi.STREAM_VIDEO
        val probe = BaiduApi.probeStreaming(file.path, type, token)
        if (probe.m3u8 != null) {
            return Source.of(BaiduApi.streamUrl(file.path, type, token), BaiduApi.API_UA, "streaming")
        }
        return Source.of(BaiduApi.getDlink(resolveFsId(token), token), BaiduApi.DLINK_UA, "dlink")
    }

    private fun resolveFsId(token: String): Long {
        if (file.fsId != 0L) return file.fsId
        val cached = Store.getFsId(file.path)
        if (cached != 0L) return cached
        val parent = file.path.substringBeforeLast('/').ifBlank { "/" }
        val found = BaiduApi.listDir(parent, token).firstOrNull { it.path == file.path }
            ?: throw com.yyplayer.elder.data.BaiduException(31066, "找不到文件")
        Store.saveProgress(file.path, 0L, fsId = found.fsId)
        return found.fsId
    }

    private fun startPlayback(src: Source, token: String) {
        lastSourceKind = src.kind
        mainHandler.removeCallbacks(startWatchdog)
        player?.release()
        startedAt = System.currentTimeMillis()
        bufferingSince = startedAt
        lastBufferingPos = -1L
        val props = mutableMapOf("User-Agent" to src.ua)
        if (src.hostHeader != null) props["Host"] = src.hostHeader
        Log.d("YYPlayer", "play url host=${java.net.URL(src.finalUrl).host} (${src.kind})")
        val ds = DefaultHttpDataSource.Factory()
            .setUserAgent(src.ua)
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(props)
            .setConnectTimeoutMs(12000)
            .setReadTimeoutMs(45000)
        val p = ExoPlayer.Builder(ctx)
            .setMediaSourceFactory(DefaultMediaSourceFactory(ctx).setDataSourceFactory(DefaultDataSource.Factory(ctx, ds)))
            .build()
            .apply {
                if (!file.isAudio) setVideoTextureView(surface)
                volume = 1f
                addListener(object : Player.Listener {
                    override fun onVideoSizeChanged(size: VideoSize) {
                        val swap = size.unappliedRotationDegrees == 90 || size.unappliedRotationDegrees == 270
                        val vw = (if (swap) size.height else size.width).toFloat()
                        val vh = (if (swap) size.width else size.height).toFloat()
                        videoAspect = (vw / vh.coerceAtLeast(1f)) * size.pixelWidthHeightRatio
                        fitVideoSurface()
                    }

                    override fun onPlaybackStateChanged(state: Int) {
                        Log.d("YYPlayer", "state=$state kind=$lastSourceKind pos=$currentPosition dur=$duration resumeApplied=$resumeApplied")
                        when (state) {
                            Player.STATE_READY -> {
                                mainHandler.removeCallbacks(startWatchdog)
                                showControls(true)
                                if (!resumeApplied && duration > 0) {
                                    resumeApplied = true
                                    if (resumePosition > 5000L && resumePosition < duration * 0.95) {
                                        seekTo(resumePosition)
                                        setStatus("已从 ${fmt(resumePosition)} 接着播")
                                        mainHandler.removeCallbacks(resumeHintHide)
                                        mainHandler.postDelayed(resumeHintHide, 3000L)
                                    }
                                }
                                updatePlayIcon(isPlaying)
                            }
                            Player.STATE_ENDED -> {
                                Store.saveProgress(file.path, 0L, fsId = file.fsId)
                                updatePlayIcon(false)
                                showControls(false)
                            }
                            Player.STATE_BUFFERING -> {
                                bufferingSince = System.currentTimeMillis()
                                showControls(true)
                            }
                        }
                    }

                    override fun onIsPlayingChanged(playing: Boolean) = updatePlayIcon(playing)

                    override fun onPlayerError(error: PlaybackException) {
                        Log.e("YYPlayer", "player error kind=$lastSourceKind", error)
                        handlePlaybackError(error, token)
                    }
                })
            }
        player = p
        p.setMediaItem(MediaItem.fromUri(src.finalUrl))
        p.prepare()
        p.play()
        updatePlayIcon(true)
        mainHandler.postDelayed(startWatchdog, 20_000L)
        mainHandler.removeCallbacks(progressTicker)
        mainHandler.postDelayed(progressTicker, 500L)
        mainHandler.removeCallbacks(stallWatchdog)
        mainHandler.postDelayed(stallWatchdog, 2000L)
    }

    private fun reconnect(token: String) {
        val p = player ?: return
        val keepPos = p.currentPosition
        p.release()
        player = null
        nav.runBusy("正在恢复播放…") {
            val src = try { resolveFirstSource(token) } catch (e: Exception) { null }
            mainHandler.post {
                if (destroyed) return@post
                if (src != null) {
                    resumePosition = keepPos
                    resumeApplied = false
                    startPlayback(src, token)
                } else {
                    setStatus("播放中断，请退出后重新打开")
                }
            }
        }
    }

    private fun handlePlaybackError(error: PlaybackException?, token: String) {
        if (destroyed) return
        mainHandler.removeCallbacks(startWatchdog)
        val keepPos = player?.currentPosition ?: 0L
        player?.release()
        player = null
        if (!triedFallback) {
            triedFallback = true
            nav.runBusy("正在换一种方式播放，请稍候…") {
                val fallback = try {
                    if (lastSourceKind == "dlink") {
                        val type = if (file.isAudio) BaiduApi.STREAM_AUDIO else BaiduApi.STREAM_VIDEO
                        val probe = BaiduApi.probeStreaming(file.path, type, token)
                        if (probe.m3u8 != null) Source.of(BaiduApi.streamUrl(file.path, type, token), BaiduApi.API_UA, "streaming")
                        else null
                    } else {
                        Source.of(BaiduApi.getDlink(resolveFsId(token), token), BaiduApi.DLINK_UA, "dlink")
                    }
                } catch (e: Exception) { Log.w("YYPlayer", "fallback failed", e); null }
                mainHandler.post {
                    if (fallback != null) {
                        resumePosition = keepPos
                        resumeApplied = false
                        startPlayback(fallback, token)
                    } else {
                        setStatus("播放失败")
                        ThemeUi.message(ctx, error?.let { friendlyMessage(it) }
                            ?: "这个文件暂时播不了，可以让子女换个格式再试。")
                    }
                }
            }
        } else {
            setStatus("播放失败")
            ThemeUi.message(ctx, error?.let { friendlyMessage(it) }
                ?: "这个文件暂时播不了，可以让子女换个格式再试。")
        }
    }

    private fun togglePlay() {
        val p = player ?: return
        if (p.isPlaying) { p.pause(); Store.saveProgress(file.path, p.currentPosition, fsId = file.fsId) }
        else p.play()
        updatePlayIcon(p.isPlaying)
        showControls(!p.isPlaying)
    }

    private fun seekBy(deltaMs: Long) {
        val p = player ?: return
        val d = p.duration.coerceAtLeast(0L)
        val target = (p.currentPosition + deltaMs).coerceIn(0L, d)
        p.seekTo(target)
        seekTrack.progress = target.toInt()
        posView.text = fmt(target)
        Store.saveProgress(file.path, target, fsId = file.fsId)
        setStatus("已跳到 ${fmt(target)}")
        mainHandler.removeCallbacks(resumeHintHide)
        mainHandler.postDelayed(resumeHintHide, 1500L)
        showControls(true)
    }

    fun confirmExit() {
        ThemeUi.confirm(ctx, "要退出播放吗？下次打开会从这里接着看。", "退出") {
            destroy()
            nav.showHome()
        }
    }

    fun destroy() {
        destroyed = true
        mainHandler.removeCallbacks(progressTicker)
        mainHandler.removeCallbacks(startWatchdog)
        mainHandler.removeCallbacks(stallWatchdog)
        mainHandler.removeCallbacks(resumeHintHide)
        mainHandler.removeCallbacks(hideControlsTask)
        player?.let { p ->
            Store.saveProgress(file.path, p.currentPosition, fsId = file.fsId)
            p.release()
        }
        player = null
    }

    private fun fmt(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return String.format(Locale.CHINA, "%02d:%02d", s / 60, s % 60)
    }

    /** 自绘进度条：完整圆形 thumb，不参与遥控器焦点 */
    private inner class ProgressTrack(ctx: Context) : View(ctx) {
        var max: Int = 1
        var progress: Int = 0
        var onSeek: ((Long, Boolean) -> Unit)? = null

        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ThemeUi.argb(0xA6, ThemeUi.EMERALD) // 半透明暗轨
        }
        private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ThemeUi.argb(0xEB, ThemeUi.GOLD) // 半透明暖金已播
        }
        private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ThemeUi.argb(0xF2, ThemeUi.CHAMPAGNE)
        }
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ThemeUi.argb(0xB3, ThemeUi.EMERALD)
        }

        init {
            isFocusable = false
            isClickable = false
            val pad = ThemeUi.dp(context, 18f)
            setPadding(pad, 0, pad, 0)
        }

        override fun onDraw(c: Canvas) {
            super.onDraw(c)
            val h = height.toFloat()
            val cy = h / 2f
            val barH = ThemeUi.dp(context, 8f).toFloat()
            val left = paddingLeft.toFloat()
            val right = width - paddingRight.toFloat()
            val r = ThemeUi.dp(context, 13f).toFloat()
            val outer = r + ThemeUi.dp(context, 2f)
            val ratio = if (max > 0) (progress.toFloat() / max).coerceIn(0f, 1f) else 0f
            // 圆心距端点正好 outer：thumb 外缘与轨道端点齐平，既不裁切也不露小尾巴
            val minX = left + outer
            val maxX = right - outer
            val mid = (minX + (maxX - minX) * ratio).coerceIn(minX, maxX)
            c.drawRoundRect(RectF(left, cy - barH / 2, right, cy + barH / 2), barH / 2, barH / 2, trackPaint)
            if (mid > left + 1) {
                c.drawRoundRect(RectF(left, cy - barH / 2, mid, cy + barH / 2), barH / 2, barH / 2, activePaint)
            }
            c.drawCircle(mid, cy, outer, ringPaint)
            c.drawCircle(mid, cy, r, thumbPaint)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            val r = ThemeUi.dp(context, 15f).toFloat()
            val left = paddingLeft.toFloat() + r
            val span = (width - paddingLeft - paddingRight - 2 * r).toFloat().coerceAtLeast(1f)
            val ms = ((event.x - left) / span * max).toLong().coerceIn(0L, max.toLong())
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    progress = ms.toInt()
                    onSeek?.invoke(ms, false)
                    invalidate()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    progress = ms.toInt()
                    onSeek?.invoke(ms, true)
                    invalidate()
                }
            }
            return true
        }
    }
}
