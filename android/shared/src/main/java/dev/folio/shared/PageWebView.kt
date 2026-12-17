package dev.folio.shared

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.MimeTypeMap
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.ByteArrayInputStream
import java.io.File

/** Imported content never shares a WebView or JavaScript bridge with the trusted app UI. */
@SuppressLint("SetJavaScriptEnabled")
object PageWebView {
    fun create(activity: PageActivity, root: File, entry: String, network: Boolean, server: LocalServer? = null, onLocalNavigate: ((String) -> Boolean)? = null): WebView {
        val base = server?.base ?: "https://app.folio.invalid/content/"
        val origin = Uri.parse(base)
        return WebView(activity).apply {
            setBackgroundColor(Color.WHITE)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.setSupportMultipleWindows(false)
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.setGeolocationEnabled(false)
            if (Build.VERSION.SDK_INT >= 21) {
                settings.mixedContentMode = if (network) WebSettings.MIXED_CONTENT_ALWAYS_ALLOW else WebSettings.MIXED_CONTENT_NEVER_ALLOW
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
            }
            // Android 8+ Safe Browsing remains enabled. Camera/mic/geolocation denied.
            if (Build.VERSION.SDK_INT >= 26) settings.safeBrowsingEnabled = true
            webChromeClient = object : WebChromeClient() {
                override fun onPermissionRequest(request: PermissionRequest) { request.deny() }
                override fun onShowFileChooser(view: WebView, filePathCallback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean =
                    activity.chooseFile(params.acceptTypes, params.mode == FileChooserParams.MODE_OPEN_MULTIPLE, filePathCallback)
                // Android 4.x WebViews call these hidden platform methods; they are absent from the public SDK.
                fun openFileChooser(uploadMsg: ValueCallback<Uri>, acceptType: String, capture: String) { activity.chooseFileLegacy(acceptType, uploadMsg) }
                fun openFileChooser(uploadMsg: ValueCallback<Uri>, acceptType: String) { activity.chooseFileLegacy(acceptType, uploadMsg) }
                fun openFileChooser(uploadMsg: ValueCallback<Uri>) { activity.chooseFileLegacy(null, uploadMsg) }
            }
            webViewClient = object : WebViewClient() {
                private fun local(uri: Uri) = uri.scheme == origin.scheme && uri.host == origin.host && uri.port == origin.port && uri.encodedPath.orEmpty().startsWith(origin.encodedPath.orEmpty())
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val uri=request.url
                    if (request.isForMainFrame && local(uri) && onLocalNavigate != null) {
                        val relative = Uri.decode(uri.encodedPath.orEmpty().removePrefix(origin.encodedPath.orEmpty()))
                        if (relative != entry && onLocalNavigate(relative)) return true
                    }
                    // Never hand untrusted intent:, file:, content:, or custom schemes to Android.
                    if (uri.scheme !in setOf("https", "http", "about")) return true
                    return !network && !local(uri) && uri.toString() != "about:blank"
                }
                override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean {
                    val uri = Uri.parse(url)
                    if (uri.scheme !in setOf("https", "http", "about")) return true
                    return !network && !local(uri) && url != "about:blank"
                }
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    if(local(request.url)) {
                        if(server != null) return null
                        val relative = Uri.decode(request.url.encodedPath.orEmpty().removePrefix(origin.encodedPath.orEmpty()))
                        val file = LocalServer.safeFile(root, relative) ?: return denied()
                        if(!file.isFile || request.method !in setOf("GET","HEAD"))return denied()
                        val mime = mimeOf(file.extension)
                        val external = if(network) " https: http:" else ""
                        val policy = "default-src 'self' data: blob:$external; script-src 'self' 'unsafe-inline' 'unsafe-eval' blob:$external; style-src 'self' 'unsafe-inline'$external; object-src 'none'; worker-src 'none'; connect-src 'self'$external; frame-ancestors 'self'; base-uri 'self'"
                        return WebResourceResponse(mime,"UTF-8",200,"OK",mapOf("Content-Security-Policy" to policy,"Cache-Control" to "no-store","X-Content-Type-Options" to "nosniff"), if(request.method=="HEAD") ByteArrayInputStream(byteArrayOf()) else file.inputStream())
                    }
                    if(!network) return denied()
                    return null
                }
                // Android 4.0–4.4: only the String-based hooks exist; response headers (and with them
                // CSP) are unavailable there, so HTML gets a <meta http-equiv> policy instead.
                override fun shouldInterceptRequest(view: WebView, url: String): WebResourceResponse? {
                    if (server != null) return null
                    val uri = Uri.parse(url)
                    if (!local(uri)) return if (network) null else denied()
                    val relative = Uri.decode(uri.encodedPath.orEmpty().removePrefix(origin.encodedPath.orEmpty()))
                    val file = LocalServer.safeFile(root, relative) ?: return denied()
                    if (!file.isFile) return denied()
                    val mime = mimeOf(file.extension)
                    val html = file.extension.lowercase() in setOf("html", "htm")
                    if (html && file.length() <= 8 * 1024 * 1024) {
                        val external = if (network) " https: http:" else ""
                        val policy = "default-src 'self' data: blob:$external; script-src 'self' 'unsafe-inline' 'unsafe-eval' blob:$external; style-src 'self' 'unsafe-inline'$external; object-src 'none'; worker-src 'none'; connect-src 'self'$external; base-uri 'self'"
                        return WebResourceResponse(mime, "UTF-8", ByteArrayInputStream(withMetaCsp(file.readBytes(), policy)))
                    }
                    return WebResourceResponse(mime, "UTF-8", file.inputStream())
                }
            }
            setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
                activity.startDownload(this, root, base, network, url, userAgent, contentDisposition, mimeType)
            }
            loadUrl(server?.url(entry) ?: base + entry.split('/').joinToString("/") { Uri.encode(it) })
        }
    }
    private fun mimeOf(extension: String) = when(extension.lowercase()) {
        "html","htm" -> "text/html"; "js","mjs" -> "text/javascript"; "css" -> "text/css"; "json" -> "application/json"; "svg" -> "image/svg+xml"; "wasm" -> "application/wasm"; else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension.lowercase()) ?: "application/octet-stream"
    }
    /** CSP headers cannot be set below API 21; inject an equivalent policy tag into HTML instead. */
    private fun withMetaCsp(html: ByteArray, policy: String): ByteArray {
        val text = html.toString(Charsets.UTF_8)
        val meta = "<meta http-equiv=\"Content-Security-Policy\" content=\"${policy.replace("\"", "&quot;")}\">"
        val head = Regex("(?i)<head[^>]*>").find(text)
        if (head != null) return (text.substring(0, head.range.last + 1) + meta + text.substring(head.range.last + 1)).toByteArray(Charsets.UTF_8)
        val doctype = Regex("(?is)^\\s*<!doctype[^>]*>").find(text)
        if (doctype != null) return (text.substring(0, doctype.range.last + 1) + meta + text.substring(doctype.range.last + 1)).toByteArray(Charsets.UTF_8)
        val htmlTag = Regex("(?i)<html[^>]*>").find(text)
        if (htmlTag != null) return (text.substring(0, htmlTag.range.last + 1) + meta + text.substring(htmlTag.range.last + 1)).toByteArray(Charsets.UTF_8)
        return (meta + text).toByteArray(Charsets.UTF_8)
    }
    /** Status-code constructor needs API 21; Android 4.x only has the plain (mime, encoding, data) form. */
    private fun denied(): WebResourceResponse {
        val body = ByteArrayInputStream("Network access is disabled for this page.".toByteArray())
        return if (Build.VERSION.SDK_INT >= 21) WebResourceResponse("text/plain","UTF-8",403,"Blocked",emptyMap(),body)
        else WebResourceResponse("text/plain","UTF-8",body)
    }
}

