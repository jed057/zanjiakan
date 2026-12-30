package com.yyplayer.elder.oauth

import android.net.Uri
import com.yyplayer.elder.BuildConfig
import com.yyplayer.elder.data.Store
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

object OAuth {
    /** 目录授权入口：show_dir=1 让用户在百度授权页自选「指定目录」或「全盘」 */
    fun authorizeUrl(): String {
        val ru = URLEncoder.encode(BuildConfig.BAIDU_REDIRECT_URI, "UTF-8")
        return "https://pan.baidu.com/union/oauth/authorize" +
            "?client_id=${BuildConfig.BAIDU_APP_KEY}" +
            "&redirect_uri=$ru" +
            "&response_type=code" +
            "&state=yyplayer" +
            "&display=page" +
            "&show_dir=1"
    }

    fun extractCode(uri: Uri?): String? = uri?.getQueryParameter("code")

    data class TokenResult(
        val accessToken: String,
        val refreshToken: String?,
        val expiresAt: Long,
        val authorizedPaths: List<String>,
        val updatedAt: Long = 0L
    )

    /** 轮询云端：手机授权成功后返回新凭证，否则返回 null */
    fun poll(): TokenResult? {
        val body = JSONObject().apply {
            put("action", "poll")
            put("since", Store.authSince)
        }
        val j = postRaw(body) ?: return null
        if (j.optBoolean("pending", false)) return null
        val token = j.optString("access_token")
        if (token.isBlank()) return null
        val paths = mutableListOf<String>()
        j.optJSONArray("authorized_paths")?.let { arr: JSONArray ->
            for (i in 0 until arr.length()) paths.add(arr.getString(i))
        }
        val expires = j.optLong("expires_in", 2592000L)
        val updatedAt = j.optLong("updatedAt", System.currentTimeMillis())
        return TokenResult(
            accessToken = token,
            refreshToken = j.optString("refresh_token", "").ifBlank { null },
            expiresAt = System.currentTimeMillis() + expires * 1000L,
            authorizedPaths = paths,
            updatedAt = updatedAt
        )
    }

    /** 手机内嵌 WebView 拦截 localhost 回调取到 code 后，提交连接服务换 token 并同步给电视 */
    fun submitCode(code: String): TokenResult {
        val body = JSONObject().apply {
            put("action", "exchange")
            put("code", code)
            put("redirect_uri", BuildConfig.BAIDU_REDIRECT_URI)
            put("state", "yyplayer")
        }
        return postToTokenService(body)
    }

    /** 通过极薄云函数换 token；SecretKey 只在云端 */
    fun exchangeCode(code: String): TokenResult {
        val body = JSONObject().apply {
            put("grant_type", "authorization_code")
            put("code", code)
            put("redirect_uri", BuildConfig.BAIDU_REDIRECT_URI)
        }
        return postToTokenService(body)
    }

    /** 刷新 token；refresh_token 单次有效，成功后必须覆盖保存 */
    fun refresh(): TokenResult {
        val rt = Store.refreshToken ?: throw IllegalStateException("【需要先重新连接网盘】")
        val body = JSONObject().apply {
            put("grant_type", "refresh_token")
            put("refresh_token", rt)
        }
        return postToTokenService(body)
    }

    fun postRaw(body: JSONObject): JSONObject {
        val endpoint = Store.oauthEndpoint
        val conn = com.yyplayer.elder.data.IPv4Net.open(
            endpoint, mapOf("Content-Type" to "application/json; charset=utf-8"),
            15000, 25000, "POST", body.toString().toByteArray(StandardCharsets.UTF_8)
        )
        try {
            val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.use { it.readBytes() }?.toString(StandardCharsets.UTF_8) ?: ""
            return try { JSONObject(text) } catch (e: Exception) {
                throw IllegalStateException("【连接服务暂时不可用，请稍后再试】")
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun postToTokenService(body: JSONObject): TokenResult = parseTokenResult(postRaw(body))

    private fun parseTokenResult(j: JSONObject): TokenResult {
        if (j.optBoolean("ok") == false || j.has("error")) {
            val raw = j.optString("error_description", j.optString("error", ""))
            val msg = when {
                raw.contains("invalid_grant", true) || raw.contains("code", true) ->
                    "授权码不对或已过期，请重新获取授权码"
                raw.contains("20012", true) || raw.contains("limit", true) ->
                    "网盘这会儿忙，歇半分钟再试"
                raw.contains("CONFIG_MISSING", true) ->
                    "连接服务还没配好，请联系子女"
                else -> "连接没成功，请再试一次"
            }
            throw IllegalStateException("【$msg】")
        }
        val token = j.optString("access_token")
        if (token.isBlank()) throw IllegalStateException("【没有拿到连接凭证，请再试一次】")
        val paths = mutableListOf<String>()
        j.optJSONArray("authorized_paths")?.let { arr: JSONArray ->
            for (i in 0 until arr.length()) paths.add(arr.getString(i))
        }
        val expires = j.optLong("expires_in", 2592000L)
        return TokenResult(
            accessToken = token,
            refreshToken = j.optString("refresh_token", "").ifBlank { null },
            expiresAt = System.currentTimeMillis() + expires * 1000L,
            authorizedPaths = paths,
            updatedAt = j.optLong("updatedAt", 0L)
        )
    }

    fun apply(result: TokenResult) {
        Store.accessToken = result.accessToken
        result.refreshToken?.let { Store.refreshToken = it }
        Store.expiresAt = result.expiresAt
        if (result.authorizedPaths.isNotEmpty()) {
            Store.authorizedPaths = result.authorizedPaths
            Store.rootPath = result.authorizedPaths.first()
        }
        if (result.updatedAt > 0L) Store.authSince = result.updatedAt
        Store.clearDirCache()
    }

    /** 新设备冷启动：本地无凭证时从云端取已授权凭证，爸妈无需再登录百度 */
    fun bootstrapFromCloud(): TokenResult? {
        val j = postRaw(JSONObject().apply { put("action", "ensure") })
        if (j.optBoolean("ok") == false || j.optBoolean("pending", false)) return null
        return parseTokenResult(j)
    }

    /** 统一由云端续期并回写 latest，避免多台设备各自刷新导致 refresh_token 互踢 */
    fun ensureToken(): String? {
        if (Store.isTokenValid()) return Store.accessToken
        return try {
            val r = bootstrapFromCloud() ?: return null
            apply(r)
            r.accessToken
        } catch (_: Exception) {
            null
        }
    }
}
