package com.yyplayer.elder.ui

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.yyplayer.elder.data.BaiduApi
import com.yyplayer.elder.data.BaiduFile
import com.yyplayer.elder.data.Catalog
import com.yyplayer.elder.data.FileKind
import com.yyplayer.elder.data.Store
import com.yyplayer.elder.data.friendlyMessage
import java.util.concurrent.Executors

/** 只展示用户授权的目录，且严格限制在授权目录树内浏览 */
class FileListView(
    ctx: Context,
    private val nav: Navigator,
    category: String
) {
    private enum class SortBy { NAME, DATE }

    private companion object {
        /** 同目录缓存超过这个时长，再进入时自动后台刷新一次（保护百度接口配额） */
        const val DIR_FRESH_MS = 45_000L
    }

    private val box = ThemeUi.pageContent(ctx)
    private val ui = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()

    private var categoryNow = category
    private var sortBy = SortBy.DATE
    private var descending = true
    private val roots = Store.visibleRoots
    private var currentDir: String? = null // null = 显示授权根目录选择器
    private var forceRefresh = false
    private var generation = 0
    private var cachedFiles: List<BaiduFile> = emptyList()

    // 固定框架：只在 rowsSlot 内替换内容，避免整页重建造成闪烁与焦点丢失
    private lateinit var titleView: TextView
    private lateinit var subtitleView: TextView
    private lateinit var categoryGroup: LinearLayout
    private lateinit var sortNameGroup: LinearLayout
    private lateinit var sortOrderGroup: LinearLayout
    private lateinit var dirBar: LinearLayout
    private lateinit var locationView: TextView
    private lateinit var backBtn: TextView
    private lateinit var rowsSlot: LinearLayout

    /** 只创建一次 shell，绝不随目录切换重建 */
    val view: View

    init {
        buildChrome(ctx)
        view = ThemeUi.shell(ctx, nav, categoryNow, box)
        load()
    }

    private fun titleText(): String = when (categoryNow) {
        "video" -> "看视频"
        "audio" -> "听戏 · 听书"
        "doc" -> "看文件 · 读大字"
        else -> "全部文件"
    }

    private fun sortText(): String {
        val by = if (sortBy == SortBy.NAME) "名称" else "更新日期"
        val dir = if (descending) (if (sortBy == SortBy.NAME) "Z→A" else "新→旧")
        else (if (sortBy == SortBy.NAME) "A→Z" else "旧→新")
        return "$by · $dir"
    }

    private fun buildChrome(ctx: Context) {
        val head = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ThemeUi.dp(ctx, ThemeUi.SP3), ThemeUi.dp(ctx, ThemeUi.SP3),
                ThemeUi.dp(ctx, ThemeUi.SP3), ThemeUi.dp(ctx, ThemeUi.SP2))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        titleView = ThemeUi.text(ctx, titleText(), ThemeUi.titleSp(ctx) * 1.12f, ThemeUi.INK, true, 1)
        subtitleView = ThemeUi.text(ctx, "",
            ThemeUi.smallSp(ctx), ThemeUi.INK_SUB, false, 2, 1.25f).apply {
            setPadding(0, ThemeUi.dp(ctx, ThemeUi.SP1), 0, 0)
        }
        head.addView(titleView)
        head.addView(subtitleView)
        box.addView(head)

        box.addView(ThemeUi.chipBar(ctx, listOf(
            "video" to "视频", "audio" to "音频", "doc" to "文档", "all" to "全部"
        ), categoryNow) { key ->
            categoryNow = key
            titleView.text = titleText()
            ThemeUi.setActivePill(categoryGroup, key)
            ThemeUi.setActiveRail(view, key)
            renderRows()
        }.also { bar ->
            categoryGroup = (bar as HorizontalScrollView).getChildAt(0) as LinearLayout
        })

        // 排序行：按名称 / 按更新日期 + 正序 / 反序
        sortNameGroup = ThemeUi.pillGroup(ctx,
            listOf("name" to "按名称", "date" to "按更新日期"),
            if (sortBy == SortBy.NAME) "name" else "date"
        ) { key ->
            sortBy = if (key == "name") SortBy.NAME else SortBy.DATE
            ThemeUi.setActivePill(sortNameGroup, key)
            subtitleView.text = subtitleText()
            renderRows()
        }
        sortOrderGroup = ThemeUi.pillGroup(ctx,
            listOf("asc" to "正序", "desc" to "反序"),
            if (descending) "desc" else "asc"
        ) { key ->
            descending = key == "desc"
            ThemeUi.setActivePill(sortOrderGroup, key)
            subtitleView.text = subtitleText()
            renderRows()
        }
        box.addView(HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false
            clipChildren = false
            clipToPadding = false
            setPadding(ThemeUi.dp(ctx, 4f), ThemeUi.dp(ctx, 4f), ThemeUi.dp(ctx, 4f), ThemeUi.dp(ctx, 4f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = ThemeUi.dp(ctx, ThemeUi.SP1) }
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                clipChildren = false
                clipToPadding = false
                addView(sortNameGroup)
                addView(View(ctx).apply {
                    setBackgroundColor(ThemeUi.rgb(ThemeUi.BORDER))
                    layoutParams = LinearLayout.LayoutParams(1, ThemeUi.dp(ctx, 44)).apply {
                        leftMargin = ThemeUi.dp(ctx, ThemeUi.SP1)
                        rightMargin = ThemeUi.dp(ctx, ThemeUi.SP1)
                        gravity = Gravity.CENTER_VERTICAL
                    }
                })
                addView(sortOrderGroup)
            })
        })

        dirBar = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            clipChildren = false
            clipToPadding = false
        }
        locationView = ThemeUi.info(ctx, "")
        dirBar.addView(locationView)
        val actions = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
        }
        backBtn = ThemeUi.button(ctx, "← 返回文件夹列表", {
            currentDir = parentDir()
            forceRefresh = false
            generation++
            load()
        }, 72f)
        backBtn.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            rightMargin = ThemeUi.dp(ctx, ThemeUi.SP1)
        }
        val refreshBtn = ThemeUi.button(ctx, "刷新列表", {
            forceRefresh = true
            load()
        }, 72f)
        refreshBtn.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            leftMargin = ThemeUi.dp(ctx, ThemeUi.SP1)
        }
        actions.addView(backBtn)
        actions.addView(refreshBtn)
        dirBar.addView(actions)
        box.addView(dirBar)

        rowsSlot = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        box.addView(rowsSlot)
        subtitleView.text = subtitleText()
    }

    /** 上一级仍在授权目录树内时返回上一级，否则回到授权根目录选择器 */
    private fun parentDir(): String? {
        val cur = currentDir ?: return null
        val parent = cur.substringBeforeLast('/').ifBlank { "/" }
        return if (parent != cur && BaiduApi.isPathAuthorized(parent)) parent else null
    }

    private fun subtitleText(): String = if (roots.isEmpty()) {
        "尚未选择授权文件夹"
    } else {
        "已授权 ${roots.size} 个文件夹 · ${sortText()} · 文件夹排在最前"
    }

    private fun load() {
        val ctx = box.context
        val dir = currentDir
        dirBar.visibility = if (dir == null) View.GONE else View.VISIBLE
        subtitleView.text = subtitleText()

        if (dir == null) {
            cachedFiles = emptyList()
            generation++
            renderRows()
            return
        }

        locationView.text = "当前位置：$dir"
        backBtn.text = if (parentDir() != null) "← 返回上一级" else "← 返回文件夹列表"
        backBtn.contentDescription = backBtn.text
        val gen = ++generation
        val forced = forceRefresh
        forceRefresh = false

        // 有缓存先同帧渲染（不闪屏），随后后台静默拉最新列表；缓存过期或点「刷新列表」时必拉
        val cached = runCatching {
            Store.getDirCache(dir)?.let { BaiduApi.listDir(dir, "", false) }
        }.getOrNull()
        if (cached != null) {
            cachedFiles = cached
            renderRows()
            if (!forced && Store.dirCacheAgeMs(dir) < DIR_FRESH_MS) return
        } else {
            renderPlaceholder("正在打开这个文件夹…")
        }

        executor.execute {
            val result = runCatching {
                BaiduApi.listDir(dir, OAuthSafeToken.get(), true)
            }
            ui.post {
                if (gen != generation || ctx !is android.app.Activity || ctx.isFinishing) return@post
                result.onSuccess { files ->
                    val changed = files != cachedFiles
                    cachedFiles = files
                    // 列表没变就不重绘，避免打断正看着列表的爸妈
                    if (changed) renderRows()
                    else if (forced) ThemeUi.message(ctx, "已经是最新的了")
                }.onFailure { t ->
                    if (cached == null) renderPlaceholder(friendlyMessage(t), retry = true)
                    else if (forced) ThemeUi.message(ctx, "没刷新成功，先看着上次的内容")
                }
            }
        }
    }

    private fun filterFiles(files: List<BaiduFile>): List<BaiduFile> = files.filter {
        it.isDir || when (categoryNow) {
            "video" -> it.isVideo
            "audio" -> it.isAudio
            "doc" -> it.kind == FileKind.DOCUMENT || it.kind == FileKind.LEGACY_DOC
            else -> true
        }
    }

    private fun sortedFiles(files: List<BaiduFile>): List<BaiduFile> {
        val byName: Comparator<BaiduFile> = compareBy<BaiduFile> { it.name.lowercase() }
            .thenBy { it.name }
        val byDate: Comparator<BaiduFile> = compareBy<BaiduFile> { Catalog.effectiveTime(it) }
            .thenBy { it.name.lowercase() }
        val inner = (if (sortBy == SortBy.NAME) byName else byDate).let {
            if (descending) it.reversed() else it
        }
        return files.sortedWith(compareBy<BaiduFile> { if (it.isDir) 0 else 1 }.then(inner))
    }

    /** 清列表前先把焦点挪到稳定的内容区控件，避免焦点跳到左侧导航「首页」 */
    private fun parkFocusInContent() {
        val focused = rowsSlot.findFocus()
        if (focused != null) {
            ThemeUi.firstFocusable(dirBar)
                ?: ThemeUi.firstFocusable(sortOrderGroup)
                ?: ThemeUi.firstFocusable(categoryGroup)
                ?.let { ThemeUi.focus(it) }
        }
    }

    private fun renderPlaceholder(msg: String, retry: Boolean = false) {
        parkFocusInContent()
        rowsSlot.removeAllViews()
        val ctx = box.context
        rowsSlot.addView(ThemeUi.info(ctx, msg))
        if (retry) {
            rowsSlot.addView(ThemeUi.button(ctx, "再试一次", {
                forceRefresh = true
                load()
            }, 72f))
        }
    }

    private fun renderRows() {
        // 记住刷新前焦点所在的条目，后台刷新回来后尽量把焦点留在同一项上
        val keepTag = rowsSlot.findFocus()?.tag as? String
        parkFocusInContent()
        rowsSlot.removeAllViews()
        val ctx = box.context

        if (roots.isEmpty()) {
            rowsSlot.addView(ThemeUi.info(ctx, "还没有选好文件夹，请回首页点「连接百度网盘」重新选。"))
            return
        }

        if (currentDir == null) {
            rowsSlot.addView(ThemeUi.section(ctx, "我的文件夹", "仅显示已授权的 ${roots.size} 个"))
            roots.forEachIndexed { idx, root ->
                val display = root.substringAfterLast('/').ifBlank { root }
                rowsSlot.addView(ThemeUi.card(ctx, display, root, "folder", {
                    currentDir = root
                    forceRefresh = false
                    load()
                }, ThemeUi.BRAND, true).apply {
                    if (idx == 0) tag = "primary_focus"
                })
            }
            requestContentFocus(keepTag)
            return
        }

        val files = sortedFiles(filterFiles(cachedFiles))
        if (files.isEmpty()) {
            rowsSlot.addView(ThemeUi.info(ctx, "这个文件夹里还没有${titleText().removePrefix("看")}"))
            rowsSlot.addView(ThemeUi.info(ctx, "可以让子女把文件放进这个文件夹，再点「刷新列表」"))
            requestContentFocus(keepTag)
            return
        }

        files.forEachIndexed { idx, f ->
            val label = when {
                f.isDir -> "文件夹"
                f.kind == FileKind.DOCUMENT -> "文档 · 可放大阅读"
                f.kind == FileKind.LEGACY_DOC -> "老格式文档"
                f.isVideo -> "视频"
                else -> "音频"
            }
            val sizeText = if (!f.isDir && f.size > 0) {
                val mb = f.size / 1024 / 1024
                if (mb >= 1) " · ${mb}MB" else " · ${f.size / 1024}KB"
            } else ""
            val badge = when {
                f.isDir -> "folder"
                f.kind == FileKind.DOCUMENT -> "text"
                f.isVideo -> "video"
                f.isAudio -> "audio"
                else -> "all"
            }
            val badgeColor = when {
                f.isDir || f.kind == FileKind.DOCUMENT -> ThemeUi.CYAN
                else -> ThemeUi.CYAN_SOFT
            }
            rowsSlot.addView(ThemeUi.card(ctx, f.name, label + sizeText, badge, {
                if (f.isDir) {
                    if (!BaiduApi.isPathAuthorized(f.path)) {
                        ThemeUi.message(ctx, "这个文件夹不在已授权范围内，请重新连接网盘并选好文件夹。")
                        return@card
                    }
                    currentDir = f.path
                    forceRefresh = false
                    load()
                } else if (f.kind == FileKind.LEGACY_DOC) {
                    ThemeUi.message(ctx, "这是老式 .doc 文件，请让子女转成 PDF 或 DOCX 后再看。")
                } else if (f.kind == FileKind.DOCUMENT) {
                    nav.showDoc(f)
                } else {
                    nav.showPlayer(f)
                }
            }, badgeColor).apply {
                tag = if (idx == 0) "primary_focus" else "row:${f.path}"
            })
        }
        requestContentFocus(keepTag)
    }

    private fun requestContentFocus(keepTag: String? = null) {
        box.post {
            val preferred = keepTag?.takeIf { it.startsWith("row:") }
                ?.let { rowsSlot.findViewWithTag<View>(it) }
            val target = preferred
                ?: rowsSlot.findViewWithTag<View>("primary_focus")
                ?: ThemeUi.firstFocusable(rowsSlot)
                ?: ThemeUi.firstFocusable(dirBar)
                ?: ThemeUi.firstFocusable(sortOrderGroup)
                ?: ThemeUi.firstFocusable(categoryGroup)
            target?.let { ThemeUi.focus(it) }
        }
    }
}

/** 确保 token 有效，失效时自动刷新；失败抛可展示的异常 */
internal object OAuthSafeToken {
    fun get(): String {
        val token = com.yyplayer.elder.oauth.OAuth.ensureToken()
            ?: throw IllegalStateException("【连接过期了，请回到首页点「连接百度网盘」】")
        return token
    }
}
