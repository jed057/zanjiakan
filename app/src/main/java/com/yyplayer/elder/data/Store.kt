package com.yyplayer.elder.data

import android.content.Context
import com.yyplayer.elder.BuildConfig
import android.content.SharedPreferences
import org.json.JSONArray

/**
 * 全部本地状态：token、授权目录、字号档位、目录缓存、续播进度。
 * 使用 MODE_PRIVATE，SecretKey 永不落盘。
 */
object Store {
    private lateinit var sp: SharedPreferences

    fun init(context: Context) {
        sp = context.getSharedPreferences("yyplayer_state", Context.MODE_PRIVATE)
    }

    private fun put(key: String, value: String?) {
        sp.edit().putString(key, value).apply()
    }
    private fun get(key: String): String? = sp.getString(key, null)

    // ---- OAuth ----
    var accessToken: String?
        get() = get("access_token")
        set(v) = put("access_token", v)

    var refreshToken: String?
        get() = get("refresh_token")
        set(v) = put("refresh_token", v)

    var expiresAt: Long
        get() = sp.getLong("expires_at", 0L)
        set(v) = sp.edit().putLong("expires_at", v).apply()

    var authorizedPaths: List<String>
        get() {
            val raw = get("authorized_paths") ?: return emptyList()
            return try {
                val arr = JSONArray(raw)
                (0 until arr.length()).map { arr.getString(it) }
            } catch (_: Exception) { emptyList() }
        }
        set(v) {
            val arr = JSONArray()
            v.forEach { arr.put(it) }
            put("authorized_paths", arr.toString())
        }

    var rootPath: String?
        get() = get("root_path")
        set(v) = put("root_path", v)

    /** 用户在授权页自选的目录；百度会自动追加 /apps/{appname}，展示时剔除 */
    val visibleRoots: List<String>
        get() {
            val all = authorizedPaths.map { it.trim().trimEnd('/') }
                .filter { it.isNotBlank() }.distinct()
            val autoAppDir = "/apps/${BuildConfig.BAIDU_APP_NAME}"
            val userPicked = all.filter { it != autoAppDir && it != "/" }
            return if (userPicked.isNotEmpty()) userPicked else all
        }

    /** 已消费的云端授权时间戳；轮询只接受比它更新的凭证，避免页面进入早晚导致漏接 */
    var authSince: Long
        get() = sp.getLong("auth_since", 0L)
        set(v) = sp.edit().putLong("auth_since", v).apply()

    fun clearAuth() {
        sp.edit()
            .remove("access_token").remove("refresh_token").remove("expires_at")
            .remove("authorized_paths").remove("root_path").remove("auth_since")
            .apply()
    }

    fun isTokenValid(): Boolean {
        val t = accessToken
        return !t.isNullOrBlank() && System.currentTimeMillis() < expiresAt - 60_000L
    }

    // ---- 设置 ----
    /** 0=标准(22sp) 1=大(26sp) 2=特大(32sp) */
    var fontLevel: Int
        get() = sp.getInt("font_level", 1)
        set(v) = sp.edit().putInt("font_level", v).apply()

    var oauthEndpoint: String
        get() = get("oauth_endpoint") ?: BuildConfig.OAUTH_ENDPOINT
        set(v) = put("oauth_endpoint", v)

    /** 已处理的最新「新内容提醒」序号，避免重复提示 */
    var lastNoticeSeq: Long
        get() = sp.getLong("last_notice_seq", 0L)
        set(v) = if (v > lastNoticeSeq) sp.edit().putLong("last_notice_seq", v).apply() else Unit

    // ---- 缓存（减少 API 调用，应对未审核应用 10 次/小时） ----
    fun getDirCache(path: String): String? = get("dir_cache:$path")
    fun putDirCache(path: String, json: String) {
        sp.edit()
            .putString("dir_cache:$path", json)
            .putLong("dir_cache_at:$path", System.currentTimeMillis())
            .apply()
    }

    /** 目录缓存距今多久（毫秒）；旧版本写入的无时间戳缓存视为已过期 */
    fun dirCacheAgeMs(path: String): Long {
        val at = sp.getLong("dir_cache_at:$path", 0L)
        return if (at <= 0L) Long.MAX_VALUE else (System.currentTimeMillis() - at).coerceAtLeast(0L)
    }
    fun allDirCaches(): Map<String, String> = sp.all
        .filter { it.key.startsWith("dir_cache:") && it.value is String }
        .mapKeys { it.key.removePrefix("dir_cache:") }
        .mapValues { it.value as String }

    /** 扁平内容索引：用于首页直达与分类大厅，不替代目录浏览器 */
    var catalogJson: String?
        get() = get("catalog_json")
        set(v) = put("catalog_json", v)
    var catalogUpdatedAt: Long
        get() = sp.getLong("catalog_updated_at", 0L)
        set(v) = sp.edit().putLong("catalog_updated_at", v).apply()
    fun clearDirCache() {
        val keys = sp.all.keys.filter { it.startsWith("dir_cache:") || it.startsWith("dir_cache_at:") }
        val ed = sp.edit()
        keys.forEach { ed.remove(it) }
        ed.apply()
    }

    // ---- 续播 / 续读 ----
    fun saveProgress(path: String, positionMs: Long, page: Int = 0, fsId: Long = 0L) {
        sp.edit().putLong("pos:$path", positionMs).putInt("page:$path", page).apply()
        if (fsId != 0L) sp.edit().putLong("fsid:$path", fsId).apply()
        put("last_path", path)
    }
    fun getFsId(path: String): Long = sp.getLong("fsid:$path", 0L)
    fun getPosition(path: String): Long = sp.getLong("pos:$path", 0L)
    fun getPage(path: String): Int = sp.getInt("page:$path", 0)
    var lastPath: String?
        get() = get("last_path")
        set(v) = put("last_path", v)
}
