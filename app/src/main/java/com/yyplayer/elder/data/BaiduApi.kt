package com.yyplayer.elder.data

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/** 原生 HttpURLConnection 封装，零第三方网络库，支持 302 跟随与自定义 UA */
internal class HttpResult(
    val code: Int,
    val body: String,
    val contentType: String?
)

internal fun httpGet(
    url: String,
    headers: Map<String, String> = emptyMap(),
    connectTimeoutMs: Int = 12000,
    readTimeoutMs: Int = 20000
): HttpResult {
    val conn = IPv4Net.open(url, headers, connectTimeoutMs, readTimeoutMs)
    val t0 = System.currentTimeMillis()
    try {
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val bytes = stream?.use { it.readBytes() } ?: byteArrayOf()
        android.util.Log.d("YYPlayer", "HTTP ${conn.url.host}${conn.url.path} code=$code " +
            "bytes=${bytes.size} ms=${System.currentTimeMillis() - t0}")
        return HttpResult(code, String(bytes, StandardCharsets.UTF_8), conn.contentType)
    } finally {
        conn.disconnect()
    }
}

object BaiduApi {
    const val STREAM_URL = "https://pan.baidu.com/rest/2.0/xpan/file"
    private const val FILE_API = STREAM_URL
    private const val MULTIMEDIA_API = "https://pan.baidu.com/rest/2.0/xpan/multimedia"
    const val API_UA = "xpanvideo;YYPlayer;1.0;Android;14"

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** 严格校验访问路径位于授权目录内，绝不越界列出账号其它目录 */
    fun isPathAuthorized(path: String): Boolean {
        val allowed = Store.authorizedPaths.map { it.trim().trimEnd('/') }.filter { it.isNotBlank() }
        if (allowed.isEmpty()) return false
        val p = path.trim().trimEnd('/').ifBlank { "/" }
        return allowed.any { r ->
            r == "/" || p == r || p.startsWith("$r/")
        }
    }

    /** 目录列表，带本地缓存（目录缓存是应对 10 次/小时配额的关键） */
    fun listDir(dir: String, token: String, forceRefresh: Boolean = false): List<BaiduFile> {
        if (!forceRefresh) {
            Store.getDirCache(dir)?.let { cached ->
                return parseDirJson(cached).filter { isPathAuthorized(it.path) }
            }
        }
        val url = "$FILE_API?method=list&dir=${enc(dir)}&access_token=${enc(token)}" +
            "&order=name&desc=0&limit=1000&start=0"
        val res = httpGet(url, mapOf("User-Agent" to API_UA))
        val json = try { JSONObject(res.body) } catch (e: Exception) {
            throw BaiduException(-1, "服务器返回了看不懂的内容")
        }
        val errno = json.optInt("errno", -1)
        if (errno != 0) throw BaiduException(errno, res.body)
        Store.putDirCache(dir, res.body)
        return parseDirJson(res.body).filter { isPathAuthorized(it.path) }
    }

    private fun parseDirJson(body: String): List<BaiduFile> {
        val json = JSONObject(body)
        // method=list 返回 list；部分目录下返回 objects，两者都兼容
        val arr = json.optJSONArray("list") ?: json.optJSONArray("objects") ?: JSONArray()
        val files = (0 until arr.length()).map { BaiduFile.fromJson(arr.getJSONObject(it)) }
        return files.sortedWith(
            compareBy<BaiduFile> { if (it.isDir) 0 else 1 }.thenBy { it.name.lowercase() }
        )
    }

    /** 取原文件直链；dlink 有效期 8 小时 */
    fun getDlink(fsId: Long, token: String): String {
        val url = "$MULTIMEDIA_API?method=filemetas&access_token=${enc(token)}" +
            "&fsids=%5B$fsId%5D&dlink=1"
        val res = httpGet(url, mapOf("User-Agent" to API_UA))
        val json = try { JSONObject(res.body) } catch (e: Exception) {
            throw BaiduException(-1, "服务器返回了看不懂的内容")
        }
        val errno = json.optInt("errno", -1)
        if (errno != 0) throw BaiduException(errno, res.body)
        val list = json.optJSONArray("list") ?: throw BaiduException(-1, "没有拿到文件地址")
        if (list.length() == 0) throw BaiduException(31066, "没有拿到文件地址")
        val dlink = list.getJSONObject(0).optString("dlink")
        if (dlink.isBlank()) throw BaiduException(-1, "没有拿到文件地址")
        return if (dlink.contains("access_token=")) dlink else "$dlink&access_token=${enc(token)}"
    }

    /** 探测云端转码流：返回 M3U8 文本，或 null + errno（errno=133 表示强制广告） */
    data class StreamProbe(val m3u8: String?, val errno: Int)

    fun probeStreaming(path: String, type: String, token: String): StreamProbe {
        val res = httpGet(streamUrl(path, type, token), mapOf("User-Agent" to API_UA), readTimeoutMs = 30000)
        val text = res.body.trim()
        return if (text.startsWith("#EXTM3U")) {
            StreamProbe(text, 0)
        } else {
            val errno = try { JSONObject(text).optInt("errno", -1) } catch (_: Exception) { -1 }
            StreamProbe(null, errno)
        }
    }

    fun streamUrl(path: String, type: String, token: String): String =
        "$FILE_API?method=streaming&access_token=${enc(token)}&path=${enc(path)}&type=$type"

    const val STREAM_VIDEO = "M3U8_AUTO_720"
    const val STREAM_AUDIO = "M3U8_MP3_128"
    const val DLINK_UA = "pan.baidu.com"
}
