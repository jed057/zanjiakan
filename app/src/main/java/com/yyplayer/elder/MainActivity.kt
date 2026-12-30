package com.yyplayer.elder

import android.app.Activity
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.yyplayer.elder.data.BaiduFile
import com.yyplayer.elder.data.Catalog
import com.yyplayer.elder.data.FileKind
import com.yyplayer.elder.data.Notice
import com.yyplayer.elder.data.Store
import com.yyplayer.elder.data.friendlyMessage
import com.yyplayer.elder.doc.DocumentView
import com.yyplayer.elder.oauth.OAuth
import com.yyplayer.elder.oauth.OAuthWebViewActivity
import com.yyplayer.elder.player.MediaPlayerView
import com.yyplayer.elder.ui.CatalogListView
import com.yyplayer.elder.ui.FileListView
import com.yyplayer.elder.ui.Navigator
import com.yyplayer.elder.ui.Pages
import com.yyplayer.elder.ui.ThemeUi
import java.util.concurrent.Executors

class MainActivity : Activity(), Navigator {
    private lateinit var container: FrameLayout
    private val worker = Executors.newSingleThreadExecutor()
    private var busyDialog: AlertDialog? = null
    private var currentView: View? = null
    private var playerView: MediaPlayerView? = null
    private var docView: DocumentView? = null
    private var homeBackPressedAt = 0L
    private var confirmDialogOpen = false
    private var isTv = false
    private var pageTag = ""
    private var lastNav: () -> Unit = {}
    private var pendingDeepLinkPath: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        isTv = packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
            !packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
        ThemeUi.isTv = isTv

