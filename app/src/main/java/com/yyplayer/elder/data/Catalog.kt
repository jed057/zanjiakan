package com.yyplayer.elder.data

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** 通用内容卡：同一内容的视频/音频/文档版本合并为一张卡，点按钮直达 */
data class ContentItem(
    val title: String,
    val dateLabel: String,
    val sortKey: Long,
    val video: BaiduFile?,
    val audio: BaiduFile?,
    val docs: List<BaiduFile>,
    val all: List<BaiduFile>
) {
    val primary: BaiduFile? get() = video ?: audio ?: docs.firstOrNull() ?: all.firstOrNull()
}

/**
 * 通用扁平内容索引：所有授权目录下的媒体/文档一视同仁，按内容日期铺平排序。
 * 不假设任何目录层级、命名规则或文件组织方式；目录浏览器始终作为兜底保留。
 * 只存元数据（路径、名称、fs_id、大小、时间），不存任何媒体字节。
 */
object Catalog {
    private var entries: List<BaiduFile> = emptyList()
    var updatedAt: Long = 0L
        private set

    private val DAY_FMT = SimpleDateFormat("M月d日", Locale.CHINA)
    private val YEAR_FMT = SimpleDateFormat("yyyy年M月d日", Locale.CHINA)
    private val YEAR4_FMT = SimpleDateFormat("yyyy", Locale.CHINA)

    // 通用日期识别：不依赖任何目录层级，只看文件名/路径里是否写着日期
    private val CODE6 = Regex("(?<!\\d)(2\\d)(\\d{2})(\\d{2})(?!\\d)")
    private val FULL_DATE = Regex("(?<!\\d)(20\\d{2})[年/._-](\\d{1,2})[月/._-](\\d{1,2})(?!\\d)")
    private val YEAR4 = Regex("(?<!\\d)(20\\d{2})(?!\\d)")
    private val MONTH_DAY = Regex("(?<!\\d)(\\d{1,2})月(\\d{1,2})日")
    private val LEADING_CODE = Regex("^\\d{6,8}\\s*[\\-_.:：]?\\s*")

