package com.yyplayer.elder.data

import android.util.Log
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.Socket
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * 电视网络 DNS 同时返回 IPv6/IPv4 但 IPv6 不通，Java 默认先试 IPv6 并白等 ~20 秒超时。
 * 这里自己解析 A 记录、直连 IPv4，同时保留原始 Host 头、TLS SNI 和证书 hostname 校验。
 */
object IPv4Net {
    private val ipToHost = ConcurrentHashMap<String, String>()
    private val delegateSsl = HttpsURLConnection.getDefaultSSLSocketFactory() as SSLSocketFactory
    private val defaultVerifier: HostnameVerifier = HttpsURLConnection.getDefaultHostnameVerifier()

    fun init() {
        HttpsURLConnection.setDefaultSSLSocketFactory(object : SSLSocketFactory() {
            override fun getDefaultCipherSuites(): Array<String> = delegateSsl.defaultCipherSuites
            override fun getSupportedCipherSuites(): Array<String> = delegateSsl.supportedCipherSuites
            override fun createSocket(host: String, port: Int): Socket =
                delegateSsl.createSocket(ipToHost[host] ?: host, port)
            override fun createSocket(host: String, port: Int, localHost: InetAddress?, localPort: Int): Socket =
                delegateSsl.createSocket(ipToHost[host] ?: host, port, localHost, localPort)
            override fun createSocket(address: InetAddress, port: Int): Socket =
                delegateSsl.createSocket(address, port)
            override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress?, localPort: Int): Socket =
                delegateSsl.createSocket(address, port, localAddress, localPort)
            override fun createSocket(s: Socket, host: String, port: Int, autoClose: Boolean): Socket {
                val real = ipToHost[host] ?: host
                if (s is SSLSocket) return s
                return delegateSsl.createSocket(s, real, port, autoClose)
            }
        })
        HttpsURLConnection.setDefaultHostnameVerifier { host, session ->
            defaultVerifier.verify(ipToHost[host] ?: host, session)
        }
    }

    /** 供 ExoPlayer 等外部 HTTP 栈把域名替换成 IPv4 时登记原始主机名（用于 SNI / 证书校验） */
    fun registerHost(ip: String, host: String) {
        ipToHost[ip] = host
    }

    /** 把 URL 的主机替换为 IPv4 字面量，返回 (新URL, 原始Host头)；无需替换时返回 (原URL, null) */
    fun toIpv4Url(urlStr: String): Pair<String, String?> {
        val u = URL(urlStr)
        if (u.host.matches(Regex("""\d+\.\d+\.\d+\.\d+"""))) return urlStr to null
        val v4 = InetAddress.getAllByName(u.host).firstOrNull { it is Inet4Address }?.hostAddress
            ?: return urlStr to null
        registerHost(v4, u.host)
        return URL(u.protocol, v4, u.port, u.file).toString() to u.host
    }

    /**
     * 供播放器使用：后台跟随全部 302 跳转，返回最终跳的 IPv4 URL 与对应 Host 头。
     * 避免播放器把首跳的 Host 头带到 CDN 最终域名上导致 403。
     */
    fun resolveForPlayer(urlStr: String, headers: Map<String, String>): Pair<String, String?> {
        val conn = open(urlStr, headers + ("Range" to "bytes=0-0"), 12000, 20000)
        val finalUrl = conn.url.toString()
        val host = conn.getRequestProperty("Host")
        conn.disconnect()
        return finalUrl to host
    }

    /** 打开连接，强制 IPv4；自动跟随重定向且每一跳都走 IPv4 */
    fun open(
        urlStr: String,
        headers: Map<String, String> = emptyMap(),
        connectTimeoutMs: Int = 12000,
        readTimeoutMs: Int = 20000,
        method: String = "GET",
        body: ByteArray? = null
    ): HttpURLConnection {
        var current = urlStr
        for (hop in 0..5) {
            val u = URL(current)
            val isIpLiteral = u.host.matches(Regex("""\d+\.\d+\.\d+\.\d+"""))
            val v4 = if (isIpLiteral) u.host
            else InetAddress.getAllByName(u.host).firstOrNull { it is Inet4Address }?.hostAddress
            val target = if (v4 != null) URL(u.protocol, v4, u.port, u.file) else u
            if (v4 != null && !isIpLiteral) ipToHost[v4] = u.host

            val conn = (target.openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                instanceFollowRedirects = false
                headers.forEach { (k, v) ->
                    if (!k.equals("Host", true)) setRequestProperty(k, v)
                }
                if (v4 != null && !isIpLiteral) {
                    setRequestProperty("Host", u.host + if (u.port in 1..65535) ":${u.port}" else "")
                }
                if (body != null) {
                    doOutput = true
                    outputStream.use { it.write(body) }
                }
            }
            val code = conn.responseCode
            if (code in 300..399 && code != 304) {
                val loc = conn.getHeaderField("Location") ?: throw IOException("重定向地址缺失")
                conn.disconnect()
                current = URL(u, loc).toString()
                continue
            }
            return conn
        }
        throw IOException("重定向次数过多")
    }
}
