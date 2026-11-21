package com.dualseek.app.network

import okhttp3.OkHttpClient
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URI
import java.net.URISyntaxException

@ConsistentCopyVisibility
internal data class ProviderProxy private constructor(
    private val type: Proxy.Type,
    private val host: String,
    private val port: Int,
) {
    val address: String
        get() {
            val scheme = if (type == Proxy.Type.HTTP) "http" else "socks5"
            val authority = if (':' in host) "[$host]" else host
            return "$scheme://$authority:$port"
        }

    fun toJavaProxy(): Proxy = Proxy(type, InetSocketAddress.createUnresolved(host, port))

    companion object {
        fun parse(value: String): ProviderProxy? {
            val input = value.trim()
            if (input.isEmpty()) return null
            val uri = try {
                URI(if ("://" in input) input else "http://$input")
            } catch (_: URISyntaxException) {
                return null
            }
            val type = when (uri.scheme?.lowercase()) {
                "http" -> Proxy.Type.HTTP
                "socks5" -> Proxy.Type.SOCKS
                else -> return null
            }
            val path = uri.rawPath.orEmpty()
            if (uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null ||
                (path.isNotEmpty() && path != "/") || uri.port !in 1..65535
            ) return null
            val host = uri.host?.removeSurrounding("[", "]")?.lowercase() ?: return null
            return ProviderProxy(type, host, uri.port)
        }
    }
}

internal fun OkHttpClient.Builder.routeThrough(provider: ServiceProvider): OkHttpClient.Builder =
    proxy(provider.proxy?.toJavaProxy() ?: Proxy.NO_PROXY)
