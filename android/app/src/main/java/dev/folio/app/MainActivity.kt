package dev.folio.app

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Color
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.Executors

@SuppressLint("SetJavaScriptEnabled")
class MainActivity : Activity() {
    private lateinit var web: WebView
    private lateinit var library: LibraryStore
    private val work=Executors.newSingleThreadExecutor()
    private data class Operation(val id:String,val action:String,val payload:JSONObject,val file:File?=null,val bytes:ByteArray?=null)
    private var operation:Operation?=null
    override fun onCreate(savedInstanceState:Bundle?) {
        setTheme(android.R.style.Theme_Material_Light_NoActionBar)
        super.onCreate(savedInstanceState)
        window.statusBarColor=Color.rgb(246,248,240);window.navigationBarColor=Color.rgb(240,243,233)
        if(Build.VERSION.SDK_INT>=30)window.setDecorFitsSystemWindows(true)
        library=LibraryStore(this)
        web=WebView(this).apply{
            setBackgroundColor(Color.rgb(248,249,244))
            settings.javaScriptEnabled=true;settings.domStorageEnabled=true;settings.allowFileAccess=false;settings.allowContentAccess=false;settings.setGeolocationEnabled(false)
            addJavascriptInterface(Bridge(),"Folio")
            webChromeClient=object:WebChromeClient(){override fun onPermissionRequest(request:PermissionRequest){request.deny()}}
            webViewClient=object:WebViewClient(){
                override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest)=true
                override fun shouldInterceptRequest(view:WebView,request:WebResourceRequest):WebResourceResponse {
                    val uri=request.url
                    if(uri.scheme!="https" || uri.host!="folio.app" || request.method!="GET")return denied()
                    val path=Uri.decode(uri.encodedPath.orEmpty()).removePrefix("/")
                    if(path.split('/').any{it==".." || it=="."} || path.contains('\\'))return denied()
                    return try{
                        val type=when(path.substringAfterLast('.')){"html"->"text/html";"js"->"text/javascript";"css"->"text/css";"svg"->"image/svg+xml";"png"->"image/png";else->"application/octet-stream"}
                        WebResourceResponse(type,"UTF-8",200,"OK",mapOf("Content-Security-Policy" to "default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; connect-src 'none'; frame-src 'none'; object-src 'none'; base-uri 'none'","X-Content-Type-Options" to "nosniff"),assets.open("ui/$path"))
                    }catch(_:Exception){denied()}
                }
            }
        }
        if(Build.VERSION.SDK_INT>=35)web.setOnApplyWindowInsetsListener{v,insets->val b=insets.getInsets(android.view.WindowInsets.Type.systemBars());v.setPadding(b.left,b.top,b.right,b.bottom);insets}
        setContentView(web);web.loadUrl("https://folio.app/index.html")
        // Discard abandoned exports only, never imported files or signing keys.
        cacheDir.listFiles()?.filter{it.name.startsWith("export-") && System.currentTimeMillis()-it.lastModified()>86_400_000}?.forEach{it.deleteRecursively()}
    }
    private fun denied()=WebResourceResponse("text/plain","UTF-8",403,"Blocked",emptyMap(),ByteArrayInputStream(byteArrayOf()))
    inner class Bridge {
        @JavascriptInterface fun request(action:String,payload:String,id:String){
            if(payload.length>2_000_000)return failure(id,"Request too large")
            work.execute{
                try{
                    val args=JSONObject(payload)
                    when(action){
                        "init"->success(id,JSONObject().put("pages",library.all()).put("colors",colors(true)))
                        "colors"->success(id,colors(args.optBoolean("enabled",true)))
                        "policy"->{library.policy(args.getString("id"),args.getBoolean("network"),args.getBoolean("cors"));success(id,JSONObject())}
                        "remove"->{library.remove(args.getString("id"));success(id,JSONObject())}
                        "open"->{val page=library.page(args.getString("id"));runOnUiThread{startActivity(Intent(this@MainActivity,ViewerActivity::class.java).putExtra("page",page.getString("id")))};success(id,JSONObject())}
                        "import"->choose(Operation(id,action,args),if(args.getString("type")=="folder")Intent(Intent.ACTION_OPEN_DOCUMENT_TREE) else Intent(Intent.ACTION_OPEN_DOCUMENT).setType("text/html").addCategory(Intent.CATEGORY_OPENABLE))
                        "build"->{ensureNoPicker();val file=ApkBuilder(this@MainActivity,library).build(args);choose(Operation(id,action,args,file=file),Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/vnd.android.package-archive").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,file.name))}
                        "export-key"->{ensureNoPicker();val bytes=SigningKeys(this@MainActivity).backup(args.getString("password"));choose(Operation(id,action,JSONObject(),bytes=bytes),Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/octet-stream").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"folio-signing-key.folio-key"))}
                        "import-key"->{ensureNoPicker();runOnUiThread{AlertDialog.Builder(this@MainActivity).setTitle("Restore signing key / بازیابی کلید").setMessage("This replaces the key for future builds. Keep a backup of your current key first.\nکلید ساخت‌های بعدی جایگزین می‌شود؛ ابتدا از کلید فعلی پشتیبان بگیرید.").setNegativeButton(android.R.string.cancel){_,_->failure(id,"Cancelled")}.setPositiveButton(android.R.string.ok){_,_->choose(Operation(id,action,args),Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE))}.setOnCancelListener{failure(id,"Cancelled")}.show()}}
                        "shortcut"->{val page=library.page(args.getString("id"));runOnUiThread{try{val manager=getSystemService(ShortcutManager::class.java);require(manager.isRequestPinShortcutSupported){"Your launcher does not support pinned shortcuts"};val shortcut=ShortcutInfo.Builder(this@MainActivity,page.getString("id")).setShortLabel(page.getString("title").take(40)).setIcon(Icon.createWithResource(this@MainActivity,R.drawable.app_icon)).setIntent(Intent(this@MainActivity,ShortcutActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra("page",page.getString("id"))).build();check(manager.requestPinShortcut(shortcut,null));success(id,JSONObject())}catch(e:Exception){failure(id,e.message ?: "Cannot pin shortcut")}}}
                        else->failure(id,"Unknown operation")
                    }
                }catch(e:Exception){failure(id,e.message ?: "Operation failed")}
            }
        }
    }
    @Synchronized private fun ensureNoPicker(){check(operation==null){"Finish the current file selection first"}}
    @Synchronized private fun choose(op:Operation,intent:Intent){
        ensureNoPicker();operation=op
        runOnUiThread{try{startActivityForResult(intent,100)}catch(e:Exception){operation=null;op.file?.parentFile?.deleteRecursively();failure(op.id,e.message ?: "No document picker available")}}
    }
    @Deprecated("Android document picker callback")
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?){
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode!=100)return
        val op=operation ?: return;operation=null
        val uri=data?.data
        if(resultCode!=RESULT_OK || uri==null){op.file?.parentFile?.deleteRecursively();failure(op.id,"Selection cancelled");return}
        work.execute{
            try{
                when(op.action){
                    "import"->success(op.id,library.import(uri,op.payload.getString("type")=="folder"))
                    "build"->{contentResolver.openOutputStream(uri,"wt").use{output->requireNotNull(output);op.file!!.inputStream().use{it.copyTo(output)}};success(op.id,JSONObject())}
                    "export-key"->{contentResolver.openOutputStream(uri,"wt").use{output->requireNotNull(output);output.write(op.bytes!!)};success(op.id,JSONObject())}
                    "import-key"->{val bytes=contentResolver.openInputStream(uri).use{input->requireNotNull(input);dev.folio.shared.LocalServer.limitedRead(input,1_048_576)};SigningKeys(this).restore(bytes,op.payload.getString("password"));success(op.id,JSONObject())}
                }
            }catch(e:Exception){failure(op.id,e.message ?: "Unable to read or save document")}
            finally{op.file?.parentFile?.deleteRecursively();op.bytes?.fill(0)}
        }
    }
    private fun colors(enabled:Boolean):JSONObject {
        val fallback=JSONObject().put("primary","#d5e7bd").put("primary-dark","#304c37").put("hero","#eaf0df").put("sidebar","#f0f2e9").put("surface","#f8f9f4")
        if(!enabled || Build.VERSION.SDK_INT<31)return fallback
        return JSONObject().put("primary",hex(getColor(android.R.color.system_accent1_100))).put("primary-dark",hex(getColor(android.R.color.system_accent1_700))).put("hero",hex(getColor(android.R.color.system_accent1_50))).put("sidebar",hex(getColor(android.R.color.system_neutral1_50))).put("surface",hex(getColor(android.R.color.system_neutral1_10)))
    }
    private fun hex(color:Int)=String.format("#%06x",0xffffff and color)
    private fun success(id:String,value:Any)=respond(id,value.toString(),null)
    private fun failure(id:String,error:String)=respond(id,"null",error)
    private fun respond(id:String,json:String,error:String?){runOnUiThread{if(!isDestroyed)web.evaluateJavascript("window.folioResolve(${JSONObject.quote(id)},${JSONObject.quote(json)},${if(error==null)"null" else JSONObject.quote(error)})",null)}}
    @Deprecated("Legacy back dispatch")
    override fun onBackPressed(){web.evaluateJavascript("document.querySelector('.modal') ? (document.dispatchEvent(new KeyboardEvent('keydown',{key:'Escape'})),true) : false"){if(it!="true")super.onBackPressed()}}
    override fun onDestroy(){operation?.file?.parentFile?.deleteRecursively();web.removeJavascriptInterface("Folio");web.destroy();work.shutdown();super.onDestroy()}
}
