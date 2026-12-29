package com.yyplayer.elder.ui

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.yyplayer.elder.R
import com.yyplayer.elder.data.Store

/**
 * 设计令牌（唯一真实来源）—— 咱家看 · 你存好，爸妈打开就看
 *
 * 视觉基准：Forest Green（Rich · Calm · Sophisticated）——
 * 五级绿阶 Sage / Moss / Forest / Pine / Emerald 铺陈沉静深墨绿底，
 * 香槟金细线与温润纸面点缀，衬线大标题 + 线性描边图标 + 克制留白。
 *
 * 适老化（GB/T 47523-2026）：
 * - 正文 ≥22sp，标签 ≥18sp，行距 ≥1.3
 * - 主文字对底色对比度 >7:1，辅助文字 >5:1，不用高亮纯白与高饱和块
 * - 焦点目标 ≥72dp，2px 香槟金细描边 + 轻微放大
 * - 全站矢量图标，无字符拼凑；无广告、无诱导按键
 */
object ThemeUi {
    // ---- 展示品牌（不改动百度开放平台应用名 BAIDU_APP_NAME，避免授权目录变化）----
    const val BRAND_NAME = "咱家看"
    const val BRAND_SLOGAN = "你存好，爸妈打开就看"

    // ---- Forest Green 五级绿阶 + 香槟金 + 温润纸面 ----
    const val SAGE = 0x9DB3A0          // 鼠尾草绿：浅灰绿辅助文字
    const val MOSS = 0x4E7053          // 苔绿：图标与次级强调
    const val FOREST = 0x2E4D38        // 森林绿：选中底与焦点底
    const val PINE = 0x1B3627          // 松绿：卡片顶部微渐变
    const val EMERALD = 0x0A1710       // 祖母绿：导航轨与卡片暗部
    const val CHAMPAGNE = 0xE8C9A0     // 香槟米金：主文字、焦点细描边、吊牌胶囊
    const val GOLD = 0xC29A66          // 暖金：细装饰线、品牌图标
    const val PAPER = 0xF4E8D4         // 温润米纸：阅读纸面，减眩光
    const val INK_ON_PAPER = 0x1B2A20  // 纸面深墨绿字

    // ---- 兼容别名与语义令牌（历史名统一指向 Forest Green 色板）----
    const val PAPAYA = CHAMPAGNE
    const val CREAM = CHAMPAGNE
    const val SPACE = 0x0C1B14         // 深墨绿：页面底色
    const val STEEL = MOSS
    const val STEEL_DEEP = FOREST
    const val SPACE_DEEP = EMERALD
    const val SPACE_LIFT = PINE
    const val STEEL_SOFT = SAGE
    const val LAVA = PINE
    const val BRICK = FOREST
    const val SLATE_BLUE = MOSS
    const val TEAL = FOREST
    const val TERRACOTTA = GOLD
    const val MUSTARD = CHAMPAGNE
    const val DUSTY_ROSE = 0xC4B5FD
    const val DEEP_PLUM = 0x2A2438

    const val BG = SPACE
    const val RAIL = EMERALD
    const val RAIL_LINE = 0x1E392A
    const val CARD = PINE
    const val CARD_DARK = EMERALD
    const val CARD_FOCUS = FOREST
    const val BRAND = GOLD
    const val BRAND_STRONG = CHAMPAGNE
    const val BRAND_DEEP = FOREST
    const val BRAND_SOFT = MOSS
    const val BRAND_TINT = 0x1E3A2A
    const val INK = CHAMPAGNE
    const val INK_SUB = SAGE
    const val INK_MUTED = MOSS
    const val BORDER = 0x264331
    const val FOCUS_BG = FOREST

    // ---- 兼容别名 ----
    const val CYAN = MOSS
    const val CYAN_DEEP = 0x1E392A
    const val CYAN_SOFT = CHAMPAGNE
    const val INK_2 = INK_SUB
    const val GOLD_DEEP = FOREST

    // ---- 间距（8 的倍数）/ 圆角 ----
    const val SP1 = 8
    const val SP2 = 16
    const val SP3 = 24
    const val SP4 = 32
    const val SP5 = 40
    const val R_TILE = 14
    const val R_CARD = 20
    const val R_DIALOG = 22

    var isTv: Boolean = false

    private val FONT_REGULAR: Typeface? = runCatching { Typeface.create("Noto Sans SC", Typeface.NORMAL) }.getOrNull()
    private val FONT_BOLD: Typeface? = runCatching { Typeface.create("Noto Sans SC", Typeface.BOLD) }.getOrNull()
    private val FONT_SERIF: Typeface? = runCatching { Typeface.create("Noto Serif SC", Typeface.BOLD) }
        .getOrNull() ?: Typeface.SERIF

    fun rgb(c: Int): Int = Color.rgb((c shr 16) and 255, (c shr 8) and 255, c and 255)

    /** 若传入 ARGB（高位非 0）则保留 alpha，否则按不透明 RGB 处理 */
    fun color(c: Int): Int = if ((c ushr 24) != 0) c else rgb(c)

    fun argb(a: Int, c: Int): Int = Color.argb(a, (c shr 16) and 255, (c shr 8) and 255, c and 255)

    fun dp(ctx: Context, value: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, ctx.resources.displayMetrics).toInt()

    fun dp(ctx: Context, value: Int): Int = dp(ctx, value.toFloat())

    /** 手机端系统状态栏高度；电视端恒为 0 */
    fun statusBarHeight(ctx: Context): Int {
        if (isTv) return 0
        val res = ctx.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (res > 0) ctx.resources.getDimensionPixelSize(res) else 0
    }