        container = FrameLayout(this).apply {
            setBackgroundColor(ThemeUi.rgb(ThemeUi.BG))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        setContentView(container)
        // Android 14+/targetSdk 36 的返回手势会绕过 onBackPressed()，需注册新版回调才能弹出退出确认窗
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT
            ) { onBack() }
        }
        Notice.initChannel(this)
        if (!isTv && Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1001)
        }

        captureDeepLink(intent)
        if (!Store.accessToken.isNullOrBlank()) {
            showHome()
            consumeDeepLink()
        } else {
            // 新设备首次安装：直接从云端同步已授权凭证，爸妈与子女都不必重复登录百度
            val dlg = ThemeUi.busyDialog(this, "正在连接网盘，请稍候…")
            Thread {
                val r = try { OAuth.bootstrapFromCloud() } catch (_: Exception) { null }
                runOnUiThread {
                    dlg.dismiss()
                    if (r != null) {
                        OAuth.apply(r)
                        showHome()
                        consumeDeepLink()
                    } else showOAuth()
                }
            }.start()
        }
    }

    override fun onResume() {
        super.onResume()
        if (OAuthWebViewActivity.consumeSuccess()) {
            showHome()
            return
        }
        OAuthWebViewActivity.consumeError()?.let { ThemeUi.message(this, it) }
        if (!Store.accessToken.isNullOrBlank()) {
            val slot = currentView?.findViewWithTag<LinearLayout>("notice_slot")
            if (slot != null) Pages.checkNotice(this, this, slot, true)
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureDeepLink(intent)
        if (!Store.accessToken.isNullOrBlank()) consumeDeepLink()
    }

    /** 支持从系统通知或分享链接直达某个内容：仅接受授权目录内的路径 */
    private fun captureDeepLink(intent: android.content.Intent?) {
        val uri = intent?.data ?: return
        val path = uri.getQueryParameter("path")
            ?: if (uri.scheme == "zanjiakan") uri.path?.trimStart('/')?.let { "/$it" } else null
        if (!path.isNullOrBlank()) pendingDeepLinkPath = path
    }

    private fun consumeDeepLink() {
        val path = pendingDeepLinkPath ?: return
        pendingDeepLinkPath = null
        if (Store.accessToken.isNullOrBlank()) return
        if (!Store.visibleRoots.any { path == it || path.startsWith(it + "/") }) {
            ThemeUi.message(this, "这个内容不在已授权目录里")
            return
        }
        val name = path.substringAfterLast('/')
        val entry = Catalog.load().firstOrNull { it.path == path }
        val file = BaiduFile(
            entry?.fsId ?: Store.getFsId(path), path, name,
            entry?.size ?: 0L, false, 0, entry?.mtime ?: 0L, entry?.contentDate ?: 0L
        )
        when (file.kind) {
            FileKind.DOCUMENT, FileKind.LEGACY_DOC -> showDoc(file)
            FileKind.VIDEO, FileKind.AUDIO -> showPlayer(file)
            else -> ThemeUi.message(this, "这个内容暂时打不开")
        }
    }

    private fun replace(view: View) {
        releaseCurrent()
        container.removeAllViews()
        container.addView(view)
        currentView = view
        // 等布局完成后把焦点交给内容区首个可聚焦控件，避免 ScrollView 或左侧导航抢焦点
        view.post {
            val primary = view.findViewWithTag<View>("primary_focus")
            val main = view.findViewWithTag<View>("main_content")
            val target = primary ?: (if (main != null) ThemeUi.firstFocusable(main) else null)
                ?: ThemeUi.firstFocusable(view)
            target?.let { ThemeUi.focus(it) }
        }
    }

    private fun releaseCurrent() {
        playerView?.destroy(); playerView = null
        docView?.destroy(); docView = null
    }

    /** 横竖屏切换时重建当前页面，播放器与阅读器则原位自适应、不中断 */
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        when (pageTag) {
            "player" -> playerView?.onConfigurationChanged()
            "doc" -> docView?.onConfigurationChanged()
            else -> lastNav()
        }
    }

    override fun showHome() { pageTag = "home"; lastNav = { showHome() }; replace(Pages.home(this, this)) }
    override fun showOAuth() { pageTag = "oauth"; lastNav = { showOAuth() }; replace(Pages.oauth(this, this)) }
    override fun showSettings() { pageTag = "settings"; lastNav = { showSettings() }; replace(Pages.settings(this, this)) }
    override fun showAbout() { pageTag = "about"; lastNav = { showAbout() }; replace(Pages.about(this, this)) }
    override fun showFeed(category: String) { pageTag = "feed"; lastNav = { showFeed(category) }; replace(CatalogListView(this, this, category).view) }
    override fun showList(category: String) { pageTag = "list"; lastNav = { showList(category) }; replace(FileListView(this, this, category).view) }

    override fun showPlayer(file: BaiduFile) {
        val v = MediaPlayerView(this, this, file, isTv)
        // 先 replace（内部会释放旧页面），再登记新实例，避免刚创建就被 destroy
        replace(v.view)
        playerView = v
        pageTag = "player"
    }

    override fun showDoc(file: BaiduFile) {
        val v = DocumentView(this, this, file)
        replace(v.view)
        docView = v
        pageTag = "doc"
    }

    override fun runBusy(label: String, work: () -> Unit) {
        busyDialog?.dismiss()
        busyDialog = ThemeUi.busyDialog(this, label)

        worker.execute {
            try {
                work()
            } catch (t: Throwable) {
                runOnUiThread { ThemeUi.message(this, friendlyMessage(t)) }
            } finally {
                runOnUiThread {
                    busyDialog?.dismiss()
                    busyDialog = null
                }
            }
        }
    }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (pageTag == "player" && playerView != null) {
            if (event.action == android.view.KeyEvent.ACTION_DOWN) playerView!!.onAnyKey()
            if (event.keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT ||
                event.keyCode == android.view.KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (playerView!!.onSeekKey(event.keyCode)) return true
            }
        }
        if (pageTag == "doc" && docView != null) {
            if (docView!!.onDpadKey(event)) return true
        }
        return super.dispatchKeyEvent(event)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        onBack()
    }

    private fun onBack() {
        if (confirmDialogOpen) return
        when (pageTag) {
            "player" -> { playerView?.confirmExit(); return }
            "doc" -> { docView?.confirmExit(); return }
            "home" -> {
                confirmDialogOpen = true
                ThemeUi.confirm(this, "要退出应用吗？下次打开还会记住你看过的位置。", "退出") {
                    confirmDialogOpen = false
                    finish()
                }
                container.postDelayed({ confirmDialogOpen = false }, 800L)
                return
            }
            else -> showHome()
        }
    }

    override fun onDestroy() {
        releaseCurrent()
        busyDialog?.dismiss()
        worker.shutdownNow()
        super.onDestroy()
    }
}
