package dev.folio.shared

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.PermissionRequest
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
    fun create(activity: Activity, root: File, entry: String, network: Boolean, server: LocalServer? = null, onLocalNavigate: ((String) -> Boolean)? = null): WebView {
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
            settings.mixedContentMode = if (network) WebSettings.MIXED_CONTENT_ALWAYS_ALLOW else WebSettings.MIXED_CONTENT_NEVER_ALLOW
            // Android 8+ Safe Browsing remains enabled. Camera/mic/geolocation/file picking denied.
            settings.safeBrowsingEnabled = true
            settings.setGeolocationEnabled(false)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
            webChromeClient = object : WebChromeClient() {
                override fun onPermissionRequest(request: PermissionRequest) { request.deny() }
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
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    if(local(request.url)) {
                        if(server != null) return null
                        val relative = Uri.decode(request.url.encodedPath.orEmpty().removePrefix(origin.encodedPath.orEmpty()))
                        val file = LocalServer.safeFile(root, relative) ?: return denied()
                        if(!file.isFile || request.method !in setOf("GET","HEAD"))return denied()
                        val mime = when(file.extension.lowercase()) { "html","htm" -> "text/html"; "js","mjs" -> "text/javascript"; "css" -> "text/css"; "json" -> "application/json"; "svg" -> "image/svg+xml"; "wasm" -> "application/wasm"; else -> android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "application/octet-stream" }
                        val external = if(network) " https: http:" else ""
                        val policy = "default-src 'self' data: blob:$external; script-src 'self' 'unsafe-inline' 'unsafe-eval' blob:$external; style-src 'self' 'unsafe-inline'$external; object-src 'none'; worker-src 'none'; connect-src 'self'$external; frame-ancestors 'self'; base-uri 'self'"
                        return WebResourceResponse(mime,"UTF-8",200,"OK",mapOf("Content-Security-Policy" to policy,"Cache-Control" to "no-store","X-Content-Type-Options" to "nosniff"), if(request.method=="HEAD") ByteArrayInputStream(byteArrayOf()) else file.inputStream())
                    }
                    if(!network) return denied()
                    return null
                }
            }
            loadUrl(server?.url(entry) ?: base + entry.split('/').joinToString("/") { Uri.encode(it) })
        }
    }
    private fun denied() = WebResourceResponse("text/plain","UTF-8",403,"Blocked",emptyMap(),ByteArrayInputStream("Network access is disabled for this page.".toByteArray()))
}

open class PageActivity : Activity() {
    protected var pageView: WebView? = null
    protected var localServer: LocalServer? = null
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(246,248,240)
        window.navigationBarColor = Color.rgb(246,248,240)
        if (android.os.Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(true)
    }
    @Deprecated("Legacy back dispatch")
    override fun onBackPressed() { if(pageView?.canGoBack()==true)pageView?.goBack() else super.onBackPressed() }
    override fun onPause() { pageView?.onPause();super.onPause() }
    override fun onResume() { super.onResume();pageView?.onResume() }
    override fun onDestroy() { pageView?.destroy();localServer?.close();super.onDestroy() }
}
