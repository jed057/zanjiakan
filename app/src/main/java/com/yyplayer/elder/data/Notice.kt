package com.yyplayer.elder.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.yyplayer.elder.R
import com.yyplayer.elder.oauth.OAuth
import org.json.JSONObject

/**
 * 新内容提醒：百度网盘开放平台没有文件变更推送，采用「云端低频扫描 + 子女一键通知 +
 * 爸妈端 APP 拉取提示」的低打扰方案，不依赖 FCM / 厂商推送，手机与电视都可用。
 */
object Notice {
    data class Item(
        val seq: Long,
        val title: String,
        val note: String,
        val category: String,
        val count: Int,
        val createdAt: Long
    )

    private val main = Handler(Looper.getMainLooper())
    private var lastCheckAt = 0L
    private const val CHANNEL = "zjkan_new_content"
    private const val CHECK_INTERVAL = 5 * 60 * 1000L

    fun initChannel(ctx: Context) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val ch = NotificationChannel(CHANNEL, "新内容提醒", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "子女放了新视频、音频或文件时提醒"
            enableVibration(false)
            setSound(null, null)
        }
        nm.createNotificationChannel(ch)
    }

    fun canNotify(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < 33) return true
        return ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    /** 拉取云端最新提醒；force=true 忽略 5 分钟节流（如首页打开时） */
    fun checkAsync(
        ctx: Context, force: Boolean = false,
        onResult: (Item?) -> Unit, onCatalogChanged: (() -> Unit)? = null
    ) {
        val now = System.currentTimeMillis()
        if (!force && now - lastCheckAt < CHECK_INTERVAL) return
        lastCheckAt = now
        Thread {
            var catalogChanged = false
            val item: Item? = try {
                val body = JSONObject().apply {
                    put("action", "notice_get")
                    put("since", Store.lastNoticeSeq)
                }
                val j = OAuth.postRaw(body)
                android.util.Log.d("YYNotice", "check resp=$j since=${Store.lastNoticeSeq}")
                if (j.optBoolean("ok", false)) {
                    val before = Store.catalogJson
                    val cloudCatalog = j.optJSONArray("catalog")?.toString()
                    Catalog.merge(cloudCatalog, j.optLong("updatedAt", 0L))
                    catalogChanged = Store.catalogJson != before
                    val cloudSeq = j.optLong("seq", 0L)
                    val n = j.optJSONObject("notice")
                    if (n == null) {
                        // 首次安装只建立基线，不把历史提醒弹给父母
                        if (Store.lastNoticeSeq == 0L && cloudSeq > 0L) Store.lastNoticeSeq = cloudSeq
                        null
                    } else {
                        val seq = n.optLong("seq", 0L)
                        if (seq <= Store.lastNoticeSeq) null else Item(
                            seq = seq,
                            title = n.optString("title", "新内容到了"),
                            note = n.optString("note", ""),
                            category = n.optString("category", "all").ifBlank { "all" },
                            count = n.optInt("count", 1),
                            createdAt = n.optLong("createdAt", 0L)
                        )
                    }
                } else null
            } catch (e: Exception) {
                android.util.Log.w("YYNotice", "check failed", e)
                null
            }
            main.post {
                android.util.Log.d("YYNotice", "item=$item catalogChanged=$catalogChanged")
                if (item != null && canNotify(ctx)) postSystemNotification(ctx, item)
                onResult(item)
                if (catalogChanged && item == null) onCatalogChanged?.invoke()
            }
        }.start()
    }

    /** 子女侧：上传完点一下，立刻告诉爸妈 */
    fun pushAsync(note: String, category: String = "all", onResult: (Boolean, String) -> Unit) {
        Thread {
            var ok = false
            var message = "没有送达，请稍后再试"
            try {
                val body = JSONObject().apply {
                    put("action", "notice_push")
                    put("note", note)
                    put("category", category)
                }
                val j = OAuth.postRaw(body)
                ok = j.optBoolean("ok", false)
                message = if (ok) "已经告诉爸妈了，他们打开「咱家看」就能看到" else
                    j.optString("error_description", message)
            } catch (_: Exception) { }
            main.post { onResult(ok, message) }
        }.start()
    }

    fun dismiss(item: Item) {
        Store.lastNoticeSeq = item.seq
    }

    private fun postSystemNotification(ctx: Context, item: Item) {
        try {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val text = if (item.note.isNotBlank()) item.note else item.title
            val n = Notification.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_bell)
                .setContentTitle("咱家看 · ${item.title}")
                .setContentText(text)
                .setAutoCancel(true)
                .build()
            nm.notify(20261228, n)
        } catch (_: Exception) { }
    }
}
