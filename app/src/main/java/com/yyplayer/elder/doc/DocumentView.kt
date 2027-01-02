package com.yyplayer.elder.doc

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.graphics.pdf.PdfRenderer
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.text.SpannableString
import android.text.Spanned
import android.text.style.AbsoluteSizeSpan
import android.os.SystemClock
import android.util.Log
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.yyplayer.elder.data.BaiduApi
import com.yyplayer.elder.data.BaiduFile
import com.yyplayer.elder.data.Store
import com.yyplayer.elder.ui.Navigator
import com.yyplayer.elder.ui.OAuthSafeToken
import com.yyplayer.elder.ui.ThemeUi
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.ZipInputStream

/** 大字文档阅读器：PDF 流式下载 + 系统 PdfRenderer 逐页渲染；DOCX 轻解析 */
class DocumentView(
    private val ctx: Context,
    private val nav: Navigator,
    private val file: BaiduFile
) {
    private val root = object : FrameLayout(ctx) {
        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) showControls()
            return super.dispatchTouchEvent(ev)
        }
    }.apply {
        setBackgroundColor(ThemeUi.rgb(ThemeUi.SPACE_DEEP))
        layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        )
    }

    private val titleView = TextView(ctx).apply {
        text = file.name
        setTextColor(ThemeUi.rgb(ThemeUi.INK))
        setTextSize(TypedValue.COMPLEX_UNIT_PX, ThemeUi.smallSp(ctx))
        setPadding(ThemeUi.pad(ctx, 24f, 12f), ThemeUi.pad(ctx, 12f, 8f),
            ThemeUi.dp(ctx, 8f), ThemeUi.pad(ctx, 12f, 8f))
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    }

    private val stage = FrameLayout(ctx).apply {
        setBackgroundColor(ThemeUi.rgb(ThemeUi.SPACE_DEEP))
        isFocusable = true
        tag = "primary_focus"
        layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        )
    }

    private val hintView = TextView(ctx).apply {
        gravity = Gravity.END
        setTextColor(ThemeUi.rgb(ThemeUi.INK_SUB))
        setTextSize(TypedValue.COMPLEX_UNIT_PX, ThemeUi.microSp(ctx))
        setPadding(ThemeUi.dp(ctx, 8f), ThemeUi.pad(ctx, 10f, 6f),
            ThemeUi.pad(ctx, 24f, 12f), ThemeUi.pad(ctx, 10f, 6f))
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    }

    private val pageBadge = TextView(ctx).apply {
        gravity = Gravity.CENTER
        setTextColor(ThemeUi.rgb(ThemeUi.CREAM))
        setTextSize(TypedValue.COMPLEX_UNIT_PX, ThemeUi.microSp(ctx))
        setPadding(ThemeUi.dp(ctx, 16f), ThemeUi.dp(ctx, 8f), ThemeUi.dp(ctx, 16f), ThemeUi.dp(ctx, 8f))
        background = GradientDrawable().apply {
            setColor(ThemeUi.argb(0xBF, ThemeUi.SPACE_DEEP))
            cornerRadius = ThemeUi.dp(ctx, 12f).toFloat()
        }
        layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.END
        ).apply {
            rightMargin = ThemeUi.dp(ctx, 20f)
            bottomMargin = ThemeUi.dp(ctx, 20f)
        }
        visibility = View.GONE
    }

    private var pdfRenderer: PdfRenderer? = null
    private var pfd: ParcelFileDescriptor? = null
    private var pdfPage: PdfRenderer.Page? = null
    private var pdfCanvas: PdfPageView? = null
    private var docScroll: ScrollView? = null
    private var docxText: String = ""
    private var pageIndex = 0
    private val pageCount: Int get() = pdfRenderer?.pageCount ?: 0
    private val zoomSteps = floatArrayOf(1.0f, 1.25f, 1.5f, 2.0f, 2.5f)
    private val textSteps = intArrayOf(24, 30, 36, 44, 52) // dp，适老化大字
    private var zoomStep = 0
    private var textStep = 1
    private val zoom: Float get() = zoomSteps[zoomStep]
    private var cachedBitmap: Bitmap? = null
    private var startAtBottom = false
    private var lastRepeatAt = 0L
    private var destroyed = false
    private var controlsVisible = true
    private var pendingScrollFraction: Float? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val hideControlsTask = Runnable { hideControls() }

    private val topOverlay = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = overlayBackground()
        // 手机端让开系统状态栏，避免标题与状态栏文字叠在一起
        setPadding(0, ThemeUi.statusBarHeight(ctx), 0, 0)
        layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP
        )
    }

    private val bottomOverlay = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = overlayBackground()
        if (!ThemeUi.isTv) setPadding(0, 0, 0, ThemeUi.navBarHeight(ctx))
        layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM
        )
    }

    private val zoomLabel = TextView(ctx).apply {
        gravity = Gravity.END
        setTextColor(ThemeUi.rgb(ThemeUi.CREAM))
        setTextSize(TypedValue.COMPLEX_UNIT_PX, ThemeUi.smallSp(ctx))
        setPadding(ThemeUi.dp(ctx, 8f), ThemeUi.pad(ctx, 12f, 8f),
            ThemeUi.pad(ctx, 24f, 12f), ThemeUi.pad(ctx, 12f, 8f))
    }

    private val pageLabel = TextView(ctx).apply {
        gravity = Gravity.START
        setTextColor(ThemeUi.rgb(ThemeUi.CREAM))
        setTextSize(TypedValue.COMPLEX_UNIT_PX, ThemeUi.smallSp(ctx))
        setPadding(ThemeUi.pad(ctx, 24f, 12f), ThemeUi.pad(ctx, 10f, 8f),
            ThemeUi.dp(ctx, 8f), ThemeUi.pad(ctx, 10f, 8f))
    }

    val view: View get() = root

    init {
        root.addView(stage)
        root.addView(pageBadge)

        topOverlay.addView(titleView)
        topOverlay.addView(zoomLabel)
        root.addView(topOverlay)

        bottomOverlay.addView(pageLabel)
        bottomOverlay.addView(hintView)
        root.addView(bottomOverlay)
        stage.postDelayed({ showControls(initial = true) }, 200L)

        // 非模态进度提示：大文件下载时能看到百分比，不再是一动不动的"正在打开"
        stage.post { ToastlessStatus.show(stage, "正在打开文档…") }
        Thread {
            try {
                Log.d("YYPlayer", "doc open start: ${file.name}")
                val token = OAuthSafeToken.get()
                val fsId = resolveFsId(token)
                Log.d("YYPlayer", "doc fsId=$fsId")
                val dlink = BaiduApi.getDlink(fsId, token)
                Log.d("YYPlayer", "doc dlink ready")
                val downloaded = download(dlink, fsId)
                Log.d("YYPlayer", "doc downloaded ${downloaded.length()} bytes")
                if (file.name.endsWith(".pdf", true)) {
                    pfd = ParcelFileDescriptor.open(downloaded, ParcelFileDescriptor.MODE_READ_ONLY)
                    pdfRenderer = PdfRenderer(pfd!!)
                    Log.d("YYPlayer", "pdf pages=${pdfRenderer!!.pageCount}")
                    pageIndex = Store.getPage(file.path).coerceIn(0, (pageCount - 1).coerceAtLeast(0))
                } else {
                    docxText = extractDocxText(downloaded)
                }
                stage.post { renderCurrent() }
            } catch (t: Throwable) {
                Log.e("YYPlayer", "doc open failed", t)
                stage.post {
                    ToastlessStatus.hide(stage)
                    ThemeUi.message(ctx, com.yyplayer.elder.data.friendlyMessage(t))
                }
            }
        }.start()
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

    /** 多线程分段下载 + 本地缓存：100MB PDF 从 ~2 分钟降到 ~40 秒，二次打开秒开 */
    private fun download(dlink: String, fsId: Long): File {
        val out = File(ctx.cacheDir, "yy_doc_${fsId}_${file.size}.${file.ext.ifBlank { "bin" }}")
        if (out.exists() && out.length() > 1024L && out.length() == file.size) {
            Log.d("YYPlayer", "doc cache hit")
            return out
        }
        val probe = openRange(dlink, 0L, 0L)
        val total = probe.second
        probe.first.disconnect()
        if (total <= 0L) throw com.yyplayer.elder.data.BaiduException(31360, "下载失败")

        if (out.exists()) out.delete()
        RandomAccessFile(out, "rw").use { it.setLength(total) }
        val done = AtomicLong(0L)
        val lastReport = AtomicLong(0L)
        val threads = if (total > 8L * 1024 * 1024) 6 else 1
        val chunk = total / threads
        val pool = Executors.newFixedThreadPool(threads)
        try {
            val futures = (0 until threads).map { idx ->
                val start = idx * chunk
                val end = if (idx == threads - 1) total - 1L else (idx + 1) * chunk - 1L
                pool.submit {
                    val (conn, _) = openRange(dlink, start, end)
                    try {
                        if (conn.responseCode !in 200..299) throw Exception("HTTP ${conn.responseCode}")
                        conn.inputStream.use { input ->
                            RandomAccessFile(out, "rw").use { raf ->
                                val buf = ByteArray(64 * 1024)
                                var n: Int
                                var pos = start
                                while (input.read(buf).also { n = it } != -1) {
                                    synchronized(raf) { raf.seek(pos); raf.write(buf, 0, n) }
                                    pos += n
                                    val now = done.addAndGet(n.toLong())
                                    if (now - lastReport.get() > 4L * 1024 * 1024) {
                                        lastReport.set(now)
                                        val pct = (now * 100 / total).toInt()
                                        stage.post {
                                            ToastlessStatus.show(stage,
                                                "正在下载 ${pct}%（${now / 1024 / 1024}MB / ${total / 1024 / 1024}MB）")
                                        }
                                    }
                                }
                            }
                        }
                    } finally { conn.disconnect() }
                }
            }
            futures.forEach { it.get() }
        } catch (e: Exception) {
            out.delete()
            throw com.yyplayer.elder.data.BaiduException(31360, "下载失败")
        } finally {
            pool.shutdownNow()
        }
        return out
    }

    private fun openRange(dlink: String, start: Long, end: Long): Pair<HttpURLConnection, Long> {
        val conn = com.yyplayer.elder.data.IPv4Net.open(
            dlink,
            mapOf("User-Agent" to BaiduApi.DLINK_UA, "Range" to "bytes=$start-$end"),
            20000, 60000
        )
        val code = conn.responseCode
        if (code !in 200..299) {
            conn.disconnect()
            throw com.yyplayer.elder.data.BaiduException(31360, "下载失败")
        }
        // 优先从 Content-Range 解析总长度，否则退回 Content-Length
        val cr = conn.getHeaderField("Content-Range")
        val total = if (cr != null && cr.contains('/')) cr.substringAfterLast('/').toLongOrNull() ?: -1L
        else conn.contentLengthLong
        return conn to total
    }

    private object ToastlessStatus {
        fun show(parent: FrameLayout, text: String) {
            val existing = parent.findViewWithTag<TextView>("status")
            if (existing != null) {
                existing.text = text
            } else {
                parent.addView(TextView(parent.context).apply {
                    tag = "status"
                    this.text = text
                    setTextColor(ThemeUi.rgb(ThemeUi.CREAM))
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, ThemeUi.bodySp(context))
                    setBackgroundColor(ThemeUi.rgb(ThemeUi.EMERALD))
                    setPadding(ThemeUi.dp(context, 24f), ThemeUi.dp(context, 18f), ThemeUi.dp(context, 24f), ThemeUi.dp(context, 18f))
                    gravity = Gravity.CENTER
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER
                    )
                })
            }
        }
        fun hide(parent: FrameLayout) {
            parent.findViewWithTag<TextView>("status")?.let { parent.removeView(it) }
        }
    }

    /**
     * 轻量提取 DOCX 正文文字。
     * 关键：必须开启 XML 命名空间处理，否则 w:p / w:t 会带着 "w:" 前缀返回，
     * 按 "p" 匹配永远失败，整篇文档会被当成空文档。
     */
    private fun extractDocxText(zipFile: File): String {
        val wordNs = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
        val sb = StringBuilder()
        try {
            ZipInputStream(zipFile.inputStream()).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (entry.name == "word/document.xml") {
                        val factory = XmlPullParserFactory.newInstance()
                        factory.isNamespaceAware = true
                        val parser = factory.newPullParser()
                        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                        parser.setInput(zis, "UTF-8")
                        var event = parser.eventType
                        var inParagraph = false
                        var inRun = false
                        var inText = false
                        while (event != XmlPullParser.END_DOCUMENT) {
                            val isTag = event == XmlPullParser.START_TAG || event == XmlPullParser.END_TAG
                            val isWord = isTag && (parser.namespace == null || parser.namespace == wordNs)
                            when (event) {
                                XmlPullParser.START_TAG -> if (isWord) {
                                    when (parser.name) {
                                        "p" -> { inParagraph = true; inRun = false; inText = false }
                                        "r" -> if (inParagraph) inRun = true
                                        "t" -> if (inParagraph) inText = true
                                        // 只在正文 run 里处理制表符与换行，忽略段落属性 pPr 里的制表位定义
                                        "tab" -> if (inParagraph && inRun) sb.append('\t')
                                        "br", "cr" -> if (inParagraph && inRun) sb.append('\n')
                                    }
                                }
                                XmlPullParser.TEXT -> if (inParagraph && inText) sb.append(parser.text)
                                XmlPullParser.END_TAG -> if (isWord) {
                                    when (parser.name) {
                                        "t" -> inText = false
                                        "r" -> inRun = false
                                        "p" -> {
                                            if (inParagraph && sb.isNotEmpty() && !sb.endsWith("\n")) sb.append("\n\n")
                                            inParagraph = false
                                            inRun = false
                                            inText = false
                                        }
                                    }
                                }
                            }
                            event = parser.next()
                        }
                        break
                    }
                    entry = zis.nextEntry
                }
            }
        } catch (e: Exception) {
            Log.e("YYPlayer", "docx parse failed", e)
            throw IllegalStateException("【这份 Word 文档打不开，可以让子女另存为 PDF 再看】")
        }
        val text = sb.toString().trim('\n', '\r', ' ', '\t')
        return text.ifBlank { "这份文档里没有可显示的文字。" }
    }

    private fun overlayBackground(): GradientDrawable = GradientDrawable().apply {
        setColor(ThemeUi.argb(0xE8, ThemeUi.SPACE_DEEP)) // 91% 半透明深空蓝，透出纸面且不被正文干扰
    }

    /** 半透明浮层首次展示 8 秒后淡出；触屏或翻页/放大键唤醒 6 秒，上下键滑动时不挡正文 */
    private fun showControls(initial: Boolean = false) {
        if (destroyed) return
        controlsVisible = true
        topOverlay.visibility = View.VISIBLE
        bottomOverlay.visibility = View.VISIBLE
        pageBadge.visibility = View.GONE
        topOverlay.animate().cancel()
        bottomOverlay.animate().cancel()
        topOverlay.alpha = 1f
        bottomOverlay.alpha = 1f
        mainHandler.removeCallbacks(hideControlsTask)
        mainHandler.postDelayed(hideControlsTask, if (initial) 8000L else 6000L)
    }

    private fun hideControls() {
        if (destroyed || !controlsVisible) return
        controlsVisible = false
        topOverlay.animate().alpha(0f).setDuration(220).withEndAction {
            if (!controlsVisible) topOverlay.visibility = View.GONE
        }.start()
        bottomOverlay.animate().alpha(0f).setDuration(220).withEndAction {
            if (!controlsVisible) {
                bottomOverlay.visibility = View.GONE
                pageBadge.visibility = View.VISIBLE
            }
        }.start()
    }

    /** 遥控器方向键统一由阅读器处理：上下滑动、左右翻页、确定放大字 */
    fun onDpadKey(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (code != KeyEvent.KEYCODE_DPAD_UP && code != KeyEvent.KEYCODE_DPAD_DOWN &&
            code != KeyEvent.KEYCODE_DPAD_LEFT && code != KeyEvent.KEYCODE_DPAD_RIGHT &&
            code != KeyEvent.KEYCODE_DPAD_CENTER && code != KeyEvent.KEYCODE_ENTER) return false
        if (event.action == KeyEvent.ACTION_UP) return true
        if (event.repeatCount > 0) {
            val now = SystemClock.uptimeMillis()
            if (now - lastRepeatAt < 110L) return true
            lastRepeatAt = now
        } else {
            lastRepeatAt = 0L
        }
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> scrollOrTurn(-1)
            KeyEvent.KEYCODE_DPAD_DOWN -> scrollOrTurn(1)
            KeyEvent.KEYCODE_DPAD_LEFT -> { showControls(); panOrTurn(-1) }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { showControls(); panOrTurn(1) }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { showControls(); changeZoom(1) }
        }
        return true
    }

    private fun panOrTurn(dir: Int) {
        val canvas = pdfCanvas
        if (canvas != null && canvas.canPanHorizontally()) {
            val step = stage.width * 0.45f
            canvas.scrollByDx(if (dir > 0) -step else step)
            return
        }
        if (pdfRenderer != null) turnPage(dir)
    }

    private fun scrollOrTurn(dir: Int) {
        val step = (stage.height * 0.65f).toInt().coerceAtLeast(220)
        val dy = if (dir > 0) -step else step
        val canvas = pdfCanvas
        if (canvas != null) {
            val moved = canvas.scrollBy(dy.toFloat())
            if (!moved) {
                if (dir > 0 && pageIndex < pageCount - 1) turnPage(1, fromBottom = false)
                else if (dir < 0 && pageIndex > 0) turnPage(-1, fromBottom = true)
            }
        } else {
            docScroll?.scrollBy(0, dy.toInt())
        }
    }

    private fun renderCurrent() {
        ToastlessStatus.hide(stage)
        zoomLabel.text = "字大小 ${(zoom * 100).toInt()}%"
        hintView.text = if (ThemeUi.isTv) {
            when {
                pdfRenderer == null -> "上下键滑动 · 确定键放大/还原 · 返回键退出"
                zoom > 1.0f -> "上下键滑动 · 左右键移动画面 · 确定键放大/还原"
                else -> "上下键滑动 · 左右键翻页 · 确定键放大/还原"
            }
        } else {
            "上下滑动阅读 · 双击放大/还原 · 点一下显示状态"
        }
        if (pdfRenderer != null) {
            pageLabel.text = "第 ${pageIndex + 1} / $pageCount 页"
            pageBadge.text = pageLabel.text
            renderPdfPage()
        } else {
            pageLabel.text = "文字文档"
            pageBadge.text = "文字文档"
            renderDocx()
        }
    }

    /** 确定键在 5 档之间循环：放到最大再按一次回到正常字大小 */
    private fun changeZoom(delta: Int) {
        if (pdfRenderer != null) {
            zoomStep = (zoomStep + delta + zoomSteps.size) % zoomSteps.size
        } else {
            textStep = (textStep + delta + textSteps.size) % textSteps.size
        }
        renderCurrent()
    }

    private fun turnPage(delta: Int, fromBottom: Boolean = false) {
        if (pdfRenderer == null) return
        val next = pageIndex + delta
        if (next in 0 until pageCount) {
            pageIndex = next
            startAtBottom = fromBottom
            Store.saveProgress(file.path, 0L, page = pageIndex, fsId = file.fsId)
            renderCurrent()
        }
    }

    private fun renderPdfPage() {
        pdfPage?.close()
        cachedBitmap?.recycle()
        cachedBitmap = null
        pdfCanvas = null
        val renderer = pdfRenderer ?: return
        if (pageIndex !in 0 until renderer.pageCount) return
        val page = renderer.openPage(pageIndex)
        pdfPage = page
        // 以屏幕宽度为渲染目标：宽度占满时文字清晰，长边封顶 3000px 防 OOM
        val targetWidth = (stage.width.coerceAtLeast(1080) * if (ThemeUi.isTv) 1f else 1.5f)
        val maxSide = 3000
        val renderScale = minOf(
            targetWidth / page.width.coerceAtLeast(1),
            maxSide.toFloat() / maxOf(page.width, page.height).coerceAtLeast(1)
        ).coerceIn(0.25f, 4.0f)
        val w = (page.width * renderScale).toInt().coerceAtLeast(1)
        val h = (page.height * renderScale).toInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(ThemeUi.rgb(ThemeUi.PAPER))
        val matrix = Matrix().apply { setScale(renderScale, renderScale) }
        try {
            page.render(bitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            Log.d("YYPlayer", "pdf rendered page=$pageIndex pagePts=${page.width}x${page.height} bmp=${w}x${h} scale=$renderScale")
        } catch (e: Exception) {
            Log.e("YYPlayer", "pdf render failed", e)
        }
        cachedBitmap = bitmap
        val pv = PdfPageView(ctx, bitmap, zoom, startAtBottom,
            onDoubleTap = { showControls(); changeZoom(1) },
            onSwipeEdge = { dir -> turnPage(if (dir > 0) 1 else -1, fromBottom = dir < 0) }
        ).apply {
            tag = "primary_focus"
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        pdfCanvas = pv
        stage.removeAllViews()
        stage.addView(pv)
        pendingScrollFraction?.let { f -> pv.post { pv.setScrollFraction(f) } }
        pendingScrollFraction = null
        ThemeUi.focus(pv)
    }

    private fun renderDocx() {
        docScroll = null
        val sv = ScrollView(ctx).apply {
            setBackgroundColor(ThemeUi.rgb(ThemeUi.PAPER))
            isFocusable = true
            tag = "primary_focus"
        }
        val tv = TextView(ctx).apply {
            val sp = SpannableString(docxText)
            sp.setSpan(AbsoluteSizeSpan(textSteps[textStep], true), 0, sp.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            text = sp
            setTextColor(ThemeUi.rgb(ThemeUi.INK_ON_PAPER))
            setLineSpacing(1.45f, 1.0f)
            setPadding(ThemeUi.pad(ctx, 32f, 16f), ThemeUi.pad(ctx, 28f, 16f),
                ThemeUi.pad(ctx, 32f, 16f), ThemeUi.pad(ctx, 64f, 40f))
        }
        sv.addView(tv)
        docScroll = sv
        stage.removeAllViews()
        stage.addView(sv)
        ThemeUi.focus(sv)
    }

    /** 手机横竖屏切换：保留页码、字大小与阅读位置，按新屏宽重排 */
    fun onConfigurationChanged() {
        if (destroyed) return
        topOverlay.setPadding(0, ThemeUi.statusBarHeight(ctx), 0, 0)
        bottomOverlay.setPadding(0, 0, 0, ThemeUi.navBarHeight(ctx))
        pdfCanvas?.let { pendingScrollFraction = it.scrollFraction() }
        root.post { renderCurrent() }
        showControls()
    }

    fun confirmExit() {
        ThemeUi.confirm(ctx, "要退出阅读吗？下次打开会停在这一页。", "退出") {
            destroy()
            nav.showHome()
        }
    }

    fun destroy() {
        destroyed = true
        mainHandler.removeCallbacksAndMessages(null)
        try { pdfPage?.close() } catch (_: Exception) {}
        try { pdfRenderer?.close() } catch (_: Exception) {}
        try { pfd?.close() } catch (_: Exception) {}
        cachedBitmap?.recycle()
        cachedBitmap = null
        pdfCanvas = null
        docScroll = null
    }

    /** 默认宽度占满、上下键滑动的 PDF 画布；放大后可触屏拖动 */
    private class PdfPageView(
        ctx: Context,
        private val bitmap: Bitmap,
        private val zoom: Float,
        private val startAtBottom: Boolean,
        private val onDoubleTap: () -> Unit,
        private val onSwipeEdge: (Int) -> Unit
    ) : View(ctx) {
        private var offsetX = 0f
        private var offsetY = 0f
        private var lastX = 0f
        private var lastY = 0f
        private var totalDy = 0f
        private var startedAtEdge = 0
        private var initialized = false
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        private val scaleDetector = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean = true
        })
        private val tapDetector = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                onDoubleTap()
                return true
            }
        })

        init {
            isFocusable = true
        }

        private fun drawSize(): Pair<Float, Float> {
            val fit = width.toFloat() / bitmap.width.coerceAtLeast(1)
            return bitmap.width * fit * zoom to bitmap.height * fit * zoom
        }

        fun scrollBy(dy: Float): Boolean {
            val minY = minOf(0f, height - drawSize().second)
            val next = (offsetY + dy).coerceIn(minY, 0f)
            if (kotlin.math.abs(next - offsetY) < 1f) return false
            offsetY = next
            invalidate()
            return true
        }

        fun scrollFraction(): Float {
            val minY = minOf(0f, height - drawSize().second)
            return if (minY < -2f) (offsetY / minY).coerceIn(0f, 1f) else 0f
        }

        fun setScrollFraction(f: Float) {
            val minY = minOf(0f, height - drawSize().second)
            offsetY = minY * f.coerceIn(0f, 1f)
            invalidate()
        }

        fun canPanHorizontally(): Boolean = drawSize().first > width + 2f

        fun scrollByDx(dx: Float): Boolean {
            val minX = minOf(0f, width - drawSize().first)
            val next = (offsetX + dx).coerceIn(minX, 0f)
            if (kotlin.math.abs(next - offsetX) < 1f) return false
            offsetX = next
            invalidate()
            return true
        }

        private fun clampOffsets() {
            val (dw, dh) = drawSize()
            offsetX = offsetX.coerceIn(minOf(0f, width - dw), 0f)
            offsetY = offsetY.coerceIn(minOf(0f, height - dh), 0f)
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            if (!initialized && w > 0 && h > 0) {
                initialized = true
                if (startAtBottom) offsetY = minOf(0f, h - drawSize().second)
            }
            clampOffsets()
            postInvalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            canvas.drawColor(ThemeUi.rgb(ThemeUi.SPACE_DEEP))
            if (width <= 0 || height <= 0 || bitmap.isRecycled) return
            val (drawW, drawH) = drawSize()
            val left = if (zoom > 1.0f) offsetX else (width - drawW) / 2f
            val top = offsetY
            canvas.save()
            canvas.clipRect(0f, 0f, width.toFloat(), height.toFloat())
            // 纸面阴影
            canvas.drawRect(RectF(left + 4f, top + 6f, left + drawW + 4f, top + drawH + 6f),
                Paint().apply { color = Color.argb(90, 0, 0, 0) })
            canvas.drawBitmap(bitmap, null, RectF(left, top, left + drawW, top + drawH), paint)
            canvas.restore()
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            scaleDetector.onTouchEvent(event)
            tapDetector.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastX = event.x; lastY = event.y; totalDy = 0f
                    val minY = minOf(0f, height - drawSize().second)
                    startedAtEdge = when {
                        offsetY <= minY + 2f -> 1   // 页尾
                        offsetY >= -2f -> -1        // 页首
                        else -> 0
                    }
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = event.y - lastY
                    offsetX += event.x - lastX
                    offsetY += dy
                    totalDy += dy
                    clampOffsets()
                    lastX = event.x; lastY = event.y
                    invalidate()
                }
                MotionEvent.ACTION_UP -> {
                    val minY = minOf(0f, height - drawSize().second)
                    if (startedAtEdge == 1 && totalDy < -60f && offsetY <= minY + 2f) onSwipeEdge(1)
                    else if (startedAtEdge == -1 && totalDy > 60f && offsetY >= -2f) onSwipeEdge(-1)
                }
            }
            return true
        }
    }
}
