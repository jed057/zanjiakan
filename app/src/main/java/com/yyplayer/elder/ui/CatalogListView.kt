package com.yyplayer.elder.ui

import android.content.Context
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.yyplayer.elder.data.BaiduFile
import com.yyplayer.elder.data.Catalog
import com.yyplayer.elder.data.FileKind

/** 分类内容大厅：跨目录铺平，按时间倒序，点一下直接播/读，不用翻年/月/场次 */
class CatalogListView(ctx: Context, private val nav: Navigator, private val category: String) {
    private val box = ThemeUi.pageContent(ctx)
    private lateinit var sortNameGroup: LinearLayout
    private lateinit var sortOrderGroup: LinearLayout
    private lateinit var subtitleView: TextView
    private lateinit var rowsSlot: LinearLayout

    private var sortBy = "date"
    private var desc = true
    val view: View

    init {
        buildChrome(ctx)
        view = ThemeUi.shell(ctx, nav, category, box)
        renderRows()
    }

    private fun titleText(): String = when (category) {
        "video" -> "所有视频"
        "audio" -> "所有音频"
        "doc" -> "所有文档"
        else -> "所有内容"
    }

    private fun sortText(): String =
        (if (sortBy == "name") "名称" else "更新日期") + " · " +
            if (desc) (if (sortBy == "name") "Z→A" else "新→旧")
            else (if (sortBy == "name") "A→Z" else "旧→新")

    private fun buildChrome(ctx: Context) {
        val head = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ThemeUi.dp(ctx, ThemeUi.SP3), ThemeUi.dp(ctx, ThemeUi.SP3),
                ThemeUi.dp(ctx, ThemeUi.SP3), ThemeUi.dp(ctx, ThemeUi.SP2))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        subtitleView = ThemeUi.text(ctx, "", ThemeUi.smallSp(ctx), ThemeUi.INK_SUB, false, 2, 1.25f)
        head.addView(ThemeUi.text(ctx, titleText(), ThemeUi.titleSp(ctx) * 1.12f, ThemeUi.INK, true, 1))
        head.addView(subtitleView.apply { setPadding(0, ThemeUi.dp(ctx, ThemeUi.SP1), 0, 0) })
        box.addView(head)

        sortNameGroup = ThemeUi.pillGroup(ctx, listOf("name" to "按名称", "date" to "按更新日期"), sortBy) { key ->
            sortBy = key
            ThemeUi.setActivePill(sortNameGroup, key)
            subtitleView.text = subtitleText()
            renderRows()
        }
        sortOrderGroup = ThemeUi.pillGroup(ctx, listOf("asc" to "正序", "desc" to "反序"),
            if (desc) "desc" else "asc") { key ->
            desc = key == "desc"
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
                addView(sortNameGroup)
                addView(View(ctx).apply {
                    setBackgroundColor(ThemeUi.rgb(ThemeUi.BORDER))
                    layoutParams = LinearLayout.LayoutParams(1, ThemeUi.dp(ctx, 44)).apply {
                        leftMargin = ThemeUi.pad(ctx, ThemeUi.SP1, 6)
                        rightMargin = ThemeUi.pad(ctx, ThemeUi.SP1, 6)
                        gravity = android.view.Gravity.CENTER_VERTICAL
                    }
                })
                addView(sortOrderGroup)
            })
        })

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

    private fun subtitleText(): String {
        val count = Catalog.category(category).size
        return "共 $count 个 · ${sortText()} · 点一下直接看"
    }

    private fun renderRows() {
        rowsSlot.removeAllViews()
        val ctx = box.context
        subtitleView.text = subtitleText()
        var files = Catalog.category(category)
        files = if (sortBy == "name") {
            files.sortedWith(compareBy<BaiduFile> { it.name.lowercase() }.thenBy { it.name })
        } else {
            files.sortedWith(compareBy<BaiduFile> { Catalog.effectiveTime(it) }
                .thenBy { it.name.lowercase() })
        }
        if (desc) files = files.asReversed()

        if (files.isEmpty()) {
            rowsSlot.addView(ThemeUi.info(ctx, "这里还没有内容，可以让子女把文件传进授权的网盘目录。"))
        } else {
            files.forEach { f ->
                val date = Catalog.dateLabel(f)
                val title = Catalog.displayTitle(f)
                val label = when {
                    f.kind == FileKind.DOCUMENT || f.kind == FileKind.LEGACY_DOC -> "读文件"
                    f.isVideo -> "看视频"
                    else -> "听音频"
                }
                val sub = if (date.isNotBlank()) "$date · ${f.name}" else f.name
                rowsSlot.addView(ThemeUi.sessionCard(ctx, date, title, sub,
                    listOf(label to {
                        if (f.kind == FileKind.DOCUMENT) nav.showDoc(f)
                        else if (f.kind == FileKind.LEGACY_DOC) {
                            ThemeUi.message(ctx, "这是老式 .doc 文件，请让子女转成 PDF 或 DOCX 后再看。")
                        } else nav.showPlayer(f)
                    })))
            }
        }
        rowsSlot.addView(ThemeUi.button(ctx, "按文件夹找（原目录）", {
            nav.showList(category)
        }, 76f))
        if (files.isNotEmpty()) ThemeUi.firstFocusable(rowsSlot)?.tag = "primary_focus"
        box.post {
            val target = ThemeUi.firstFocusable(rowsSlot) ?: ThemeUi.firstFocusable(sortOrderGroup)
            target?.let { ThemeUi.focus(it) }
        }
    }
}