    /** 手机端系统导航栏/手势区高度；电视端恒为 0 */
    fun navBarHeight(ctx: Context): Int {
        if (isTv) return 0
        val res = ctx.resources.getIdentifier("navigation_bar_height", "dimen", "android")
        return if (res > 0) ctx.resources.getDimensionPixelSize(res) else 0
    }

    fun sp(ctx: Context, value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, ctx.resources.displayMetrics)

    /** 0=标准 1=大 2=特大；手机端按小屏收一档，仍 ≥18sp，电视端保持大屏字号 */
    fun bodySp(ctx: Context): Float = when (Store.fontLevel) {
        0 -> sp(ctx, if (isTv) 22f else 19f)
        2 -> sp(ctx, if (isTv) 32f else 27f)
        else -> sp(ctx, if (isTv) 26f else 23f)
    }

    /** 按端型取间距：电视用大留白，手机收紧防止小屏溢出 */
    fun pad(ctx: Context, tvDp: Number, phoneDp: Number): Int =
        dp(ctx, if (isTv) tvDp.toFloat() else phoneDp.toFloat())

    fun titleSp(ctx: Context): Float = bodySp(ctx) * 1.28f
    fun smallSp(ctx: Context): Float = bodySp(ctx) * 0.82f
    fun microSp(ctx: Context): Float = bodySp(ctx) * 0.72f

    fun typeface(bold: Boolean = false): Typeface? = if (bold) FONT_BOLD else FONT_REGULAR

    /** 衬线大标题：Forest Green 海报的从容质感，宽字距、香槟金 */
    fun displayText(
        ctx: Context, value: String, size: Float, color: Int = INK,
        letterSpacing: Float = 0.06f, maxLines: Int = 2
    ): TextView = TextView(ctx).apply {
        text = value
        setTextColor(rgb(color))
        setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
        typeface = FONT_SERIF
        this.letterSpacing = letterSpacing
        this.maxLines = maxLines
        ellipsize = android.text.TextUtils.TruncateAt.END
        setLineSpacing(0f, 1.2f)
    }

