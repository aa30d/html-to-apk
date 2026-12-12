package dev.folio.shared

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** A per-viewer, capability-URL, loopback-only static server. No Android or third-party code. */
class LocalServer(private val root: File, val network: Boolean, private val cors: Boolean, private val entryOnly: String? = null) : AutoCloseable {
    private val token = UUID.randomUUID().toString()
    private val socket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
    private val workers = ThreadPoolExecutor(2, 4, 20, TimeUnit.SECONDS, ArrayBlockingQueue(24))
    val origin = "http://127.0.0.1:${socket.localPort}"
    val base = "$origin/$token/"
    @Volatile private var closed = false

    init {
        Thread({
            while (!closed) {
                try {
                    val client = socket.accept()
                    try { workers.execute { handle(client) } } catch (_: Exception) { client.close() }
                } catch (_: Exception) { if (!closed) close() }
            }
        }, "Folio-localhost").apply { isDaemon = true; start() }
    }
    fun url(path: String): String = base + path.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }

    private fun handle(client: Socket) {
        client.use { s ->
            try {
                s.soTimeout = 10_000
                val input = BufferedInputStream(s.getInputStream())
                val line = readLine(input) ?: return
                val parts = line.split(' ')
                if (parts.size != 3) { reply(s, 400, "Bad request"); return }
                val method = parts[0]
                val headers = mutableMapOf<String, String>()
                var headerBytes = 0
                while (true) {
                    val h = readLine(input) ?: return
                    headerBytes += h.length
                    if (headerBytes > 16_384) { reply(s, 431, "Headers too large"); return }
                    if (h.isEmpty()) break
                    val i = h.indexOf(':'); if (i > 0) headers[h.substring(0,i).lowercase()] = h.substring(i+1).trim()
                }
                // Stops DNS-rebinding through arbitrary Host headers; token prevents drive-by access.
                if (headers["host"] != "127.0.0.1:${socket.localPort}") { reply(s, 403, "Invalid host"); return }
                if (method != "GET" && method != "HEAD") { reply(s, 405, "Read-only server"); return }
                val uri = URI(parts[1])
                if (uri.isAbsolute || !uri.rawPath.startsWith("/$token/")) { reply(s, 404, "Not found"); return }
                val relative = URLDecoder.decode(uri.rawPath.removePrefix("/$token/"), "UTF-8")
                if (relative == "__folio_proxy") {
                    if (!network || !cors || (headers["origin"] != null && headers["origin"] != origin)) { reply(s, 403, "Proxy disabled"); return }
                    val target = uri.rawQuery?.split('&')?.firstOrNull { it.startsWith("url=") }?.substringAfter('=')?.let { URLDecoder.decode(it,"UTF-8") }
                    if (target == null) { reply(s, 400, "Missing URL"); return }
                    proxy(s, target, method == "HEAD"); return
                }
                val file = safeFile(root, relative)
                if (file == null || !file.isFile) { reply(s, 404, "Not found"); return }
                val mime = mime(file.extension)
                if (file.extension.lowercase() in setOf("html", "htm")) {
                    if (entryOnly != null && file != safeFile(root, entryOnly)) { reply(s, 403, "Open this page from the library to apply its own permissions"); return }
                    require(file.length() <= 8 * 1024 * 1024) { "HTML is larger than 8 MB" }
                    val source = file.readText()
                    val injection = if (network && cors) "<script>${proxyScript()}</script>" else ""
                    // Inject before author scripts, preserving an initial doctype for standards mode.
                    val match = Regex("(?is)^\\s*<!doctype[^>]*>").find(source)
                    val html = if (match != null) source.substring(0,match.range.last+1) + injection + source.substring(match.range.last+1) else injection + source
                    val bytes = html.toByteArray()
                    response(s,200,mime,bytes.size.toLong(), mapOf("Content-Security-Policy" to policy()))
                    if (method != "HEAD") s.getOutputStream().write(bytes)
                } else {
                    response(s,200,mime,file.length())
                    if (method != "HEAD") file.inputStream().use { it.copyTo(s.getOutputStream()) }
                }
                s.getOutputStream().flush()
            } catch (_: Exception) { runCatching { reply(s, 502, "Unable to serve this resource") } }
        }
    }
    private fun policy(): String {
        val external = if(network) " https: http:" else ""
        return "default-src 'self' data: blob:$external; script-src 'self' 'unsafe-inline' 'unsafe-eval' blob:$external; style-src 'self' 'unsafe-inline'$external; connect-src 'self'$external; worker-src 'none'; object-src 'none'; base-uri 'self'; frame-ancestors 'self'"
    }
    private fun proxyScript(): String = """
        (()=>{
          const nativeFetch=window.fetch.bind(window), prefix=${quote(base + "__folio_proxy?url=")};
          function target(url,method){const u=new URL(url,location.href);if(u.origin===location.origin)return url;if(!['http:','https:'].includes(u.protocol))return url;if(!['GET','HEAD'].includes(method.toUpperCase()))throw new TypeError('Folio CORS proxy is read-only (GET/HEAD)');return prefix+encodeURIComponent(u.href)}
          window.fetch=(input,init)=>{const r=new Request(input,init),u=target(r.url,r.method);return u===r.url?nativeFetch(input,init):nativeFetch(u,{method:r.method,credentials:'omit',signal:r.signal})};
          const open=XMLHttpRequest.prototype.open;XMLHttpRequest.prototype.open=function(method,url,...rest){return open.call(this,method,target(url,method),...rest)};
        })();
    """.trimIndent()
    private fun proxy(s: Socket, target: String, head: Boolean) {
        var url = URL(target)
        repeat(6) { redirect ->
            require(url.protocol in setOf("http", "https") && url.userInfo == null) { "HTTP(S) URLs only" }
            val addresses = InetAddress.getAllByName(url.host)
            require(addresses.isNotEmpty() && addresses.none { it.isAnyLocalAddress || it.isLoopbackAddress || it.isLinkLocalAddress || it.isSiteLocalAddress || it.isMulticastAddress || (it.address.size == 16 && (it.address[0].toInt() and 0xfe) == 0xfc) }) { "Private network targets are not supported by the proxy" }
            val conn = url.openConnection() as HttpURLConnection
            try {
                conn.instanceFollowRedirects = false; conn.connectTimeout = 10_000; conn.readTimeout = 15_000
                conn.requestMethod = if(head) "HEAD" else "GET"
                conn.setRequestProperty("Accept", "*/*")
                val code = conn.responseCode
                if (code in setOf(301,302,303,307,308)) { require(redirect < 5); url = URL(url,conn.getHeaderField("Location") ?: error("Missing redirect location")); return@repeat }
                require(code in 100..599) { "Invalid upstream response" }
                val type = conn.contentType?.substringBefore(';')?.trim()?.takeIf { it.matches(Regex("[a-zA-Z0-9!#$&^_.+-]+/[a-zA-Z0-9!#$&^_.+-]+")) } ?: "application/octet-stream"
                val stream = if(code >= 400) conn.errorStream else conn.inputStream
                val bytes = if(head) byteArrayOf() else stream?.use { limitedRead(it,8 * 1024 * 1024) } ?: byteArrayOf()
                // Never forward cookies, credentials, executable response headers, or upstream redirects.
                response(s,code,type,bytes.size.toLong(), mapOf("Content-Security-Policy" to "sandbox; default-src 'none'", "Content-Disposition" to "inline"))
                if(!head) s.getOutputStream().write(bytes)
                return
            } finally { conn.disconnect() }
        }
    }
    private fun response(s: Socket, code: Int, type: String, length: Long, extra: Map<String,String> = emptyMap()) {
        val header = buildString {
            append("HTTP/1.1 $code Response\r\nContent-Type: $type\r\nContent-Length: $length\r\nConnection: close\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nReferrer-Policy: no-referrer\r\n")
            extra.forEach { (k,v) -> append("$k: $v\r\n") }; append("\r\n")
        }
        s.getOutputStream().write(header.toByteArray(Charsets.ISO_8859_1))
    }
    private fun reply(s: Socket, code: Int, message: String) { val bytes=message.toByteArray();response(s,code,"text/plain; charset=utf-8",bytes.size.toLong());s.getOutputStream().write(bytes) }
    override fun close() { if(closed)return;closed=true;runCatching { socket.close() };workers.shutdownNow() }
    companion object {
        fun safeFile(root: File, relative: String): File? {
            if(relative.contains('\u0000') || relative.contains('\\')) return null
            val base=root.canonicalFile;val file=File(base,relative).canonicalFile
            return file.takeIf { it.path.startsWith(base.path + File.separator) }
        }
        fun limitedRead(input: InputStream, max: Int): ByteArray { val out=ByteArrayOutputStream();val buf=ByteArray(8192);while(true){val n=input.read(buf);if(n<0)break;require(out.size()+n<=max){"Resource exceeds size limit"};out.write(buf,0,n)};return out.toByteArray() }
        private fun readLine(input: InputStream): String? { val out=ByteArrayOutputStream();while(out.size()<8192){val b=input.read();if(b<0)return null;if(b==10)return out.toString("ISO-8859-1").removeSuffix("\r");out.write(b)};error("Request line too long") }
        private fun quote(value: String) = "\"" + value.replace("\\","\\\\").replace("\"","\\\"") + "\""
        private fun mime(ext: String) = when(ext.lowercase()) {
            "html","htm" -> "text/html; charset=utf-8"; "js","mjs" -> "text/javascript; charset=utf-8"; "css" -> "text/css; charset=utf-8"; "json","map" -> "application/json"; "png" -> "image/png"; "jpg","jpeg" -> "image/jpeg"; "svg" -> "image/svg+xml"; "webp" -> "image/webp"; "gif" -> "image/gif"; "ico" -> "image/x-icon"; "woff" -> "font/woff"; "woff2" -> "font/woff2"; "ttf" -> "font/ttf"; "mp3" -> "audio/mpeg"; "mp4" -> "video/mp4"; "wasm" -> "application/wasm"; "txt" -> "text/plain; charset=utf-8"; else -> "application/octet-stream"
        }
    }
}
