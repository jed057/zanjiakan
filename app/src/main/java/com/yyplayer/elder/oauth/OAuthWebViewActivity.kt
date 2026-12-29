package com.yyplayer.elder.oauth

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.TextView
import com.yyplayer.elder.BuildConfig
import com.yyplayer.elder.ui.ThemeUi

/**
 * 应用内授权页：加载百度授权页，拦截 http://localhost/oauth/baidu 取 code。
 * 该 localhost 地址不会被真实访问，本机不监听任何端口；
 * 回调地址因此与云环境彻底解耦，迁移云环境无需修改百度后台。
 */
class OAuthWebViewActivity : Activity() {
    companion object {
        const val EXTRA_AUTHORIZE_URL = "authorize_url"
        private var successPending = false
        private var errorPending: String? = null

        fun consumeSuccess(): Boolean {
            val v = successPending
            successPending = false
            return v
        }

        fun consumeError(): String? {
            val v = errorPending
            errorPending = null
            return v
        }
    }

    private var web: WebView? = null
    private var hint: TextView? = null
    private var finished = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ThemeUi.rgb(ThemeUi.BG))
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ThemeUi.dp(this@OAuthWebViewActivity, 20f),
                ThemeUi.dp(this@OAuthWebViewActivity, 14f),
                ThemeUi.dp(this@OAuthWebViewActivity, 20f),
                ThemeUi.dp(this@OAuthWebViewActivity, 14f))
            addView(TextView(this@OAuthWebViewActivity).apply {
                text = "← 返回"
                textSize = 18f
                setTextColor(ThemeUi.rgb(ThemeUi.INK))
                setPadding(0, 0, ThemeUi.dp(this@OAuthWebViewActivity, 24f), 0)
                setOnClickListener { finishCancel() }
            })
            addView(TextView(this@OAuthWebViewActivity).apply {
                text = "连接百度网盘"
                textSize = 20f
                setTextColor(ThemeUi.rgb(ThemeUi.INK))
            })
        }
        root.addView(bar, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        hint = TextView(this).apply {
            text = "登录百度账号，勾选要开放的文件夹，点同意后自动返回"
            textSize = 14f
            setTextColor(ThemeUi.rgb(ThemeUi.INK_SUB))
            setPadding(ThemeUi.dp(this@OAuthWebViewActivity, 20f), 0,
                ThemeUi.dp(this@OAuthWebViewActivity, 20f), ThemeUi.dp(this@OAuthWebViewActivity, 10f))
        }
        root.addView(hint, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val wv = WebView(this).apply {
            setBackgroundColor(ThemeUi.rgb(ThemeUi.BG))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.userAgentString = "Mozilla/5.0 (Linux; Android 14; Mobile) " +
                "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    return capture(request.url.toString())
                }

                @Suppress("DeprecatedOverrideIfNotUseAndroid7")
                override fun shouldOverrideUrlLoading(view: WebView, url: String?): Boolean {
                    return capture(url)
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                    capture(url)
                }
            }
        }
        web = wv
        root.addView(wv, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        try {
            CookieManager.getInstance().setAcceptCookie(true)
        } catch (_: Exception) { }

        if (android.os.Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT
            ) { finishCancel() }
        }

        val url = intent.getStringExtra(EXTRA_AUTHORIZE_URL) ?: OAuth.authorizeUrl()
        wv.loadUrl(url)
    }

    private fun capture(url: String?): Boolean {
        if (finished || url == null) return false
        if (!url.startsWith(BuildConfig.BAIDU_REDIRECT_URI)) return false
        finished = true
        val uri = android.net.Uri.parse(url)
        val err = uri.getQueryParameter("error")
        val code = uri.getQueryParameter("code")
        if (!err.isNullOrBlank() || code.isNullOrBlank()) {
            errorPending = "【没有完成授权，请再试一次】"
            setResult(RESULT_CANCELED)
            finish()
            return true
        }
        hint?.text = "正在连接网盘，请稍候…"
        web?.visibility = View.INVISIBLE
        Thread {
            try {
                OAuth.apply(OAuth.submitCode(code))
                successPending = true
                errorPending = null
            } catch (e: Exception) {
                successPending = false
                errorPending = e.message?.takeIf { it.isNotBlank() } ?: "【连接没成功，请再试一次】"
            }
            runOnUiThread {
                setResult(RESULT_OK)
                finish()
            }
        }.start()
        return true
    }

    private fun finishCancel() {
        finished = true
        setResult(RESULT_CANCELED)
        finish()
    }

    override fun onBackPressed() {
        finishCancel()
    }

    override fun onDestroy() {
        web?.destroy()
        web = null
        super.onDestroy()
    }
}
