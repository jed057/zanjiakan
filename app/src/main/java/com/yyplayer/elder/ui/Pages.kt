package com.yyplayer.elder.ui

import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.yyplayer.elder.BuildConfig
import com.yyplayer.elder.data.BaiduFile
import com.yyplayer.elder.data.Catalog
import com.yyplayer.elder.data.FileKind
import com.yyplayer.elder.data.Notice
import com.yyplayer.elder.data.ContentItem
import com.yyplayer.elder.data.Store
import com.yyplayer.elder.oauth.OAuth
import com.yyplayer.elder.oauth.OAuthWebViewActivity

interface Navigator {
    fun showHome()
    fun showOAuth()
    fun showFeed(category: String)
    fun showList(category: String)
    fun showPlayer(file: BaiduFile)
    fun showDoc(file: BaiduFile)
    fun showSettings()
    fun showAbout()
    fun runBusy(label: String, work: () -> Unit)
}

object Pages {

    fun home(ctx: Context, nav: Navigator): View {
        // 本地已有目录缓存即可秒级聚合，不额外请求百度 API
        Catalog.merge(null)
        val box = ThemeUi.pageContent(ctx)
        box.addView(ThemeUi.header(ctx, "欢迎回来", "点一下就能看，不用翻目录"))
        val noticeSlot = LinearLayout(ctx).apply {
            tag = "notice_slot"
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        box.addView(noticeSlot)

        if (Store.accessToken.isNullOrBlank()) {
            box.addView(ThemeUi.cta(ctx, "连接百度网盘", { nav.showOAuth() }))
            box.addView(ThemeUi.info(ctx, "只需设置一次，以后打开就能看"))
            box.addView(ThemeUi.card(ctx, "设置", "调整字大小、重新连接", "settings", { nav.showSettings() }))
            return ThemeUi.shell(ctx, nav, "home", box)
        }

        checkNotice(ctx, nav, noticeSlot, false)

        // ① 接着看：上次没看完的，一键续播
        val last = Store.lastPath
        if (!last.isNullOrBlank()) {
            val name = last.substringAfterLast('/')
            val pos = Store.getPosition(last)
            val hint = if (pos > 5000L) "上次看到 ${fmt(pos)} · 点这里接着看" else "点这里继续播放"
            box.addView(ThemeUi.cta(ctx, "接着看《$name》", {
                val file = BaiduFile(Store.getFsId(last), last, name, 0L, false, 0,
                    Catalog.load().firstOrNull { it.path == last }?.mtime ?: 0L)
                if (file.kind == FileKind.DOCUMENT) nav.showDoc(file)
                else nav.showPlayer(file)
            }, hint))
        }

        // ② 最新内容：开机第一焦点，OK 一下直接播
        val items = Catalog.items()
        val latest = Catalog.latest()
        if (latest != null) {
            box.addView(ThemeUi.section(ctx, "最新内容", "刚放好的"))
            box.addView(contentCard(ctx, nav, latest, highlight = true))
        }

        // ③ 最近更新：按真实修改时间铺平排序，上下翻、OK 播
        val recent = items.filter { it.primary != null && it != latest }.take(6)
        if (recent.isNotEmpty()) {
            box.addView(ThemeUi.section(ctx, "最近更新", "按时间排好，点一下就播"))
            recent.forEach { s -> box.addView(contentCard(ctx, nav, s)) }
        }

        // ④ 分类大厅与目录兜底
        box.addView(ThemeUi.section(ctx, "换个方式找"))
        box.addView(ThemeUi.card(ctx, "看视频", "所有视频，不用翻目录", "video", { nav.showFeed("video") }, ThemeUi.TEAL, true))
        box.addView(ThemeUi.card(ctx, "听音频", "所有录音与回放", "audio", { nav.showFeed("audio") }, ThemeUi.SAGE, true))
        box.addView(ThemeUi.card(ctx, "看文档", "PDF、Word 大字阅读", "doc", { nav.showFeed("doc") }, ThemeUi.DUSTY_ROSE, true))
        box.addView(ThemeUi.card(ctx, "按文件夹找", "原网盘目录，完整保留", "folder", { nav.showList("all") }, ThemeUi.SLATE_BLUE))
        box.addView(ThemeUi.card(ctx, "设置", "字大小、重新连接网盘", "settings", { nav.showSettings() }, ThemeUi.SLATE_BLUE))
        return ThemeUi.shell(ctx, nav, "home", box)
    }

    private fun contentCard(ctx: Context, nav: Navigator, s: ContentItem, highlight: Boolean = false): View {
        val actions = mutableListOf<Pair<String, () -> Unit>>()
        s.video?.let { f -> actions.add("看视频" to { nav.showPlayer(f) }) }
        s.audio?.let { f -> actions.add("听音频" to { nav.showPlayer(f) }) }
        if (actions.isEmpty()) {
            s.docs.firstOrNull()?.let { f -> actions.add("读文件" to { nav.showDoc(f) }) }
        }
        val kind = when {
            s.video != null && s.audio != null -> "视频 · 音频"
            s.video != null -> "视频"
            s.audio != null -> "音频"
            else -> "文档"
        }
        val sub = s.all.firstOrNull()?.let { f ->
            val parent = f.path.substringBeforeLast('/').substringAfterLast('/')
            if (parent.isNotBlank()) "$kind · $parent" else kind
        } ?: kind
        return ThemeUi.sessionCard(ctx, s.dateLabel, s.title, sub, actions, highlight)
    }

    /** 由首页或 MainActivity.onResume 调用，把云端新内容提醒挂到首页预留位置 */
    fun checkNotice(ctx: Context, nav: Navigator, slot: LinearLayout, force: Boolean) {
        Notice.checkAsync(ctx, force, { item ->
            if (item == null || !slot.isAttachedToWindow) return@checkAsync
            slot.removeAllViews()
            slot.addView(ThemeUi.noticeBanner(ctx, item.title, item.note,
                {
                    Notice.dismiss(item)
                    slot.removeAllViews()
                    openNoticeTarget(nav, item)
                },
                {
                    Notice.dismiss(item)
                    slot.removeAllViews()
                }))
        }) {
            if (slot.isAttachedToWindow) nav.showHome()
        }
    }

    /** 提醒带 path 时，爸妈点一下直接打开对应内容，不用翻目录 */
    private fun openNoticeTarget(nav: Navigator, item: Notice.Item) {
        if (item.path.isBlank()) {
            nav.showFeed(item.category)
            return
        }
        val entry = Catalog.load().firstOrNull { it.path == item.path }
        val file = BaiduFile(
            entry?.fsId ?: Store.getFsId(item.path), item.path,
            item.path.substringAfterLast('/'), entry?.size ?: 0L, false, 0,
            entry?.mtime ?: 0L, entry?.contentDate ?: 0L
        )
        when (file.kind) {
            FileKind.DOCUMENT, FileKind.LEGACY_DOC -> nav.showDoc(file)
            FileKind.VIDEO, FileKind.AUDIO -> nav.showPlayer(file)
            else -> nav.showFeed(item.category)
        }
    }

    private fun fmt(ms: Long): String {
        val s = ms / 1000
        return String.format(java.util.Locale.CHINA, "%02d:%02d", s / 60, s % 60)
    }

    fun oauth(ctx: Context, nav: Navigator): View {
        val box = ThemeUi.pageContent(ctx)
        box.addView(ThemeUi.header(ctx, "连接百度网盘", "只需设置一次，以后打开就能看"))

        if (!ThemeUi.isTv) {
            box.addView(ThemeUi.section(ctx, "怎么连", "手机上点几下就好"))
            box.addView(ThemeUi.info(ctx, "第 1 步：点下面按钮，登录爸妈的百度账号"))
            box.addView(ThemeUi.info(ctx, "第 2 步：勾选放视频和文件的文件夹，点同意"))
            box.addView(ThemeUi.info(ctx, "第 3 步：自动连上，电视也会同步看到内容"))
            box.addView(ThemeUi.cta(ctx, "连接百度网盘", {
                ctx.startActivity(Intent(ctx, OAuthWebViewActivity::class.java))
            }))
            box.addView(ThemeUi.card(ctx, "返回首页", "", "back", { nav.showHome() }, ThemeUi.BRAND_SOFT))
            return ThemeUi.shell(ctx, nav, "home", box)
        }

        box.addView(ThemeUi.section(ctx, "怎么连", "电视不用打字"))
        box.addView(ThemeUi.info(ctx, "第 1 步：在手机上打开「咱家看」App"))
        box.addView(ThemeUi.info(ctx, "第 2 步：点「连接百度网盘」，登录网盘并勾选文件夹"))
        box.addView(ThemeUi.info(ctx, "第 3 步：电视会自动连上，不用填任何码"))

        val waitView = ThemeUi.info(ctx, "正在等待手机完成授权…")
        waitView.setTextColor(ThemeUi.rgb(ThemeUi.INK))
        box.addView(waitView)
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        var active = true
        box.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                val poller = object : Runnable {
                    override fun run() {
                        if (!active) return
                        Thread {
                            try {
                                val r = OAuth.poll()
                                if (r != null) {
                                    handler.post {
                                        if (!active) return@post
                                        active = false
                                        OAuth.apply(r)
                                        nav.showHome()
                                    }
                                    return@Thread
                                }
                            } catch (_: Exception) { }
                            if (active) handler.postDelayed(this, 2000L)
                        }.start()
                    }
                }
                handler.post(poller)
            }
            override fun onViewDetachedFromWindow(v: View) { active = false }
        })

        box.addView(ThemeUi.card(ctx, "返回首页", "", "back", { nav.showHome() }, ThemeUi.BRAND_SOFT))
        return ThemeUi.shell(ctx, nav, "home", box)
    }

    fun settings(ctx: Context, nav: Navigator): View {
        val box = ThemeUi.pageContent(ctx)
        box.addView(ThemeUi.header(ctx, "设置", "字大小与网盘连接"))
        box.addView(ThemeUi.section(ctx, "字大小", "国标建议 18sp 以上"))
        val labels = arrayOf("标准大字", "大字（推荐）", "特大字")
        labels.forEachIndexed { idx, label ->
            val selected = Store.fontLevel == idx
            box.addView(ThemeUi.card(ctx, label, if (selected) "当前使用" else "",
                if (selected) "check" else "text",
                { Store.fontLevel = idx; nav.showSettings() },
                if (selected) ThemeUi.BRAND else ThemeUi.BRAND_SOFT))
        }
        box.addView(ThemeUi.section(ctx, "网盘"))
        box.addView(ThemeUi.card(ctx, "重新连接网盘", "重新选择要开放的文件夹", "cloud", {
            Store.clearAuth()
            nav.showOAuth()
        }, ThemeUi.BRAND))
        box.addView(ThemeUi.card(ctx, "刷新网盘目录", "文件有变动时点一下", "refresh", {
            nav.runBusy("正在更新目录，请稍候…") { Store.clearDirCache() }
            nav.showHome()
        }, ThemeUi.BRAND_SOFT))
        box.addView(ThemeUi.card(ctx, "连接服务地址（子女调试用）", "", "settings", {
            val input = EditText(ctx).apply {
                setText(Store.oauthEndpoint)
                textSize = ThemeUi.smallSp(ctx)
                setTextColor(ThemeUi.rgb(ThemeUi.INK))
                minHeight = ThemeUi.dp(ctx, 72f)
            }
            val dlg = android.app.AlertDialog.Builder(ctx)
                .setTitle("连接服务地址")
                .setView(input)
                .setPositiveButton("保存") { _: DialogInterface, _: Int ->
                    val v = input.text.toString().trim()
                    if (v.startsWith("http://") || v.startsWith("https://")) Store.oauthEndpoint = v
                }
                .setNegativeButton("取消", null)
                .create()
            dlg.show()
        }, ThemeUi.BRAND_SOFT))
        box.addView(ThemeUi.card(ctx, "关于咱家看", "品牌、新内容提醒说明", "brand", { nav.showAbout() }, ThemeUi.BRAND_SOFT))
        box.addView(ThemeUi.info(ctx, "应用编号：${BuildConfig.BAIDU_APP_ID} ｜ 版本 ${BuildConfig.VERSION_NAME}"))
        return ThemeUi.shell(ctx, nav, "settings", box)
    }

    fun about(ctx: Context, nav: Navigator): View {
        val box = ThemeUi.pageContent(ctx)
        box.addView(ThemeUi.header(ctx, "关于咱家看"))

        box.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(ThemeUi.dp(ctx, ThemeUi.SP3), ThemeUi.dp(ctx, ThemeUi.SP4),
                ThemeUi.dp(ctx, ThemeUi.SP3), ThemeUi.dp(ctx, ThemeUi.SP4))
            background = ThemeUi.frostedCard(ctx, ThemeUi.BRAND_TINT, false, ThemeUi.R_CARD)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = ThemeUi.dp(ctx, ThemeUi.SP2) }
            addView(ThemeUi.brandMark(ctx, 72).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = ThemeUi.dp(ctx, ThemeUi.SP2) }
            })
            addView(ThemeUi.displayText(ctx, ThemeUi.BRAND_NAME, ThemeUi.titleSp(ctx) * 1.45f, ThemeUi.INK, 0.18f, 1).apply {
                gravity = Gravity.CENTER
            })
            addView(ThemeUi.goldRule(ctx, ThemeUi.SP2.toFloat(), ThemeUi.SP2.toFloat()))
            addView(ThemeUi.text(ctx, ThemeUi.BRAND_SLOGAN, ThemeUi.bodySp(ctx), ThemeUi.INK_SUB, false, 2, 1.3f).apply {
                gravity = Gravity.CENTER
                letterSpacing = 0.08f
            })
            addView(ThemeUi.text(ctx, "把视频、戏曲和文件放进授权的网盘目录，爸妈打开就能看。字大、声亮、不迷路。",
                ThemeUi.smallSp(ctx), ThemeUi.INK_SUB, false, 3, 1.35f).apply {
                gravity = Gravity.CENTER
                setPadding(0, ThemeUi.dp(ctx, ThemeUi.SP3), 0, 0)
            })
        })

        box.addView(ThemeUi.section(ctx, "给子女"))
        box.addView(ThemeUi.info(ctx, "传好新内容后，点下面按钮就能立刻提醒爸妈；云端也会定时查看授权目录，发现新文件自动提示。打开「咱家看」就能看到提醒，不用复杂设置。"))
        box.addView(ThemeUi.cta(ctx, "告诉爸妈有新内容", {
            val input = EditText(ctx).apply {
                hint = "写一句话，比如：这周的新戏曲传好了"
                setText("新内容传好了，打开就能看")
                textSize = ThemeUi.bodySp(ctx)
                setTextColor(ThemeUi.rgb(ThemeUi.INK))
                setHintTextColor(ThemeUi.rgb(ThemeUi.INK_MUTED))
                minHeight = ThemeUi.dp(ctx, 72f)
            }
            android.app.AlertDialog.Builder(ctx)
                .setTitle("给爸妈留句话")
                .setView(input)
                .setPositiveButton("发送提醒") { _: DialogInterface, _: Int ->
                    val note = input.text.toString().trim().ifBlank { "新内容传好了，打开就能看" }
                    ThemeUi.busyDialog(ctx, "正在通知爸妈…").let { dlg ->
                        Notice.pushAsync(note) { ok, msg ->
                            dlg.dismiss()
                            ThemeUi.message(ctx, msg, if (ok) "已发送" else "没送达")
                        }
                    }
                }
                .setNegativeButton("取消", null)
                .show()
        }))

        box.addView(ThemeUi.cta(ctx, "把某个内容直接发给爸妈", {
            val files = Catalog.load().filter {
                it.isPlayable || it.kind == FileKind.DOCUMENT || it.kind == FileKind.LEGACY_DOC
            }
            if (files.isEmpty()) {
                ThemeUi.message(ctx, "目录里还没有可选内容，先刷新一下网盘目录")
            } else {
                val chosen = files.take(60)
                android.app.AlertDialog.Builder(ctx)
                    .setTitle("选一个要发给爸妈的内容")
                    .setItems(chosen.map { it.name }.toTypedArray()) { _: DialogInterface, which: Int ->
                        val f = chosen[which]
                        val input = EditText(ctx).apply {
                            hint = "给爸妈留句话（可不填）"
                            textSize = ThemeUi.bodySp(ctx)
                            setTextColor(ThemeUi.rgb(ThemeUi.INK))
                            setHintTextColor(ThemeUi.rgb(ThemeUi.INK_MUTED))
                            minHeight = ThemeUi.dp(ctx, 72f)
                        }
                        android.app.AlertDialog.Builder(ctx)
                            .setTitle("发给爸妈：${f.name}")
                            .setView(input)
                            .setPositiveButton("发送直达提醒") { _: DialogInterface, _: Int ->
                                val note = input.text.toString().trim()
                                val cat = when {
                                    f.isVideo -> "video"
                                    f.isAudio -> "audio"
                                    else -> "doc"
                                }
                                val dlg = ThemeUi.busyDialog(ctx, "正在发给爸妈…")
                                Notice.pushAsync(note, cat, f.path) { ok, msg ->
                                    dlg.dismiss()
                                    ThemeUi.message(ctx, msg, if (ok) "已发送" else "没送达")
                                }
                            }
                            .setNegativeButton("取消", null)
                            .show()
                    }
                    .setNegativeButton("取消", null)
                    .show()
            }
        }, "爸妈点开提醒，直接播放或阅读"))

        box.addView(ThemeUi.section(ctx, "版本"))
        box.addView(ThemeUi.info(ctx, "版本 ${BuildConfig.VERSION_NAME} ｜ 仅支持授权目录内的内容"))
        box.addView(ThemeUi.card(ctx, "返回设置", "", "back", { nav.showSettings() }, ThemeUi.BRAND_SOFT))
        return ThemeUi.shell(ctx, nav, "settings", box)
    }
}