    private fun stamp(y: Int, mo: Int, d: Int): Long {
        if (y !in 2000..2100 || mo !in 1..12 || d !in 1..31) return 0L
        return Calendar.getInstance(Locale.CHINA).apply {
            set(y, mo - 1, d, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    /** 从任意文字中提取日期并统一为毫秒时间戳（本地中午，避免时区跨日） */
    private fun dateFromText(text: String): Long {
        CODE6.find(text)?.let { m ->
            val s = stamp(2000 + m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
            if (s > 0L) return s
        }
        FULL_DATE.find(text)?.let { m ->
            val s = stamp(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
            if (s > 0L) return s
        }
        return 0L
    }

    private fun monthDayFromText(text: String, yearHint: Int): Long {
        if (yearHint <= 0) return 0L
        MONTH_DAY.find(text)?.let { m ->
            return stamp(yearHint, m.groupValues[1].toInt(), m.groupValues[2].toInt())
        }
        return 0L
    }

    private fun yearFromText(text: String): Int = YEAR4.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0

    /**
     * 内容日期（毫秒时间戳）：优先文件名里明确写出的日期，再看父路径日期，
     * 都没有才回退百度 server_mtime。两者统一为毫秒，避免单位混用导致排序错乱。
     */
    fun effectiveTime(f: BaiduFile): Long {
        if (f.contentDate > 0L) return f.contentDate
        val path = f.path
        val name = f.name.ifBlank { path.substringAfterLast('/') }
        val parent = path.substringBeforeLast('/')
        val mtimeYear = if (f.mtime > 0L)
            YEAR4_FMT.format(Date(f.mtime)).toIntOrNull() ?: 0 else 0

        dateFromText(name).let { if (it > 0L) return it }
        val hint = yearFromText(parent).let { if (it > 0) it else yearFromText(name) }
            .let { if (it > 0) it else mtimeYear }
        monthDayFromText(name, hint).let { if (it > 0L) return it }
        dateFromText(parent).let { if (it > 0L) return it }
        monthDayFromText(parent, hint).let { if (it > 0L) return it }
        return f.mtime
    }

    fun dateLabel(f: BaiduFile): String {
        val t = effectiveTime(f)
        if (t <= 0L) return ""
        val d = Date(t)
        val label = if (YEAR4_FMT.format(d).toIntOrNull() == Calendar.getInstance().get(Calendar.YEAR))
            DAY_FMT.format(d) else YEAR_FMT.format(d)
        return label
    }

    /** 友好标题：去掉文件名常见前缀编号与扩展名，不改动真实 path */
    fun displayTitle(f: BaiduFile): String {
        var name = f.name.substringBeforeLast('.').trim()
        name = name.replace(LEADING_CODE, "").trim()
        if (name.isBlank()) name = f.path.substringAfterLast('/').substringBeforeLast('.')
        return name.ifBlank { f.name }
    }

    fun load(): List<BaiduFile> {
        if (entries.isEmpty()) {
            Store.catalogJson?.let { entries = parse(it) }
            updatedAt = Store.catalogUpdatedAt
        }
        return entries
    }

    fun parse(json: String): List<BaiduFile> {
        val arr = try { JSONArray(json) } catch (_: Exception) { return emptyList() }
        return (0 until arr.length()).mapNotNull { i ->
            try {
                val o = arr.getJSONObject(i)
                val path = o.optString("path")
                if (path.isBlank() || !BaiduApi.isPathAuthorized(path)) return@mapNotNull null
                BaiduFile(
                    fsId = o.optLong("fs_id"),
                    path = path,
                    name = o.optString("name").ifBlank { path.substringAfterLast('/') },
                    size = o.optLong("size"),
                    isDir = false,
                    category = o.optInt("category"),
                    mtime = o.optLong("mtime"),
                    contentDate = o.optLong("date")
                )
            } catch (_: Exception) { null }
        }
    }

    fun toJson(files: List<BaiduFile>): String = JSONArray().apply {
        files.forEach { f ->
            put(JSONObject().apply {
                put("fs_id", f.fsId)
                put("path", f.path)
                put("name", f.name)
                put("size", f.size)
                put("category", f.category)
                put("mtime", f.mtime)
                put("date", effectiveTime(f))
            })
        }
    }.toString()

    /** 合并云端清单与本地已缓存目录，按路径去重 */
    fun merge(cloudJson: String?, stamp: Long = System.currentTimeMillis()) {
        val byPath = LinkedHashMap<String, BaiduFile>()
        load().forEach { byPath[it.path] = it }
        Store.allDirCaches().forEach { (_, body) ->
            val arr = try {
                JSONObject(body).optJSONArray("list") ?: JSONObject(body).optJSONArray("objects")
            } catch (_: Exception) { null } ?: return@forEach
            for (i in 0 until arr.length()) {
                val f = try { BaiduFile.fromJson(arr.getJSONObject(i)) } catch (_: Exception) { continue }
                if (f.isDir || !BaiduApi.isPathAuthorized(f.path)) continue
                val old = byPath[f.path]
                byPath[f.path] = if (old == null || f.mtime > old.mtime) f else old
            }
        }
        if (!cloudJson.isNullOrBlank()) {
            parse(cloudJson).forEach { f ->
                val old = byPath[f.path]
                byPath[f.path] = if (old == null || f.mtime > old.mtime) f else old
            }
        }
        entries = byPath.values.toList()
        updatedAt = stamp
        Store.catalogJson = toJson(entries)
        Store.catalogUpdatedAt = stamp
    }

    /** 通用聚合：同目录 + 同主文件名（不同扩展名）视为同一内容的多个版本 */
    fun items(): List<ContentItem> {
        fun key(f: BaiduFile): String =
            f.path.substringBeforeLast('/') + "/" + displayTitle(f).lowercase(Locale.CHINA)

        val groups = load().groupBy { key(it) }
        return groups.map { (_, files) ->
            val sorted = files.sortedByDescending { effectiveTime(it) }
            val video = sorted.firstOrNull { it.isVideo }
            val audio = sorted.firstOrNull { it.isAudio }
            val docs = sorted.filter { it.kind == FileKind.DOCUMENT || it.kind == FileKind.LEGACY_DOC }
            val representative = sorted.first()
            ContentItem(
                title = displayTitle(representative),
                dateLabel = dateLabel(representative),
                sortKey = sorted.maxOfOrNull { effectiveTime(it) } ?: 0L,
                video = video, audio = audio, docs = docs, all = sorted
            )
        }.sortedWith(compareByDescending<ContentItem> { it.sortKey }
            .thenBy { it.title.lowercase(Locale.CHINA) })
    }

    fun category(kind: String): List<BaiduFile> = load().filter { f ->
        when (kind) {
            "video" -> f.isVideo
            "audio" -> f.isAudio
            "doc" -> f.kind == FileKind.DOCUMENT || f.kind == FileKind.LEGACY_DOC
            else -> true
        }
    }.sortedWith(compareByDescending<BaiduFile> { effectiveTime(it) }
        .thenBy { it.name.lowercase(Locale.CHINA) })

    fun latest(): ContentItem? = items().firstOrNull { it.primary != null }
}
