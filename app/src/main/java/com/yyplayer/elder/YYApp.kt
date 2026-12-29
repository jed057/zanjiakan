package com.yyplayer.elder

import android.app.Application
import com.yyplayer.elder.data.Store

class YYApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // 电视网络 IPv6 不通（100% 丢包），强制 Java/ExoPlayer 走 IPv4，避免每个请求白等超时
        System.setProperty("java.net.preferIPv4Stack", "true")
        com.yyplayer.elder.data.IPv4Net.init()
        android.util.Log.d("YYPlayer", "IPv4 forced")
        Thread {
            val t0 = System.currentTimeMillis()
            try {
                val addrs = java.net.InetAddress.getAllByName("pan.baidu.com")
                android.util.Log.d("YYPlayer", "dns ms=" + (System.currentTimeMillis() - t0) +
                    " addrs=" + addrs.joinToString { it.hostAddress })
            } catch (e: Exception) { android.util.Log.w("YYPlayer", "dns", e) }
        }.start()
        Store.init(this)
    }
}