open class PageActivity : Activity() {
    protected var pageView: WebView? = null
    protected var localServer: LocalServer? = null
    protected val background = java.util.concurrent.Executors.newSingleThreadExecutor()
    private var chooseModern: ValueCallback<Array<Uri>>? = null
    private var chooseLegacy: ValueCallback<Uri>? = null
    private var pendingSave: Triple<String, String, ByteArray>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (android.os.Build.VERSION.SDK_INT >= 21) {
            window.statusBarColor = Color.rgb(246,248,240)
            window.navigationBarColor = Color.rgb(246,248,240)
        }
        if (android.os.Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(true)
    }

    /** WebView file chooser (API 21+). Returns true after the callback is scheduled exactly once. */
    fun chooseFile(acceptTypes: Array<String>?, multiple: Boolean, callback: ValueCallback<Array<Uri>>): Boolean {
        if (chooseModern != null || chooseLegacy != null) { callback.onReceiveValue(null); return true }
        chooseModern = callback
        if (!launchPicker(mimeTypesFrom(acceptTypes), multiple, REQUEST_CHOOSE)) { chooseModern = null; callback.onReceiveValue(null) }
        return true
    }
    /** WebView file chooser on Android 4.x (hidden platform callback). */
    fun chooseFileLegacy(acceptType: String?, callback: ValueCallback<Uri>): Boolean {
        if (chooseModern != null || chooseLegacy != null) { callback.onReceiveValue(null); return true }
        chooseLegacy = callback
        if (!launchPicker(mimeTypesFrom(acceptType?.split(',')?.toTypedArray()), false, REQUEST_CHOOSE_LEGACY)) { chooseLegacy = null; callback.onReceiveValue(null) }
        return true
    }
    private fun mimeTypesFrom(accept: Array<String>?): List<String> {
        val out = linkedSetOf<String>()
        accept?.forEach { spec ->
            spec.split(',').forEach { token ->
                val value = token.trim().lowercase()
                if (value.isEmpty()) return@forEach
                if (value.startsWith(".")) MimeTypeMap.getSingleton().getMimeTypeFromExtension(value.removePrefix("."))?.let { out.add(it) }
                else if (value.contains('/')) out.add(value)
            }
        }
        return out.toList()
    }
    private fun launchPicker(mimes: List<String>, multiple: Boolean, requestCode: Int): Boolean {
        val intent = if (android.os.Build.VERSION.SDK_INT >= 19) Intent(Intent.ACTION_OPEN_DOCUMENT) else Intent(Intent.ACTION_GET_CONTENT)
        intent.addCategory(Intent.CATEGORY_OPENABLE)
        intent.type = if (mimes.size == 1) mimes[0] else "*/*"
        if (mimes.size > 1) intent.putExtra(Intent.EXTRA_MIME_TYPES, mimes.toTypedArray())
        if (multiple && android.os.Build.VERSION.SDK_INT >= 18) intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        return try { startActivityForResult(intent, requestCode); true } catch (_: Exception) { false }
    }

