package com.bishalaryal.nodepocket

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Semaphore
import kotlin.concurrent.thread

/**
 * Tiny guard proxy between the public tunnel and the user's Node server.
 * Pure java.net (no Android, no dependency) so it is host-testable; it runs
 * in the app process, not the guest, so state/log are direct and stopping
 * is immediate. Each HTTP request is parsed and gated individually (the
 * tunnel may reuse origin connections, so per-connection gating would let
 * later visitors bypass the password). WebSocket upgrades are passed
 * through as a raw pipe after the gate check.
 *
 * Limits: header block 64 KB, request body 25 MB, 32 concurrent visitors,
 * 600 requests/minute overall, password attempts 10/minute.
 */
class GuardProxy(
    private val upstreamPort: Int,
    private val password: String?,
    private val onVisitor: (String) -> Unit
) {
    @Volatile var port: Int = 0
        private set
    @Volatile var requestCount: Int = 0
        private set
    val visitorLog = CopyOnWriteArrayList<String>()

    private var serverSocket: ServerSocket? = null
    @Volatile private var running = false
    @Volatile private var stoppedPage = false
    private val sessionToken: String = run {
        val b = ByteArray(24); SecureRandom().nextBytes(b)
        b.joinToString("") { "%02x".format(it) }
    }
    private val permits = Semaphore(32)
    private val requestTimes = CopyOnWriteArrayList<Long>()
    private val loginTimes = CopyOnWriteArrayList<Long>()

    fun start(): Int {
        val ss = ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
        serverSocket = ss
        port = ss.localPort
        running = true
        thread(name = "guard-accept") {
            while (running) {
                try {
                    val client = ss.accept()
                    if (!permits.tryAcquire()) {
                        thread { simpleResponse(client, 503, "Too many visitors right now. Try again in a moment.") }
                        continue
                    }
                    thread(name = "guard-conn") {
                        try { handle(client) } catch (e: Exception) { /* visitor went away */ }
                        finally {
                            permits.release()
                            try { client.close() } catch (e: Exception) {}
                        }
                    }
                } catch (e: Exception) {
                    if (running) Thread.sleep(100)
                }
            }
        }
        return port
    }

    /** Serve a clean "sharing stopped" page briefly, then close fully. */
    fun stop() {
        stoppedPage = true
        thread {
            Thread.sleep(2500)
            running = false
            try { serverSocket?.close() } catch (e: Exception) {}
        }
    }

    fun closeNow() {
        running = false
        try { serverSocket?.close() } catch (e: Exception) {}
    }

    // ------------------------------------------------------------ handling

    private class Request(
        val method: String, val path: String, val version: String,
        val headers: LinkedHashMap<String, String>
    ) {
        fun header(name: String): String? =
            headers.entries.firstOrNull { it.key.equals(name, true) }?.value
    }

    private fun handle(client: Socket) {
        client.soTimeout = 30000
        val input = BufferedInputStream(client.getInputStream())
        val output = BufferedOutputStream(client.getOutputStream())
        val req = readRequest(input) ?: return

        if (stoppedPage) {
            writeSimple(output, 410, "Sharing stopped",
                "The owner stopped sharing this website. The link no longer works.")
            return
        }
        if (!rateOk(requestTimes, 600)) {
            writeSimple(output, 429, "Too many requests",
                "This phone is receiving too many requests. Try again in a minute.")
            return
        }

        val pathOnly = req.path.substringBefore('?')
        if (password != null && pathOnly == UNLOCK_PATH) {
            handleUnlock(req, input, output)
            return
        }
        if (password != null && !hasSession(req)) {
            // Drain a small body so the connection ends cleanly.
            writePasswordPage(output, wrong = false)
            return
        }

        requestCount++
        val stamp = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        val line = "$stamp  ${req.method} $pathOnly"
        visitorLog.add(line)
        while (visitorLog.size > 100) visitorLog.removeAt(0)
        onVisitor(line)

        if (req.header("Upgrade")?.contains("websocket", true) == true) {
            proxyWebSocket(req, input, client)
        } else {
            proxyHttp(req, input, output)
        }
    }

    private fun hasSession(req: Request): Boolean {
        val cookie = req.header("Cookie") ?: return false
        return cookie.split(';').any {
            it.trim() == "$COOKIE_NAME=$sessionToken"
        }
    }

    private fun handleUnlock(req: Request, input: InputStream, output: OutputStream) {
        if (req.method != "POST") { writePasswordPage(output, wrong = false); return }
        if (!rateOk(loginTimes, 10)) {
            writeSimple(output, 429, "Too many tries",
                "Too many password tries. Wait a minute and try again.")
            return
        }
        val body = readBody(input, req, 4096)
        val given = String(body, Charsets.UTF_8)
            .split('&').firstOrNull { it.startsWith("password=") }
            ?.removePrefix("password=")
            ?.let { java.net.URLDecoder.decode(it, "UTF-8") } ?: ""
        val ok = MessageDigest.isEqual(
            given.toByteArray(Charsets.UTF_8),
            (password ?: "").toByteArray(Charsets.UTF_8)
        )
        if (ok) {
            val head = "HTTP/1.1 303 See Other\r\nLocation: /\r\n" +
                "Set-Cookie: $COOKIE_NAME=$sessionToken; Path=/; HttpOnly; " +
                "SameSite=Lax; Secure; Max-Age=86400\r\nContent-Length: 0\r\n" +
                "Connection: close\r\n\r\n"
            output.write(head.toByteArray(Charsets.US_ASCII)); output.flush()
        } else {
            writePasswordPage(output, wrong = true)
        }
    }

    private fun rateOk(times: CopyOnWriteArrayList<Long>, perMinute: Int): Boolean {
        val now = System.currentTimeMillis()
        times.removeAll { now - it > 60000 }
        if (times.size >= perMinute) return false
        times.add(now)
        return true
    }

    // ------------------------------------------------------------ proxying

    private fun proxyHttp(req: Request, input: InputStream, output: OutputStream) {
        val body = try {
            readBody(input, req, MAX_BODY)
        } catch (e: BodyTooLarge) {
            writeSimple(output, 413, "Upload too large",
                "This phone accepts uploads up to 25 MB through the public link.")
            return
        }
        val upstream = try {
            Socket("127.0.0.1", upstreamPort).apply { soTimeout = 60000 }
        } catch (e: Exception) {
            writeSimple(output, 502, "Website not answering",
                "The website on the owner's phone is not answering right now.")
            return
        }
        upstream.use { up ->
            val upOut = BufferedOutputStream(up.getOutputStream())
            val upIn = BufferedInputStream(up.getInputStream())
            val head = StringBuilder()
            head.append("${req.method} ${req.path} HTTP/1.1\r\n")
            for ((k, v) in req.headers) {
                if (k.equals("Connection", true) || k.equals("Content-Length", true) ||
                    k.equals("Transfer-Encoding", true) || k.equals("Keep-Alive", true) ||
                    k.equals("Proxy-Connection", true)
                ) continue
                // Never leak the guard session cookie to the user's app.
                val value = if (k.equals("Cookie", true)) stripGuardCookie(v) else v
                if (value.isEmpty()) continue
                head.append("$k: $value\r\n")
            }
            head.append("Content-Length: ${body.size}\r\n")
            head.append("Connection: close\r\n\r\n")
            upOut.write(head.toString().toByteArray(Charsets.US_ASCII))
            upOut.write(body)
            upOut.flush()

            val respHead = readHeaderBlock(upIn) ?: run {
                writeSimple(output, 502, "Website not answering",
                    "The website on the owner's phone closed the connection.")
                return
            }
            val respLines = respHead.split("\r\n")
            val statusLine = respLines.first()
            val respHeaders = parseHeaders(respLines.drop(1))
            val outHead = StringBuilder()
            outHead.append(statusLine).append("\r\n")
            var chunked = false
            var length: Long? = null
            for ((k, v) in respHeaders) {
                when {
                    k.equals("Transfer-Encoding", true) -> chunked = v.contains("chunked", true)
                    k.equals("Content-Length", true) -> length = v.toLongOrNull()
                    k.equals("Connection", true) || k.equals("Keep-Alive", true) -> {}
                    else -> outHead.append("$k: $v\r\n")
                }
            }
            val statusCode = statusLine.split(' ').getOrNull(1)?.toIntOrNull() ?: 0
            val noBody = req.method == "HEAD" || statusCode == 204 ||
                statusCode == 304 || statusCode in 100..199
            if (chunked && !noBody) {
                outHead.append("Transfer-Encoding: chunked\r\n")
                outHead.append("Connection: close\r\n\r\n")
                output.write(outHead.toString().toByteArray(Charsets.US_ASCII))
                copyChunked(upIn, output)
            } else {
                val n = if (noBody) 0 else (length ?: -1)
                if (n >= 0) outHead.append("Content-Length: $n\r\n")
                outHead.append("Connection: close\r\n\r\n")
                output.write(outHead.toString().toByteArray(Charsets.US_ASCII))
                if (n > 0) copyN(upIn, output, n)
                else if (n < 0 && !noBody) copyAll(upIn, output)
            }
            output.flush()
        }
    }

    private fun proxyWebSocket(req: Request, input: InputStream, client: Socket) {
        val upstream = try {
            Socket("127.0.0.1", upstreamPort)
        } catch (e: Exception) {
            writeSimple(BufferedOutputStream(client.getOutputStream()), 502,
                "Website not answering", "The website on the owner's phone is not answering.")
            return
        }
        upstream.use { up ->
            val upOut = up.getOutputStream()
            val head = StringBuilder()
            head.append("${req.method} ${req.path} HTTP/1.1\r\n")
            for ((k, v) in req.headers) {
                val value = if (k.equals("Cookie", true)) stripGuardCookie(v) else v
                if (value.isEmpty()) continue
                head.append("$k: $value\r\n")
            }
            head.append("\r\n")
            upOut.write(head.toString().toByteArray(Charsets.US_ASCII))
            upOut.flush()
            val clientOut = client.getOutputStream()
            val upIn = up.getInputStream()
            val t = thread {
                try { copyAll(input, upOut) } catch (e: Exception) {}
                try { up.close() } catch (e: Exception) {}
            }
            try { copyAll(upIn, clientOut) } catch (e: Exception) {}
            try { client.close() } catch (e: Exception) {}
            t.join(2000)
        }
    }

    private fun stripGuardCookie(cookie: String): String =
        cookie.split(';').map { it.trim() }
            .filter { !it.startsWith("$COOKIE_NAME=") }
            .joinToString("; ")

    // -------------------------------------------------------------- parsing

    private class BodyTooLarge : Exception()

    private fun readRequest(input: InputStream): Request? {
        val block = readHeaderBlock(input) ?: return null
        val lines = block.split("\r\n")
        val parts = lines.first().split(' ')
        if (parts.size < 2) return null
        return Request(parts[0], parts[1], parts.getOrElse(2) { "HTTP/1.1" },
            parseHeaders(lines.drop(1)))
    }

    private fun parseHeaders(lines: List<String>): LinkedHashMap<String, String> {
        val map = LinkedHashMap<String, String>()
        for (line in lines) {
            val idx = line.indexOf(':')
            if (idx <= 0) continue
            val k = line.substring(0, idx).trim()
            val v = line.substring(idx + 1).trim()
            map[k] = if (map.containsKey(k)) map[k] + ", " + v else v
        }
        return map
    }

    /** Reads until CRLFCRLF (or LFLF). Returns header text without terminator. */
    private fun readHeaderBlock(input: InputStream): String? {
        val buf = ByteArrayOutputStream()
        val tail = ArrayDeque<Int>()
        while (buf.size() < 64 * 1024) {
            val b = input.read()
            if (b < 0) return if (buf.size() == 0) null else buf.toString("US-ASCII")
            buf.write(b)
            tail.addLast(b)
            if (tail.size > 4) tail.removeFirst()
            val t = tail.toList()
            if (t == listOf('\r'.code, '\n'.code, '\r'.code, '\n'.code)) break
            if (t.size >= 2 && t[t.size - 2] == '\n'.code && t[t.size - 1] == '\n'.code) break
        }
        var text = buf.toString("US-ASCII")
        text = text.removeSuffix("\r\n\r\n").removeSuffix("\n\n")
            .removeSuffix("\r\n").removeSuffix("\n")
        return text.replace("\n", "\r\n").replace("\r\r\n", "\r\n")
    }

    private fun readBody(input: InputStream, req: Request, cap: Int): ByteArray {
        val out = ByteArrayOutputStream()
        if (req.header("Transfer-Encoding")?.contains("chunked", true) == true) {
            while (true) {
                val sizeLine = readLine(input) ?: break
                val size = sizeLine.trim().substringBefore(';').toIntOrNull(16) ?: break
                if (size == 0) {
                    // trailers until blank line
                    while (true) {
                        val l = readLine(input)
                        if (l.isNullOrEmpty()) break
                    }
                    break
                }
                if (out.size() + size > cap) throw BodyTooLarge()
                copyN(input, out, size.toLong())
                readLine(input) // trailing CRLF
            }
        } else {
            val length = req.header("Content-Length")?.toLongOrNull() ?: 0
            if (length > cap) throw BodyTooLarge()
            if (length > 0) copyN(input, out, length)
        }
        return out.toByteArray()
    }

    private fun readLine(input: InputStream): String? {
        val buf = ByteArrayOutputStream()
        while (buf.size() < 8192) {
            val b = input.read()
            if (b < 0) return if (buf.size() == 0) null else buf.toString("US-ASCII")
            if (b == '\n'.code) break
            if (b != '\r'.code) buf.write(b)
        }
        return buf.toString("US-ASCII")
    }

    private fun copyN(input: InputStream, output: OutputStream, n: Long) {
        val buf = ByteArray(32 * 1024)
        var left = n
        while (left > 0) {
            val r = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
            if (r < 0) break
            output.write(buf, 0, r)
            left -= r
        }
        output.flush()
    }

    private fun copyAll(input: InputStream, output: OutputStream) {
        val buf = ByteArray(32 * 1024)
        while (true) {
            val r = input.read(buf)
            if (r < 0) break
            output.write(buf, 0, r)
            output.flush()
        }
    }

    private fun copyChunked(input: InputStream, output: OutputStream) {
        while (true) {
            val sizeLine = readLine(input) ?: return
            val size = sizeLine.trim().substringBefore(';').toIntOrNull(16) ?: return
            output.write((sizeLine.trim() + "\r\n").toByteArray(Charsets.US_ASCII))
            if (size == 0) {
                // trailers
                while (true) {
                    val l = readLine(input) ?: break
                    output.write((l + "\r\n").toByteArray(Charsets.US_ASCII))
                    if (l.isEmpty()) break
                }
                output.flush()
                return
            }
            copyN(input, output, size.toLong())
            val crlf = ByteArray(2)
            var got = 0
            while (got < 2) {
                val r = input.read(crlf, got, 2 - got)
                if (r < 0) break
                got += r
            }
            output.write(crlf, 0, got)
            output.flush()
        }
    }

    // ---------------------------------------------------------------- pages

    private fun simpleResponse(client: Socket, code: Int, message: String) {
        try {
            writeSimple(BufferedOutputStream(client.getOutputStream()),
                code, "Please wait", message)
        } catch (e: Exception) {}
        try { client.close() } catch (e: Exception) {}
    }

    private fun writeSimple(output: OutputStream, code: Int, title: String, message: String) {
        val html = page(title, "<p>$message</p>")
        writeHtml(output, code, html)
    }

    private fun writePasswordPage(output: OutputStream, wrong: Boolean) {
        val note = if (wrong) "<p class=\"err\">Wrong password. Try again.</p>" else ""
        val html = page(
            "Password needed",
            "<p>This website is shared from a phone with NodePocket and is " +
                "protected by a password.</p>$note" +
                "<form method=\"POST\" action=\"$UNLOCK_PATH\">" +
                "<input type=\"password\" name=\"password\" placeholder=\"Password\" " +
                "autocomplete=\"current-password\" autofocus>" +
                "<button type=\"submit\">Open website</button></form>"
        )
        writeHtml(output, 401, html)
    }

    private fun page(title: String, body: String): String =
        "<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"utf-8\">" +
            "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">" +
            "<title>$title</title><style>" +
            "body{font-family:system-ui,sans-serif;margin:0;padding:32px 20px;" +
            "background:#fff;color:#111}" +
            "main{max-width:420px;margin:8vh auto}" +
            "h1{font-size:22px}p{color:#444;line-height:1.5}" +
            ".err{color:#b91c1c}input{width:100%;box-sizing:border-box;padding:14px;" +
            "font-size:16px;border:1px solid #ccc;border-radius:12px;margin:12px 0}" +
            "button{width:100%;padding:14px;font-size:16px;border:0;border-radius:12px;" +
            "background:#111;color:#fff}" +
            "</style></head><body><main><h1>$title</h1>$body</main></body></html>"

    private fun writeHtml(output: OutputStream, code: Int, html: String) {
        val bytes = html.toByteArray(Charsets.UTF_8)
        val reason = when (code) {
            401 -> "Unauthorized"; 410 -> "Gone"; 413 -> "Payload Too Large"
            429 -> "Too Many Requests"; 502 -> "Bad Gateway"; 503 -> "Service Unavailable"
            else -> "OK"
        }
        val head = "HTTP/1.1 $code $reason\r\nContent-Type: text/html; charset=utf-8\r\n" +
            "Content-Length: ${bytes.size}\r\nConnection: close\r\n" +
            "Cache-Control: no-store\r\n\r\n"
        output.write(head.toByteArray(Charsets.US_ASCII))
        output.write(bytes)
        output.flush()
    }

    companion object {
        const val UNLOCK_PATH = "/__nodepocket_unlock"
        const val COOKIE_NAME = "nodepocket_share"
        const val MAX_BODY = 25 * 1024 * 1024
    }
}