    /** 海报中的金色细线 + 中心圆点装饰，克制无描边 */
    fun goldRule(ctx: Context, marginTopDp: Float = 12f, marginBottomDp: Float = 12f): View =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(ctx, marginTopDp), 0, dp(ctx, marginBottomDp))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            addView(View(ctx).apply {
                setBackgroundColor(argb(0x70, GOLD))
                layoutParams = LinearLayout.LayoutParams(0, dp(ctx, 1f), 1f)
            })
            addView(View(ctx).apply {
                setBackgroundColor(rgb(GOLD))
                layoutParams = LinearLayout.LayoutParams(dp(ctx, 5), dp(ctx, 5)).apply {
                    leftMargin = dp(ctx, 12f)
                    rightMargin = dp(ctx, 12f)
                }
            })
            addView(View(ctx).apply {
                setBackgroundColor(argb(0x70, GOLD))
                layoutParams = LinearLayout.LayoutParams(0, dp(ctx, 1f), 1f)
            })
        }

    /** 纯净深墨绿底：顶部微亮、底部沉静，无磨砂纹理 */
    fun frostBg(ctx: Context): Drawable = GradientDrawable(
        GradientDrawable.Orientation.TOP_BOTTOM,
        intArrayOf(rgb(0x0E2017), rgb(BG))
    )

    /** 丝绒质感卡片：松绿→祖母绿微渐变，无描边；聚焦时森林绿实底提亮 */
    fun cardGradient(ctx: Context, focused: Boolean = false): GradientDrawable =
        GradientDrawable().apply {
            orientation = GradientDrawable.Orientation.TOP_BOTTOM
            colors = if (focused) intArrayOf(rgb(0x3A5E45), rgb(0x24402F))
            else intArrayOf(rgb(0x1E3B2B), rgb(0x102219))
        }

    /** 关闭裁剪，避免焦点放大时按钮左右两端被父容器切掉；
     * 竖向 ScrollView 必须保留裁剪，否则滚动内容会溢出到顶栏/底栏之外 */
    fun noClip(v: View): View {
        if (v is ViewGroup) {
            v.clipChildren = v !is android.widget.ScrollView
            v.clipToPadding = false
            for (i in 0 until v.childCount) noClip(v.getChildAt(i))
        }
        return v
    }

    // ---- 图标 ----
    private val iconRes = mapOf(
        "home" to R.drawable.ic_home, "video" to R.drawable.ic_video, "audio" to R.drawable.ic_audio,
        "doc" to R.drawable.ic_doc, "settings" to R.drawable.ic_settings, "all" to R.drawable.ic_all,
        "folder" to R.drawable.ic_folder, "play" to R.drawable.ic_play, "pause" to R.drawable.ic_pause,
        "replay" to R.drawable.ic_replay, "forward" to R.drawable.ic_forward,
        "back" to R.drawable.ic_back, "chevron" to R.drawable.ic_chevron, "check" to R.drawable.ic_check,
        "refresh" to R.drawable.ic_refresh, "text" to R.drawable.ic_text, "open" to R.drawable.ic_open,
        "link" to R.drawable.ic_link, "close" to R.drawable.ic_close, "tv" to R.drawable.ic_tv,
        "logout" to R.drawable.ic_logout, "cloud" to R.drawable.ic_cloud,
        "brand" to R.drawable.ic_brand, "bell" to R.drawable.ic_bell, "send" to R.drawable.ic_send
    )

    /** 品牌图形徽标：K 字变体 / 树形，木瓜奶白 + 钢蓝双色，不放文字 */
    fun brandMark(ctx: Context, sizeDp: Int): ImageView = ImageView(ctx).apply {
        val d: Drawable = ctx.resources.getDrawable(R.drawable.ic_brand, ctx.theme).mutate()
        setImageDrawable(d)
        layoutParams = LinearLayout.LayoutParams(dp(ctx, sizeDp), dp(ctx, sizeDp))
        scaleType = ImageView.ScaleType.FIT_CENTER
        contentDescription = "咱家看"
    }

    fun icon(ctx: Context, name: String, sizeDp: Int, color: Int = BRAND): ImageView =
        ImageView(ctx).apply {
            val res = iconRes[name] ?: R.drawable.ic_folder
            val d: Drawable = ctx.resources.getDrawable(res, ctx.theme).mutate()
            d.colorFilter = PorterDuffColorFilter(rgb(color), PorterDuff.Mode.SRC_IN)
            setImageDrawable(d)
            layoutParams = LinearLayout.LayoutParams(dp(ctx, sizeDp), dp(ctx, sizeDp))
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = ""
        }

    fun tint(view: ImageView, color: Int) {
        view.drawable?.mutate()?.colorFilter = PorterDuffColorFilter(rgb(color), PorterDuff.Mode.SRC_IN)
    }

    // ---- 形状与焦点（全站无高亮描边，靠实底明暗与柔和投影表达层次）----
    fun roundRect(ctx: Context, fill: Int, stroke: Int = 0, strokeDp: Float = 0f, radiusDp: Int = R_CARD): GradientDrawable =
        GradientDrawable().apply {
            setColor(color(fill))
            cornerRadius = dp(ctx, radiusDp.toFloat()).toFloat()
        }

    /** 丝绒卡片：无描边，聚焦时森林绿提亮实底 */
    fun frostedCard(ctx: Context, fill: Int = CARD, focused: Boolean = false, radiusDp: Int = R_CARD): GradientDrawable =
        cardGradient(ctx, focused).apply { cornerRadius = dp(ctx, radiusDp.toFloat()).toFloat() }

    fun cardDrawable(ctx: Context, radiusDp: Int = R_CARD, neonOutline: Boolean = false): StateListDrawable {
        val normal = frostedCard(ctx, if (neonOutline) BRAND_TINT else CARD, false, radiusDp)
        val focused = frostedCard(ctx, CARD_FOCUS, true, radiusDp)
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), focused)
            addState(intArrayOf(android.R.attr.state_pressed), focused)
            addState(intArrayOf(), normal)
        }
    }

    /** 统一的 TV 焦点反馈：实底提亮 + 轻微放大 + 柔和投影，无描边 */
    fun applyFocusEffect(view: View, scaleTo: Float = 1.025f) {
        view.isFocusable = true
        view.isClickable = true
        view.setOnFocusChangeListener { v, hasFocus ->
            v.animate().scaleX(if (hasFocus) scaleTo else 1f)
                .scaleY(if (hasFocus) scaleTo else 1f).setDuration(160).start()
            v.elevation = if (hasFocus) 6f else 0f
        }
    }

    fun enableFocus(view: View) {
        view.background = cardDrawable(view.context)
        applyFocusEffect(view)
    }

    /** 触屏点击后设备处于 touch mode，普通 requestFocus() 会失败；
     * 仅在请求焦点的瞬间允许 touch mode 聚焦，随即恢复，保证触屏单击仍一次生效。 */
    fun focus(v: View): Boolean {
        val prev = v.isFocusableInTouchMode
        v.isFocusableInTouchMode = true
        val ok = v.requestFocus()
        v.isFocusableInTouchMode = prev
        return ok
    }

    // ---- 排版组件 ----
    fun text(
        ctx: Context, value: String, size: Float, color: Int = INK,
        bold: Boolean = false, maxLines: Int = 2, lineSpacing: Float = 1.3f
    ): TextView = TextView(ctx).apply {
        text = value
        setTextColor(ThemeUi.color(color))
        setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
        typeface = typeface(bold)
        this.maxLines = maxLines
        ellipsize = android.text.TextUtils.TruncateAt.END
        setLineSpacing(0f, lineSpacing)
    }

    /** 衬线页头 + 金色细线：安静从容，不重复展示品牌名与 slogan */
    fun header(ctx: Context, title: String, subtitle: String = ""): View = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(pad(ctx, SP4, SP2), pad(ctx, SP4, SP2), pad(ctx, SP4, SP2), dp(ctx, SP2))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        addView(displayText(ctx, title, titleSp(ctx) * 1.18f, INK, 0.06f, 1))
        addView(goldRule(ctx, 10f, 10f))
        if (subtitle.isNotBlank()) {
            addView(text(ctx, subtitle, smallSp(ctx), INK_SUB, false, 2, 1.3f))
        }
    }

    /** 兼容旧调用：hero 现在渲染为克制的磨砂信息横幅 */
    fun hero(ctx: Context, wordmark: String, subtitle: String, meta: String): View {
        val wrap = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = frostedCard(ctx, BRAND_TINT, false, R_CARD)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(ctx, SP2) }
        }
        wrap.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(ctx, SP3), dp(ctx, SP3), dp(ctx, SP3), dp(ctx, SP2))
            addView(icon(ctx, "cloud", 36, BRAND).apply {
                layoutParams = LinearLayout.LayoutParams(dp(ctx, 36), dp(ctx, 36)).apply {
                    rightMargin = dp(ctx, SP2)
                }
            })
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                addView(text(ctx, wordmark, titleSp(ctx) * 1.1f, BRAND, true, 1))
                addView(text(ctx, subtitle, bodySp(ctx), INK, false, 1).apply {
                    setPadding(0, dp(ctx, 4), 0, 0)
                })
            })
        })
        if (meta.isNotBlank()) {
            wrap.addView(text(ctx, meta, smallSp(ctx), INK_SUB, false, 2).apply {
                setPadding(dp(ctx, SP3), 0, dp(ctx, SP3), dp(ctx, SP3))
            })
        }
        return wrap
    }

    /** 主行动条：森林绿→松绿丝绒实底 + 香槟金字，聚焦时苔绿提亮，无描边 */
    fun cta(ctx: Context, label: String, onClick: () -> Unit, subtitle: String = ""): View {
        val fill = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(rgb(FOREST), rgb(PINE))).apply { cornerRadius = dp(ctx, R_CARD.toFloat()).toFloat() }
        val focused = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(rgb(0x3E674B), rgb(FOREST))).apply {
            cornerRadius = dp(ctx, R_CARD.toFloat()).toFloat()
        }
        val bg = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), focused)
            addState(intArrayOf(android.R.attr.state_pressed), focused)
            addState(intArrayOf(), fill)
        }
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(pad(ctx, SP3, SP2), pad(ctx, SP2, SP1), pad(ctx, SP3, SP2), pad(ctx, SP2, SP1))
            minimumHeight = dp(ctx, if (isTv) 88f else 72f)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(ctx, SP2) }
            background = bg
            applyFocusEffect(this, 1.02f)
            contentDescription = label
            setOnClickListener { onClick() }
            addView(icon(ctx, "play", 28, CREAM).apply {
                layoutParams = LinearLayout.LayoutParams(dp(ctx, 28), dp(ctx, 28)).apply {
                    rightMargin = dp(ctx, SP2)
                }
            })
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                addView(text(ctx, label, bodySp(ctx), INK, true, 1))
                if (subtitle.isNotBlank()) {
                    addView(text(ctx, subtitle, smallSp(ctx), argb(0xD0, PAPAYA), false, 1).apply {
                        setPadding(0, dp(ctx, 2), 0, 0)
                    })
                }
            })
        }
    }

    /** 首页新内容提醒条：柔和、不打断，有「去看」和「知道了」两个大按钮 */
    fun noticeBanner(
        ctx: Context, title: String, note: String,
        onOpen: () -> Unit, onDismiss: () -> Unit
    ): View = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(ctx, SP2), dp(ctx, SP2), dp(ctx, SP2), dp(ctx, SP2))
        background = frostedCard(ctx, BRAND_TINT, true, R_CARD)
        clipChildren = false
        clipToPadding = false
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(ctx, SP2) }
        addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(icon(ctx, "bell", 28, CREAM).apply {
                layoutParams = LinearLayout.LayoutParams(dp(ctx, 28), dp(ctx, 28)).apply {
                    rightMargin = dp(ctx, SP1)
                }
            })
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                addView(text(ctx, title, bodySp(ctx), INK, true, 1))
                if (note.isNotBlank()) {
                    addView(text(ctx, note, smallSp(ctx), INK_SUB, false, 2, 1.25f).apply {
                        setPadding(0, dp(ctx, 2), 0, 0)
                    })
                }
            })
        })
        addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(ctx, SP1) }
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                setPadding(dp(ctx, SP2), dp(ctx, SP1), dp(ctx, SP2), dp(ctx, SP1))
                minimumHeight = dp(ctx, 64f)
                background = roundRect(ctx, FOREST, radiusDp = R_TILE)
                applyFocusEffect(this, 1.02f)
                addView(icon(ctx, "open", 22, CREAM).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(ctx, 22), dp(ctx, 22)).apply { rightMargin = dp(ctx, SP1) }
                })
                addView(text(ctx, "去看看", smallSp(ctx), INK, true, 1))
                setOnClickListener { onOpen() }
                contentDescription = "去看看"
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { rightMargin = dp(ctx, SP1) }
            })
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                setPadding(dp(ctx, SP2), dp(ctx, SP1), dp(ctx, SP2), dp(ctx, SP1))
                minimumHeight = dp(ctx, 64f)
                background = roundRect(ctx, EMERALD, radiusDp = R_TILE)
                applyFocusEffect(this, 1.02f)
                addView(text(ctx, "知道了", smallSp(ctx), INK_SUB, false, 1))
                setOnClickListener { onDismiss() }
                contentDescription = "知道了"
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
        })
    }

    fun section(ctx: Context, title: String, hint: String = ""): View = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.BOTTOM
        setPadding(0, dp(ctx, SP3), 0, dp(ctx, SP1))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        addView(displayText(ctx, title, titleSp(ctx) * 1.05f, INK, 0.04f, 1).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        if (hint.isNotBlank()) {
            addView(text(ctx, hint, smallSp(ctx), INK_MUTED, false, 1))
        }
    }

    fun info(ctx: Context, value: String): TextView = text(ctx, value, smallSp(ctx), INK_SUB, false, 3, 1.35f).apply {
        setPadding(dp(ctx, SP1), dp(ctx, SP1), dp(ctx, SP1), dp(ctx, SP1))
        contentDescription = value
    }

    fun button(
        ctx: Context, label: String, onClick: (View) -> Unit,
        minHeightDp: Float = 72f, accent: Boolean = false
    ): TextView = TextView(ctx).apply {
        this.text = label
        gravity = Gravity.CENTER_VERTICAL or Gravity.START
        setTextColor(rgb(if (accent) CREAM else INK))
        setTextSize(TypedValue.COMPLEX_UNIT_PX, smallSp(ctx))
        typeface = typeface(accent)
        setPadding(dp(ctx, SP3), dp(ctx, SP2), dp(ctx, SP3), dp(ctx, SP2))
        minimumHeight = dp(ctx, minHeightDp)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(ctx, SP1) }
        applyFocusEffect(this)
        background = cardDrawable(ctx, R_TILE, accent)
        setOnClickListener(onClick)
        contentDescription = label
    }

    /** 列表卡片：圆形矢量图标徽章 + 标题/副标题 + 右侧 chevron */
    fun card(
        ctx: Context, title: String, subtitle: String, badge: String,
        onClick: () -> Unit, badgeColor: Int = BRAND, tall: Boolean = false
    ): View {
        val iconName = when (badge) {
            "▶" -> "play"; "♫" -> "audio"; "▣" -> "folder"
            "A+" -> "text"; "设" -> "settings"; "✓" -> "check"
            "↻" -> "refresh"; "↗" -> "open"; "←" -> "back"
            "⚙" -> "settings"; "↖" -> "open"
            in iconRes -> badge
            else -> "folder"
        }
        val badgeBgColor = EMERALD
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(ctx, SP2), dp(ctx, SP2), dp(ctx, SP2), dp(ctx, SP2))
            minimumHeight = dp(ctx, if (tall) 108f else 92f)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(ctx, SP1) }
            background = cardDrawable(ctx, R_CARD)
            applyFocusEffect(this, 1.02f)
            contentDescription = "$title，$subtitle"
            setOnClickListener { onClick() }
        }
        row.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = roundRect(ctx, badgeBgColor, argb(0x30, badgeColor), 1f, 12)
            layoutParams = LinearLayout.LayoutParams(dp(ctx, 60), dp(ctx, 60)).apply {
                rightMargin = dp(ctx, SP2)
            }
            addView(icon(ctx, iconName, 26, badgeColor))
        })
        row.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(text(ctx, title, bodySp(ctx), INK, true, 2, 1.25f))
            if (subtitle.isNotBlank()) {
                addView(text(ctx, subtitle, smallSp(ctx), INK_SUB, false, 2, 1.25f).apply {
                    setPadding(0, dp(ctx, 3), 0, 0)
                })
            }
        })
        row.addView(icon(ctx, "chevron", 24, INK_MUTED).apply {
            layoutParams = LinearLayout.LayoutParams(dp(ctx, 24), dp(ctx, 24)).apply {
                leftMargin = dp(ctx, SP1)
            }
        })
        return row
    }

    private fun pillSubtle(key: String): Boolean = key == "asc" || key == "desc"

    /** 维度选中为香槟金吊牌，方向选中为森林绿实底，均无描边 */
    private fun pillDrawable(ctx: Context, on: Boolean, subtle: Boolean): StateListDrawable = StateListDrawable().apply {
        val onFill = if (subtle) 0x3E674B else CHAMPAGNE
        val focusFill = if (subtle) 0x4E7053 else CHAMPAGNE
        addState(intArrayOf(android.R.attr.state_focused), roundRect(ctx, if (on) focusFill else 0x3E674B, radiusDp = 999))
        addState(intArrayOf(), roundRect(ctx, if (on) onFill else EMERALD, radiusDp = 999))
    }

    /** 一组胶囊选项（不包裹 HorizontalScrollView，可与其它组拼在同一行） */
    fun pillGroup(ctx: Context, items: List<Pair<String, String>>, activeKey: String, onSelect: (String) -> Unit): LinearLayout =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
            items.forEach { (key, label) ->
                val on = key == activeKey
                val subtle = pillSubtle(key)
                addView(TextView(ctx).apply {
                    tag = "pill:$key"
                    this.text = label
                    gravity = Gravity.CENTER
                    setTextColor(rgb(if (!on) INK_SUB else if (subtle) CHAMPAGNE else INK_ON_PAPER))
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, smallSp(ctx))
                    typeface = typeface(on)
                    setPadding(pad(ctx, SP3, SP2), dp(ctx, SP1), pad(ctx, SP3, SP2), dp(ctx, SP1))
                    minimumHeight = dp(ctx, 64f)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { rightMargin = pad(ctx, SP1, 6) }
                    background = pillDrawable(ctx, on, subtle)
                    isFocusable = true
                    isClickable = true
                    setOnClickListener { onSelect(key) }
                    contentDescription = label
                })
            }
        }

    /** 原地更新胶囊选中态，不重建视图、不丢焦点 */
    fun setActivePill(group: View, activeKey: String) {
        if (group !is LinearLayout) return
        val ctx = group.context
        for (i in 0 until group.childCount) {
            val v = group.getChildAt(i) as? TextView ?: continue
            val key = (v.tag as? String)?.removePrefix("pill:") ?: continue
            val on = key == activeKey
            val subtle = pillSubtle(key)
            v.setTextColor(rgb(if (!on) INK_SUB else if (subtle) CHAMPAGNE else INK_ON_PAPER))
            v.typeface = typeface(on)
            v.background = pillDrawable(ctx, on, subtle)
        }
    }

    /** 内容直达卡：日期胶囊 + 期名 + 一键「看视频 / 听音频」按钮，不必翻目录 */
    fun sessionCard(
        ctx: Context, dateLabel: String, title: String, subtitle: String,
        actions: List<Pair<String, () -> Unit>>, highlight: Boolean = false
    ): View = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        clipChildren = false
        clipToPadding = false
        setPadding(dp(ctx, SP2), dp(ctx, SP2), dp(ctx, SP2), dp(ctx, SP2))
        background = frostedCard(ctx, if (highlight) BRAND_TINT else CARD, false, R_CARD)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(ctx, SP2) }
        addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            if (dateLabel.isNotBlank()) {
                addView(TextView(ctx).apply {
                    text = dateLabel
                    gravity = Gravity.CENTER
                    setTextColor(rgb(INK_ON_PAPER))
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, microSp(ctx))
                    typeface = typeface(true)
                    setPadding(dp(ctx, SP1), dp(ctx, 4), dp(ctx, SP1), dp(ctx, 4))
                    background = roundRect(ctx, CHAMPAGNE, radiusDp = 999)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { rightMargin = dp(ctx, SP1) }
                })
            }
            addView(text(ctx, title, bodySp(ctx), INK, true, 1).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
        })
        if (subtitle.isNotBlank()) {
            addView(text(ctx, subtitle, microSp(ctx), INK_MUTED, false, 1).apply {
                setPadding(0, dp(ctx, 4), 0, 0)
            })
        }
        if (actions.isNotEmpty()) {
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                clipChildren = false
                clipToPadding = false
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(ctx, SP1) }
                actions.forEachIndexed { idx, (label, onClick) ->
                    val bg = StateListDrawable().apply {
                        addState(intArrayOf(android.R.attr.state_focused), roundRect(ctx, 0x3E674B, radiusDp = R_TILE))
                        addState(intArrayOf(android.R.attr.state_pressed), roundRect(ctx, 0x3E674B, radiusDp = R_TILE))
                        addState(intArrayOf(), roundRect(ctx, PINE, radiusDp = R_TILE))
                    }
                    addView(LinearLayout(ctx).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER
                        minimumHeight = dp(ctx, 76f)
                        clipChildren = false
                        clipToPadding = false
                        setPadding(dp(ctx, SP2), dp(ctx, SP1), dp(ctx, SP2), dp(ctx, SP1))
                        this.background = bg
                        applyFocusEffect(this, 1.02f)
                        val ic = when {
                            label.contains("视频") -> "video"
                            label.contains("音频") || label.contains("听") -> "audio"
                            else -> "text"
                        }
                        addView(icon(ctx, ic, 24, CREAM).apply {
                            layoutParams = LinearLayout.LayoutParams(dp(ctx, 24), dp(ctx, 24)).apply {
                                rightMargin = dp(ctx, SP1)
                            }
                        })
                        addView(text(ctx, label, smallSp(ctx), INK, true, 1))
                        setOnClickListener { onClick() }
                        contentDescription = "$title，$label"
                        if (highlight && idx == 0) tag = "primary_focus"
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                            if (idx > 0) leftMargin = dp(ctx, SP1)
                        }
                    })
                }
            })
        }
    }

    fun chipBar(ctx: Context, items: List<Pair<String, String>>, activeKey: String, onSelect: (String) -> Unit): View =
        HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false
            clipChildren = false
            clipToPadding = false
            setPadding(dp(ctx, 4f), dp(ctx, 4f), dp(ctx, 4f), dp(ctx, 4f))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(ctx, SP1) }
            addView(pillGroup(ctx, items, activeKey, onSelect))
        }

    /** TV 左侧导航轨（148dp，图标 + 标签）/ 手机顶部横向导航 */
    fun shell(ctx: Context, nav: Navigator, active: String, content: View): View {
        val items = listOf(
            Triple("home", "首页", "home"),
            Triple("video", "视频", "video"),
            Triple("audio", "听书", "audio"),
            Triple("doc", "文件", "doc"),
            Triple("settings", "设置", "settings")
        )
        val select: (String) -> Unit = { key ->
            when (key) {
                "home" -> nav.showHome()
                "video" -> nav.showFeed("video")
                "audio" -> nav.showFeed("audio")
                "doc" -> nav.showFeed("doc")
                "settings" -> nav.showSettings()
            }
        }

        if (isTv) {
            val root = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                background = frostBg(ctx)
                clipChildren = false
                clipToPadding = false
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
            val rail = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(rgb(RAIL))
                setPadding(dp(ctx, SP2), dp(ctx, SP2), dp(ctx, SP2), dp(ctx, SP1))
                clipChildren = false
                clipToPadding = false
                layoutParams = LinearLayout.LayoutParams(dp(ctx, 148), LinearLayout.LayoutParams.MATCH_PARENT)
            }
            // 左上角仅放图形徽标，不写应用名
            rail.addView(LinearLayout(ctx).apply {
                gravity = Gravity.CENTER
                background = roundRect(ctx, EMERALD, radiusDp = R_CARD)
                layoutParams = LinearLayout.LayoutParams(dp(ctx, 64), dp(ctx, 64)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    bottomMargin = dp(ctx, SP3)
                }
                addView(brandMark(ctx, 44))
            })
            items.forEach { (key, label, ic) ->
                val isActive = key == active
                val bg = StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_focused), roundRect(ctx, if (isActive) CHAMPAGNE else 0x3E674B, radiusDp = R_TILE))
                    addState(intArrayOf(), roundRect(ctx, if (isActive) CHAMPAGNE else EMERALD, radiusDp = R_TILE))
                }
                rail.addView(LinearLayout(ctx).apply {
                    tag = "rail:$key"
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(ctx, SP2), dp(ctx, 6), dp(ctx, SP2), dp(ctx, 6))
                    minimumHeight = dp(ctx, 60f)
                    clipChildren = false
                    clipToPadding = false
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(ctx, 8) }
                    this.background = bg
                    applyFocusEffect(this, 1.025f)
                    setOnClickListener { if (!isActive) select(key) }
                    contentDescription = label
                    addView(icon(ctx, ic, 24, if (isActive) INK_ON_PAPER else CHAMPAGNE).apply {
                        tag = "rail_icon"
                        layoutParams = LinearLayout.LayoutParams(dp(ctx, 24), dp(ctx, 24)).apply {
                            rightMargin = dp(ctx, SP1)
                        }
                    })
                    addView(TextView(ctx).apply {
                        tag = "rail_label"
                        text = label
                        setTextSize(TypedValue.COMPLEX_UNIT_PX, smallSp(ctx))
                        typeface = typeface(isActive)
                        maxLines = 1
                        if (isActive) {
                            setTextColor(rgb(INK_ON_PAPER))
                        } else {
                            setTextColor(android.content.res.ColorStateList(
                                arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()),
                                intArrayOf(rgb(CHAMPAGNE), rgb(INK_SUB))
                            ))
                        }
                    })
                })
            }
            rail.tag = "rail_group"
            root.addView(rail)
            root.addView(View(ctx).apply {
                setBackgroundColor(argb(0x60, GOLD))
                layoutParams = LinearLayout.LayoutParams(1, LinearLayout.LayoutParams.MATCH_PARENT)
            })
            root.addView(LinearLayout(ctx).apply {
                tag = "main_content"
                orientation = LinearLayout.VERTICAL
                clipChildren = false
                clipToPadding = false
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                addView(android.widget.ScrollView(ctx).apply {
                    isFocusable = false
                    clipChildren = false
                    clipToPadding = false
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    addView(content)
                })
            })
            return noClip(root)
        } else {
            // 手机端（儿女操作）：顶部细徽标栏 + 中部内容 + 底部五等分触屏导航
            val root = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                background = frostBg(ctx)
                clipChildren = false
                clipToPadding = false
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
            val statusH = statusBarHeight(ctx)
            val navH = navBarHeight(ctx)

            root.addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundColor(rgb(RAIL))
                setPadding(dp(ctx, SP2), statusH + dp(ctx, SP1), dp(ctx, SP2), dp(ctx, SP1))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                )
                // 首页左上角仅放图形徽标，不写应用名
                addView(brandMark(ctx, 32))
                addView(View(ctx).apply {
                    setBackgroundColor(argb(0x70, GOLD))
                    layoutParams = LinearLayout.LayoutParams(0, 1, 1f).apply { leftMargin = dp(ctx, SP2) }
                })
            })
            root.addView(View(ctx).apply {
                setBackgroundColor(argb(0x60, GOLD))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 1
                )
            })

            // 内容区统一包一层竖向 ScrollView，触屏上下滑动可浏览整页（各页自身不再嵌套）
            root.addView(FrameLayout(ctx).apply {
                tag = "main_content"
                clipChildren = false
                clipToPadding = false
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
                )
                addView(android.widget.ScrollView(ctx).apply {
                    isFocusable = false
                    isFillViewport = true
                    isVerticalScrollBarEnabled = false
                    clipChildren = false
                    clipToPadding = false
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    addView(content)
                })
            })

            root.addView(View(ctx).apply {
                setBackgroundColor(argb(0x60, GOLD))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 1
                )
            })
            val bar = LinearLayout(ctx).apply {
                tag = "rail_group"
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                setBackgroundColor(rgb(RAIL))
                setPadding(dp(ctx, 4f), dp(ctx, SP1), dp(ctx, 4f), navH + dp(ctx, SP1))
                clipChildren = false
                clipToPadding = false
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
            items.forEach { (key, label, ic) ->
                val isActive = key == active
                val item = LinearLayout(ctx).apply {
                    tag = "rail:$key"
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(dp(ctx, 2f), dp(ctx, SP1), dp(ctx, 2f), dp(ctx, SP1))
                    minimumHeight = dp(ctx, 64f)
                    clipChildren = false
                    background = roundRect(ctx, if (isActive) CHAMPAGNE else EMERALD, radiusDp = R_TILE)
                    setOnClickListener { if (!isActive) select(key) }
                    contentDescription = label
                    addView(icon(ctx, ic, 22, if (isActive) INK_ON_PAPER else CHAMPAGNE).apply {
                        tag = "rail_icon"
                        layoutParams = LinearLayout.LayoutParams(dp(ctx, 22), dp(ctx, 22)).apply {
                            bottomMargin = dp(ctx, 4f)
                        }
                    })
                    addView(TextView(ctx).apply {
                        tag = "rail_label"
                        text = label
                        gravity = Gravity.CENTER
                        setTextSize(TypedValue.COMPLEX_UNIT_PX, microSp(ctx))
                        typeface = typeface(isActive)
                        maxLines = 1
                        if (isActive) setTextColor(rgb(INK_ON_PAPER))
                        else setTextColor(rgb(INK_SUB))
                    })
                }
                bar.addView(item, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { rightMargin = dp(ctx, 2f) })
            }
            root.addView(bar)
            return noClip(root)
        }
    }

    /** 原地更新左侧导航高亮，不重建 shell（切换分类时保持页面不闪） */
    fun setActiveRail(root: View, active: String) {
        val group = root.findViewWithTag<View>("rail_group") as? LinearLayout ?: return
        val ctx = group.context
        for (i in 0 until group.childCount) {
            val item = group.getChildAt(i)
            val key = (item.tag as? String)?.removePrefix("rail:") ?: continue
            val on = key == active
            item.background = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), roundRect(ctx, if (on) CHAMPAGNE else 0x3E674B, radiusDp = R_TILE))
                addState(intArrayOf(), roundRect(ctx, if (on) CHAMPAGNE else EMERALD, radiusDp = R_TILE))
            }
            (item.findViewWithTag<View>("rail_icon") as? ImageView)?.let { tint(it, if (on) INK_ON_PAPER else CHAMPAGNE) }
            (item.findViewWithTag<View>("rail_label") as? TextView)?.let {
                if (on) it.setTextColor(rgb(INK_ON_PAPER))
                else it.setTextColor(android.content.res.ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()),
                    intArrayOf(rgb(CHAMPAGNE), rgb(INK_SUB))
                ))
                it.typeface = typeface(on)
            }
        }
    }

    fun pageContent(ctx: Context): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(pad(ctx, SP4, SP2), pad(ctx, SP2, SP1), pad(ctx, SP4, SP2), pad(ctx, SP5, SP2))
        clipChildren = false
        clipToPadding = false
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    // ---- 自定义适老化对话框（修复 AlertDialog.show() 后 setButton 无效导致无按钮） ----
    private fun dialogShell(ctx: Context, titleText: String, message: String?, extra: View?): LinearLayout =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad(ctx, SP3, SP2), pad(ctx, SP3, SP2), pad(ctx, SP3, SP2), dp(ctx, SP2))
            background = frostedCard(ctx, CARD, false, R_DIALOG)
            clipChildren = false
            clipToPadding = false
            addView(displayText(ctx, titleText, titleSp(ctx) * 1.08f, INK, 0.04f, 2).apply {
                setPadding(0, 0, 0, dp(ctx, SP2))
            })
            addView(goldRule(ctx, 0f, 12f))
            if (!message.isNullOrBlank()) {
                addView(text(ctx, message, bodySp(ctx), INK_SUB, false, 4, 1.35f).apply {
                    setPadding(0, 0, 0, dp(ctx, SP3))
                })
            }
            if (extra != null) addView(extra)
        }

    private fun dialogButton(ctx: Context, label: String, icon: String, primary: Boolean, onClick: (AlertDialog) -> Unit): View {
        val bg = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), roundRect(ctx, if (primary) CHAMPAGNE else 0x3E674B, radiusDp = R_TILE))
            addState(intArrayOf(android.R.attr.state_pressed), roundRect(ctx, if (primary) CHAMPAGNE else 0x3E674B, radiusDp = R_TILE))
            addState(intArrayOf(), roundRect(ctx, if (primary) CHAMPAGNE else PINE, radiusDp = R_TILE))
        }
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(pad(ctx, SP3, SP2), pad(ctx, SP2, SP1), pad(ctx, SP3, SP2), pad(ctx, SP2, SP1))
            minimumHeight = dp(ctx, if (isTv) 76f else 64f)
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(ctx, SP1) }
            this.background = bg
            applyFocusEffect(this, 1.02f)
            addView(icon(ctx, icon, 26, if (primary) INK_ON_PAPER else CHAMPAGNE).apply {
                layoutParams = LinearLayout.LayoutParams(dp(ctx, 26), dp(ctx, 26)).apply { rightMargin = dp(ctx, SP2) }
            })
            addView(text(ctx, label, bodySp(ctx), if (primary) INK_ON_PAPER else INK, true, 1))
            setOnClickListener { onClick(lastDialog ?: return@setOnClickListener) }
            contentDescription = label
        }
    }

    private var lastDialog: AlertDialog? = null

    private fun showCustomDialog(ctx: Context, content: View, cancelable: Boolean = true): AlertDialog {
        val dialog = AlertDialog.Builder(ctx)
            .setView(content)
            .setCancelable(cancelable)
            .create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.setOnDismissListener { if (lastDialog === dialog) lastDialog = null }
        lastDialog = dialog
        dialog.show()
        // 对话框 showing 后再次确保焦点落在第一个按钮
        content.post {
            val first = (content as? ViewGroup)?.let { firstFocusable(it) }
            if (first != null) focus(first)
        }
        return dialog
    }

    fun firstFocusable(v: View): View? {
        if (v.visibility != View.VISIBLE) return null
        if (v.isFocusable && v !is android.widget.ScrollView &&
            v !is android.widget.HorizontalScrollView) return v
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) firstFocusable(v.getChildAt(i))?.let { return it }
        }
        return null
    }

    fun message(ctx: Context, msg: String, titleText: String = "提示") {
        val box = dialogShell(ctx, titleText, msg, null)
        val dialog = showCustomDialog(ctx, box)
        box.addView(dialogButton(ctx, "知道了", "check", true) { it.dismiss() })
        box.post { firstFocusable(box)?.let { focus(it) } }
    }

    fun confirm(ctx: Context, msg: String, positiveText: String, onOk: () -> Unit) {
        val box = dialogShell(ctx, "请确认", msg, null)
        val dialog = showCustomDialog(ctx, box)
        box.addView(dialogButton(ctx, "继续", "play", true) { it.dismiss() })
        box.addView(dialogButton(ctx, positiveText, "logout", false) { it.dismiss(); onOk() })
        box.post { firstFocusable(box)?.let { focus(it) } }
    }

    fun busyDialog(ctx: Context, label: String): AlertDialog {
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(ctx, SP4), dp(ctx, SP4), dp(ctx, SP4), dp(ctx, SP4))
            background = frostedCard(ctx, CARD, false, R_DIALOG)
            addView(icon(ctx, "cloud", 44, BRAND).apply {
                layoutParams = LinearLayout.LayoutParams(dp(ctx, 44), dp(ctx, 44)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    bottomMargin = dp(ctx, SP2)
                }
            })
            addView(text(ctx, label, bodySp(ctx), INK, false, 2, 1.35f).apply { gravity = Gravity.CENTER })
        }
        return showCustomDialog(ctx, box, false)
    }
}