    /** Resolve a page-initiated download to bytes, then let the user save it. */
    fun startDownload(web: WebView, root: File, base: String, network: Boolean, url: String, userAgent: String?, contentDisposition: String?, mimeType: String?) {
        background.execute {
            try {
                val name = sanitizeFilename(filenameFromDisposition(contentDisposition) ?: filenameFromUrl(url))
                when {
                    url.startsWith("data:") -> saveOnUi(name, mimeFromDataUrl(url) ?: guessMime(name, mimeType), decodeDataUrl(url))
                    url.startsWith("blob:") -> downloadBlob(web, url, name, mimeType)
                    url.startsWith(base) -> {
                        val relative = Uri.decode(url.substringBefore('?').substringBefore('#').removePrefix(base))
                        val file = LocalServer.safeFile(root, relative) ?: error("File not found / فایل پیدا نشد")
                        require(file.isFile) { "File not found / فایل پیدا نشد" }
                        saveOnUi(name, guessMime(name, mimeType), LocalServer.limitedRead(file.inputStream(), 50 * 1024 * 1024))
                    }
                    url.startsWith("http://") || url.startsWith("https://") -> {
                        require(network) { "Network access is disabled for this page. / دسترسی به شبکه برای این صفحه غیرفعال است." }
                        saveOnUi(name, guessMime(name, mimeType), fetchHttp(url, userAgent))
                    }
                    else -> error("This file cannot be downloaded / بارگیری این فایل ممکن نیست")
                }
            } catch (e: Exception) { toast(e.message ?: "Download failed / بارگیری ناموفق بود") }
        }
    }
    private fun downloadBlob(web: WebView, url: String, name: String, mimeType: String?) {
        if (android.os.Build.VERSION.SDK_INT < 19) { toast("Blob downloads need Android 5.0 or newer / بارگیری blob به اندروید ۵ یا جدیدتر نیاز دارد"); return }
        runOnUiThread {
            try {
                web.evaluateJavascript(blobScript(url)) { result ->
                    background.execute {
                        try {
                            val token = org.json.JSONTokener(result ?: "null").nextValue()
                            require(token is String) { "Unable to download this file / بارگیری این فایل ممکن نشد" }
                            saveOnUi(name, guessMime(name, mimeType), android.util.Base64.decode(token, android.util.Base64.DEFAULT))
                        } catch (e: Exception) { toast(e.message ?: "Download failed / بارگیری ناموفق بود") }
                    }
                }
            } catch (e: Exception) { toast(e.message ?: "Download failed / بارگیری ناموفق بود") }
        }
    }
    /** Synchronous XHR with x-user-defined keeps the result inside evaluateJavascript (API 19+). */
    private fun blobScript(url: String): String {
        val target = org.json.JSONObject.quote(url)
        return "(function(){try{var x=new XMLHttpRequest();x.open('GET',$target,false);" +
            "x.overrideMimeType('text/plain; charset=x-user-defined');x.send();" +
            "if(x.status!==200&&x.status!==0)return null;var t=x.responseText||'';" +
            "if(t.length>8388608)return null;var b=new Uint8Array(t.length);" +
            "for(var i=0;i<t.length;i++)b[i]=t.charCodeAt(i)&255;var s='';" +
            "for(var i=0;i<b.length;i+=32768){s+=String.fromCharCode.apply(null,b.subarray(i,i+32768))}" +
            "return btoa(s)}catch(e){return null}})()"
    }
    private fun fetchHttp(url: String, userAgent: String?): ByteArray {
        val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        try {
            conn.connectTimeout = 15_000; conn.readTimeout = 20_000; conn.instanceFollowRedirects = true
            if (!userAgent.isNullOrBlank()) conn.setRequestProperty("User-Agent", userAgent)
            val code = conn.responseCode
            require(code in 200..299) { "HTTP $code" }
            conn.inputStream.use { return LocalServer.limitedRead(it, 50 * 1024 * 1024) }
        } finally { conn.disconnect() }
    }
    private fun decodeDataUrl(url: String): ByteArray {
        val comma = url.indexOf(',')
        require(comma > 5) { "Invalid download / بارگیری نامعتبر" }
        val header = url.substring(5, comma)
        val payload = url.substring(comma + 1)
        return if (header.contains(";base64")) android.util.Base64.decode(payload, android.util.Base64.DEFAULT)
        else Uri.decode(payload).toByteArray(Charsets.UTF_8)
    }
    private fun mimeFromDataUrl(url: String): String? =
        url.substring(5, url.indexOf(',').coerceAtLeast(5)).substringBefore(';').takeIf { it.contains('/') }
    private fun filenameFromDisposition(value: String?): String? {
        if (value.isNullOrBlank()) return null
        Regex("filename\\*\\s*=\\s*[^']*''([^;]+)", RegexOption.IGNORE_CASE).find(value)?.let { return Uri.decode(it.groupValues[1].trim().trim('"')) }
        Regex("filename\\s*=\\s*([^;]+)", RegexOption.IGNORE_CASE).find(value)?.let { return it.groupValues[1].trim().trim('"') }
        return null
    }
    private fun filenameFromUrl(url: String): String =
        try { Uri.parse(url).lastPathSegment?.let { Uri.decode(it) }.orEmpty() } catch (_: Exception) { "" }
    private fun sanitizeFilename(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().trim('.').take(100).ifEmpty { "download" }
    private fun guessMime(name: String, declared: String?): String {
        val clean = declared?.substringBefore(';')?.trim()
        if (clean != null && clean.contains('/') && clean != "application/octet-stream") return clean
        val extension = name.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "application/octet-stream"
    }
    private fun saveOnUi(name: String, mime: String, bytes: ByteArray) {
        runOnUiThread { saveDownload(name, mime, bytes) }
    }
    /** API 19+: system save picker. Older versions: app-visible Download folder, no storage permission. */
    private fun saveDownload(name: String, mime: String, bytes: ByteArray) {
        pendingSave = Triple(name, mime, bytes)
        if (android.os.Build.VERSION.SDK_INT >= 19) {
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType(if (mime.contains('/')) mime else "application/octet-stream")
                .putExtra(Intent.EXTRA_TITLE, name)
            try { startActivityForResult(intent, REQUEST_SAVE); return } catch (_: Exception) { /* fall back */ }
        }
        fallbackSave()
    }
    private fun fallbackSave() {
        val pending = pendingSave ?: return
        pendingSave = null
        val candidates = mutableListOf<File>()
        runCatching { getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS)?.let { candidates.add(it) } }
        runCatching { getExternalFilesDir(null)?.let { candidates.add(File(it, "Download")) } }
        candidates.add(File(filesDir, "Download"))
        var saved: File? = null
        for (dir in candidates) {
            try { dir.mkdirs(); val file = File(dir, pending.first); file.writeBytes(pending.third); saved = file; break } catch (_: Exception) { /* next */ }
        }
        toast(if (saved != null) "Saved: ${saved!!.absolutePath}" else "Could not save the file / ذخیرهٔ فایل ممکن نشد")
    }
    protected fun toast(message: String) { runOnUiThread { android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_LONG).show() } }

    @Deprecated("Legacy file chooser and save callbacks")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQUEST_CHOOSE -> chooseModern?.let { callback ->
                chooseModern = null
                val uris: Array<Uri>? = if (resultCode == RESULT_OK && data != null) {
                    val clip = data.clipData
                    val single = data.data
                    when {
                        clip != null && clip.itemCount > 0 -> Array(clip.itemCount) { clip.getItemAt(it).uri }
                        single != null -> arrayOf(single)
                        else -> null
                    }
                } else null
                callback.onReceiveValue(uris)
            }
            REQUEST_CHOOSE_LEGACY -> chooseLegacy?.let { callback ->
                chooseLegacy = null
                callback.onReceiveValue(if (resultCode == RESULT_OK) data?.data else null)
            }
            REQUEST_SAVE -> {
                val pending = pendingSave; pendingSave = null
                val target = if (resultCode == RESULT_OK) data?.data else null
                if (pending != null && target != null) {
                    try {
                        val output = contentResolver.openOutputStream(target, "wt")
                        requireNotNull(output) { "Could not save the file / ذخیرهٔ فایل ممکن نشد" }
                        output.use { it.write(pending.third) }
                        toast("Saved / ذخیره شد")
                    } catch (e: Exception) { toast(e.message ?: "Could not save the file / ذخیرهٔ فایل ممکن نشد") }
                }
            }
        }
    }

    @Deprecated("Legacy back dispatch")
    override fun onBackPressed() { if(pageView?.canGoBack()==true)pageView?.goBack() else super.onBackPressed() }
    override fun onPause() { pageView?.onPause();super.onPause() }
    override fun onResume() { super.onResume();pageView?.onResume() }
    override fun onDestroy() { pageView?.destroy();localServer?.close();background.shutdownNow();super.onDestroy() }

    companion object {
        private const val REQUEST_CHOOSE = 201
        private const val REQUEST_CHOOSE_LEGACY = 202
        private const val REQUEST_SAVE = 203
    }
}
