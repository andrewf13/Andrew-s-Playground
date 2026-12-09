package com.drift.launcher

import java.io.BufferedInputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.SecureRandom

/**
 * A tiny loopback HTTP server that lets MediaPlayer play Apple's HTTPS-only aerial videos.
 *
 * MediaPlayer downloads inside the system mediaserver process, which ignores this app's
 * network-security-config, so it can't verify Apple's certificate chain (Apple Root CA). The relay
 * fetches the video in-process, where that config applies, and streams it to MediaPlayer over
 * http://127.0.0.1, passing Range requests through so seeking and normal buffering still work.
 *
 * Only https URLs on apple.com are served, and only with the random per-start token in the path,
 * so other apps on the TV can't use it as a proxy. [stop] closes everything; the next [wrap] restarts it.
 */
object AppleRelay {
    private val lock = Any()
    private var server: ServerSocket? = null
    private var token = ""
    private val open = HashSet<Any>()   // client sockets and upstream connections, guarded by lock

    /** The URL to give MediaPlayer: via the relay for Apple's https hosts, unchanged otherwise. */
    fun wrap(url: String): String {
        if (!allowed(url)) return url
        val (port, tok) = synchronized(lock) {
            if (server == null) start()
            server!!.localPort to token
        }
        return "http://127.0.0.1:$port/$tok/v?u=" + URLEncoder.encode(url, "UTF-8")
    }

    /** Close the listener, all clients and all upstream downloads. Safe to repeat. */
    fun stop() {
        val toClose: List<Any>
        synchronized(lock) {
            runCatching { server?.close() }
            server = null
            token = ""
            toClose = open.toList()
            open.clear()
        }
        toClose.forEach { close(it) }
    }

    private fun allowed(url: String): Boolean {
        if (!url.startsWith("https://")) return false
        val host = runCatching { URL(url).host.lowercase() }.getOrNull() ?: return false
        return host == "apple.com" || host.endsWith(".apple.com")
    }

    private fun close(o: Any) {
        runCatching {
            when (o) {
                is Socket -> o.close()
                is HttpURLConnection -> o.disconnect()
            }
        }
    }

    private fun start() {
        val bytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val tok = bytes.joinToString("") { "%02x".format(it) }
        token = tok
        val s = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        server = s
        Thread({
            while (true) {
                val c = try { s.accept() } catch (e: Exception) { break }
                val tracked = synchronized(lock) { if (server === s) { open += c; true } else false }
                if (!tracked) { close(c); break }
                Thread({ handle(c, tok) }, "apple-relay-conn").apply { isDaemon = true }.start()
            }
        }, "apple-relay").apply { isDaemon = true }.start()
    }

    private fun handle(client: Socket, expectedToken: String) {
        var up: HttpURLConnection? = null
        try {
            client.soTimeout = 20_000
            val input = BufferedInputStream(client.getInputStream())
            val out = client.getOutputStream()

            val requestLine = readLine(input) ?: return
            var range: String? = null
            while (true) {
                val h = readLine(input) ?: break
                if (h.isEmpty()) break
                if (h.startsWith("range:", ignoreCase = true)) range = h.substring(6).trim()
            }
            val parts = requestLine.split(' ')
            val method = parts.getOrNull(0) ?: ""
            val target = parts.getOrNull(1) ?: ""
            if (method != "GET" && method != "HEAD") { reply(out, 405, "Method Not Allowed"); return }

            val prefix = "/$expectedToken/v?u="
            val upstreamUrl = if (expectedToken.isNotEmpty() && target.startsWith(prefix)) {
                runCatching { URLDecoder.decode(target.removePrefix(prefix).substringBefore('&'), "UTF-8") }.getOrNull()
            } else null
            if (upstreamUrl == null || !allowed(upstreamUrl)) { reply(out, 403, "Forbidden"); return }

            val u = URL(upstreamUrl).openConnection() as HttpURLConnection
            up = u
            val registered = synchronized(lock) { if (server != null) { open += u; true } else false }
            if (!registered) return
            u.requestMethod = method
            u.connectTimeout = 6_000
            u.readTimeout = 15_000
            u.instanceFollowRedirects = true
            // No transparent gzip: it would drop Content-Length and break MediaPlayer's range requests.
            u.setRequestProperty("Accept-Encoding", "identity")
            if (range != null) u.setRequestProperty("Range", range)
            val code = u.responseCode

            val head = StringBuilder("HTTP/1.1 $code ${if (code == 206) "Partial Content" else if (code == 200) "OK" else "Upstream"}\r\n")
            for (name in listOf("Content-Type", "Content-Length", "Content-Range")) {
                u.getHeaderField(name)?.let { head.append(name).append(": ").append(it).append("\r\n") }
            }
            head.append("Accept-Ranges: bytes\r\nConnection: close\r\n\r\n")
            out.write(head.toString().toByteArray(Charsets.ISO_8859_1))
            out.flush()
            if (method == "HEAD") return

            val body = (if (code >= 400) u.errorStream else u.inputStream) ?: return
            body.use { src ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = src.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)   // IOException here = MediaPlayer went away
                }
            }
            out.flush()
        } catch (e: Exception) {
            // Client disconnected, upstream failed or stop() closed us: nothing to report.
        } finally {
            up?.let { u -> synchronized(lock) { open -= u }; runCatching { u.disconnect() } }
            synchronized(lock) { open -= client }
            runCatching { client.close() }
        }
    }

    private fun reply(out: OutputStream, code: Int, text: String) {
        out.write("HTTP/1.1 $code $text\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
        out.flush()
    }

    /** One CRLF- or LF-terminated header line, or null at end of stream. */
    private fun readLine(input: BufferedInputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b < 0) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) return sb.toString().trimEnd('\r')
            if (sb.length > 8192) return null
            sb.append(b.toChar())
        }
    }
}
