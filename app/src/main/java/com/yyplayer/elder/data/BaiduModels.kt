package com.yyplayer.elder.data

import org.json.JSONObject

data class BaiduFile(
    val fsId: Long,
    val path: String,
    val name: String,
    val size: Long,
    val isDir: Boolean,
    val category: Int,
    val mtime: Long = 0L,
    val contentDate: Long = 0L
) {
    val kind: FileKind
        get() = when {
            isDir -> FileKind.FOLDER
            name.endsWith(".pdf", true) -> FileKind.DOCUMENT
            name.endsWith(".docx", true) -> FileKind.DOCUMENT
            name.endsWith(".doc", true) -> FileKind.LEGACY_DOC
            isVideo -> FileKind.VIDEO
            isAudio -> FileKind.AUDIO
            else -> FileKind.OTHER
        }

    val isVideo: Boolean
        get() = when {
            ext in VIDEO_EXTS -> true
            category == 1 -> true
            else -> false
        }

    val isAudio: Boolean
        get() = when {
            ext in AUDIO_EXTS -> true
            category == 2 -> true
            else -> false
        }

    val ext: String get() = if (name.contains('.')) name.substringAfterLast('.').lowercase() else ""

    val isPlayable: Boolean get() = isVideo || isAudio

    companion object {
        val VIDEO_EXTS = setOf(
            "mp4", "m4v", "mov", "mkv", "avi", "rmvb", "rm", "flv", "f4v",
            "webm", "ts", "m2ts", "mts", "wmv", "mpg", "mpeg", "3gp", "vob", "m3u8"
        )
        val AUDIO_EXTS = setOf(
            "mp3", "m4a", "m4b", "aac", "flac", "wav", "ogg", "opus", "wma", "amr", "aiff", "ape"
        )
        fun fromJson(o: JSONObject): BaiduFile = BaiduFile(
            fsId = o.optLong("fs_id"),
            path = o.optString("path"),
            name = o.optString("server_filename"),
            size = o.optLong("size"),
            isDir = o.optInt("isdir") == 1,
            category = o.optInt("category"),
            mtime = o.optLong("server_mtime", 0L).let { sec ->
                if (sec <= 0L) o.optLong("mtime", 0L)
                else if (sec > 1_000_000_000_000L) sec else sec * 1000L
            },
            contentDate = o.optLong("date", 0L)
        )
    }
}

enum class FileKind { FOLDER, VIDEO, AUDIO, DOCUMENT, LEGACY_DOC, OTHER }

class BaiduException(val errno: Int, val raw: String) : Exception(friendlyMessage(errno))

/** 错误说人话：绝不把 errno 展示给父母 */
fun friendlyMessage(errno: Int): String = when (errno) {
    -6, -7, 110, 111 -> "连接过期了，请重新连一下网盘"
    20011 -> "这个应用访问人数已达上限，请联系子女"
    20012 -> "网盘这会儿忙，歇半分钟再试"
    20013 -> "网盘还没开放这项功能，请联系子女"
    31066 -> "这个文件找不到了，可能已被移动"
    31360 -> "连接过期了，点「重新连接」就好"
    31326, 31362 -> "链接校验没通过，点一下重试就好"
    133 -> "正在换成无广告播放方式"
    2 -> "参数没传对，请重新点一次"
    else -> "暂时连不上网盘，请稍后再试"
}

fun friendlyMessage(t: Throwable): String = when (t) {
    is BaiduException -> t.message ?: "暂时连不上网盘，请稍后再试"
    is java.net.SocketTimeoutException -> "网盘响应慢，请稍后再试"
    is java.net.UnknownHostException -> "没有网络，请检查 Wi-Fi"
    else -> t.message?.takeIf { it.startsWith("【") } ?: "暂时连不上网盘，请稍后再试"
}
