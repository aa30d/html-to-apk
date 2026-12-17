package dev.folio.runtime

import android.os.Bundle
import android.widget.Toast
import dev.folio.shared.PageActivity
import dev.folio.shared.PageWebView
import org.json.JSONObject
import java.io.File

/** Original standalone HTML wrapper. Has no dependency on the Folio application. */
class EntryActivity : PageActivity() {
    override fun onCreate(savedInstanceState:Bundle?) {
        // Theme_DeviceDefault exists on every supported Android version (4.0.3+).
        setTheme(android.R.style.Theme_DeviceDefault_Light_NoActionBar)
        super.onCreate(savedInstanceState)
        try {
            val config=assets.open("folio.json").bufferedReader().use{JSONObject(it.readText())}
            val root=File(filesDir,"site")
            // APK updates replace the content atomically; user Web Storage survives updates.
            val version=packageManager.getPackageInfo(packageName,0).lastUpdateTime.toString()
            val marker=File(filesDir,"site-version")
            if(!root.exists() || !marker.exists() || marker.readText()!=version){
                val temp=File(filesDir,"site-new");temp.deleteRecursively();temp.mkdirs()
                extract("site",temp)
                check(!root.exists() || root.deleteRecursively());check(temp.renameTo(root));marker.writeText(version)
            }
            val network=config.optBoolean("network",false)
            // A stable synthetic HTTPS origin preserves Web Storage across app launches.
            // It also works when the generated app has no INTERNET permission at all.
            val view=PageWebView.create(this,root,config.getString("entry"),network);pageView=view
            if(config.optBoolean("fullscreen",false))applyFullscreen(view)
            if(android.os.Build.VERSION.SDK_INT>=35)view.setOnApplyWindowInsetsListener{v,insets->val b=insets.getInsets(android.view.WindowInsets.Type.systemBars());v.setPadding(b.left,b.top,b.right,b.bottom);insets}
            setContentView(view)
        }catch(e:Exception){Toast.makeText(this,e.message ?: "Unable to open HTML",Toast.LENGTH_LONG).show();finish()}
    }
    /** Fullscreen hides the status bar on every version and adds immersive navigation from 4.4 on. */
    private fun applyFullscreen(view: android.view.View) {
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN)
        view.systemUiVisibility = android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
            android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            android.view.View.SYSTEM_UI_FLAG_FULLSCREEN or
            android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
    }
    private fun extract(path:String,dest:File){
        val children=assets.list(path).orEmpty()
        children.forEach{name->require(name!=".." && !name.contains('/') && !name.contains('\\'));val source="$path/$name";val file=File(dest,name);if(assets.list(source).orEmpty().isNotEmpty()){file.mkdirs();extract(source,file)}else assets.open(source).use{input->file.outputStream().use{input.copyTo(it)}}}
    }
}
