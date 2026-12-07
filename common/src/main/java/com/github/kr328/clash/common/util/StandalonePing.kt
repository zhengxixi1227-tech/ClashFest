package com.github.kr328.clash.common.util

import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URL
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Locale
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Latency tests that do not require Clash core / VPN — used when the engine is unavailable.
 */
object StandalonePing {

    /**
     * Reads `server` / `port` from a single proxy YAML block (Clash / Mihomo style).
     */
    fun parseServerPortFromProxyYaml(yaml: String): Pair<String, Int>? {
        val serverLine = Regex("(?m)^\\s*server:\\s*(.+)$").find(yaml) ?: return null
        var host = serverLine.groupValues[1].trim()
        if (host.startsWith('"') && host.endsWith('"') && host.length >= 2) {
            host = host.substring(1, host.length - 1)
        } else if (host.startsWith('\'') && host.endsWith('\'') && host.length >= 2) {
            host = host.substring(1, host.length - 1)
        }
        host = host.trim()
        if (host.isEmpty()) return null
        val portLine = Regex("(?m)^\\s*port:\\s*(\\d+)").find(yaml)
        val port = portLine?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it > 0 } ?: 443
        return host to port
    }

    /**
     * Reads `servername` (TLS SNI) from a single proxy YAML block, if present.
     * Used as the SNI hostname for the TLS-handshake probe (VLESS Reality nodes).
     */
    fun parseServerNameFromProxyYaml(yaml: String): String? {
        val line = Regex("(?m)^\\s*servername:\\s*(.+)$").find(yaml) ?: return null
        var name = line.groupValues[1].trim()
        if (name.startsWith('"') && name.endsWith('"') && name.length >= 2) {
            name = name.substring(1, name.length - 1)
        } else if (name.startsWith('\'') && name.endsWith('\'') && name.length >= 2) {
            name = name.substring(1, name.length - 1)
        }
        return name.trim().takeIf { it.isNotEmpty() }
    }

    /**
     * Built-in policy names — no remote host to TCP-probe from YAML.
     */
    fun isBuiltinProxyName(name: String): Boolean =
        name.uppercase(Locale.US) in BUILTIN_NAMES

    private val BUILTIN_NAMES = setOf("DIRECT", "REJECT", "REJECT-DROP", "PASS", "COMPATIBLE")

    /**
     * Measures time to complete HTTPS/HTTP request handshake (GET; many CDNs block HEAD).
     */
    suspend fun measureHttpLatency(urlString: String): Result<Long> =
        withContext(Dispatchers.IO) {
            runCatching {
                val clean = urlString.trim().substringBefore('#')
                require(clean.startsWith("http://", true) || clean.startsWith("https://", true)) {
                    "not an http(s) url"
                }
                val url = URL(clean)
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 10_000
                    readTimeout = 10_000
                    instanceFollowRedirects = true
                    setRequestProperty("Accept-Encoding", "identity")
                }
                val t0 = SystemClock.elapsedRealtime()
                try {
                    conn.connect()
                    // Force the full request/response round-trip (not just the TCP connect) so the
                    // measured time reflects a real HTTP exchange. Return value intentionally ignored.
                    conn.responseCode
                    (SystemClock.elapsedRealtime() - t0).coerceAtLeast(1L)
                } finally {
                    conn.disconnect()
                }
            }
        }

    /**
     * TCP connect to [host]:[port] (e.g. 443) — fallback when URL is not http(s).
     *
     * NOTE: a bare TCP connect can be completed locally by the VPN tunnel (tun0)
     * when the VPN is ON, producing fake ~7-10ms numbers and masking dead nodes.
     * Prefer [measureHandshakeMs] for displayed latency; this stays only as a
     * low-level building block.
     */
    suspend fun tcpConnectMs(host: String, port: Int = 443): Result<Long> =
        withContext(Dispatchers.IO) {
            runCatching {
                val t0 = SystemClock.elapsedRealtime()
                Socket().use { s ->
                    s.connect(InetSocketAddress(host, port), 10_000)
                }
                (SystemClock.elapsedRealtime() - t0).coerceAtLeast(1L)
            }
        }

    /**
     * Full-handshake latency probe (TV v3).
     *
     * Why not a bare TCP connect: when the VPN (tun0) is ON, the tunnel answers the
     * TCP handshake itself, so a raw `Socket.connect()` completes in ~7-10ms even
     * for a server on another continent — and even for a DEAD server (the tunnel
     * masks unreachable nodes with a fake low number). Verified on the TV
     * 2026-12-07: VPN ON gave every node 7-16ms (US Silicon Valley at 10ms is
     * physically impossible); VPN OFF gave the real 51-66ms matching Mythaia.
     *
     * This probe requires the SERVER to answer, so it cannot be faked locally:
     * 1. TLS handshake to [host]:[port] with SNI [serverName] (VLESS Reality nodes
     *    speak TLS). The server must send ServerHello; the tunnel cannot forge it.
     * 2. Fallback for non-TLS servers (e.g. mieru): TCP connect, send one byte,
     *    wait for any response byte or a connection close. A server close/response
     *    proves a real round-trip; a dead server never answers.
     *
     * Returns the time from before the TCP connect until the server's handshake
     * response, or failure when the server cannot be reached / does not answer.
     * A failure is HONEST: the caller must show timeout ("—"/超时), never a
     * fabricated number. Dead nodes stay dead in the UI.
     */
    suspend fun measureHandshakeMs(
        host: String,
        port: Int = 443,
        serverName: String? = null,
    ): Result<Long> = withContext(Dispatchers.IO) {
        // 1. TLS handshake — the server must answer with ServerHello.
        measureTlsHandshakeMs(host, port, serverName).onSuccess { return@withContext Result.success(it) }
        // 2. Fallback: TCP connect + one byte, wait for a server response/close.
        measureTcpProbeMs(host, port)
    }

    /**
     * Time to complete a TLS handshake with the server (TCP connect + TLS).
     * The server must send ServerHello, which the VPN tunnel cannot forge.
     * Trust is intentionally NOT verified here: this is a round-trip probe only,
     * it sends no credentials and carries no user traffic — the certificate is
     * never used to authenticate anything.
     */
    private suspend fun measureTlsHandshakeMs(
        host: String,
        port: Int,
        serverName: String?,
    ): Result<Long> = withContext(Dispatchers.IO) {
        runCatching {
            val t0 = SystemClock.elapsedRealtime()
            val plain = Socket()
            try {
                plain.connect(InetSocketAddress(host, port), 10_000)
                plain.soTimeout = 5_000
                val sslContext = SSLContext.getInstance("TLS")
                sslContext.init(null, arrayOf<TrustManager>(ProbeTrustManager), SecureRandom())
                // Pass serverName as the peer host so SNI carries it (Reality
                // servers key their response on SNI); fall back to the IP.
                val sslSocket = sslContext.socketFactory
                    .createSocket(plain, serverName ?: host, port, true) as SSLSocket
                try {
                    sslSocket.soTimeout = 5_000
                    sslSocket.startHandshake()
                } finally {
                    runCatching { sslSocket.close() }
                }
                (SystemClock.elapsedRealtime() - t0).coerceAtLeast(1L)
            } finally {
                runCatching { plain.close() }
            }
        }
    }

    /**
     * Time until the server answers a probe with any response or a close.
     * Used for servers that do not speak TLS (e.g. mieru). A dead server never
     * answers, so it honestly times out instead of showing a fake low number.
     *
     * The probe sends 64 zero bytes, not 1: a proxy server reads a fixed-size
     * handshake header before validating it, so 1 byte can leave it waiting for
     * the rest of the header (and the probe would time out on a LIVE server).
     * 64 bytes fill a typical header read, validation fails, and the server
     * closes the connection — the close (or any response byte) proves a real
     * round-trip to the server.
     */
    private suspend fun measureTcpProbeMs(host: String, port: Int): Result<Long> =
        withContext(Dispatchers.IO) {
            runCatching {
                val t0 = SystemClock.elapsedRealtime()
                Socket().use { s ->
                    s.connect(InetSocketAddress(host, port), 10_000)
                    s.soTimeout = 3_000
                    s.getOutputStream().write(ByteArray(64))
                    s.getOutputStream().flush()
                    // Any response byte, or -1 when the server closes the
                    // connection, proves a real round-trip to the server.
                    // SocketTimeoutException (no answer in 3s) fails the probe.
                    s.getInputStream().read(ByteArray(1))
                    (SystemClock.elapsedRealtime() - t0).coerceAtLeast(1L)
                }
            }
        }

    /**
     * Trust manager for the latency probe ONLY. It accepts any certificate
     * because the probe measures round-trip time and never authenticates the
     * server or sends user data. Never use for real traffic.
     */
    private object ProbeTrustManager : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }
}
