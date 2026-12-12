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
        setTheme(android.R.style.Theme_Material_Light_NoActionBar)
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
            if(android.os.Build.VERSION.SDK_INT>=35)view.setOnApplyWindowInsetsListener{v,insets->val b=insets.getInsets(android.view.WindowInsets.Type.systemBars());v.setPadding(b.left,b.top,b.right,b.bottom);insets}
            setContentView(view)
        }catch(e:Exception){Toast.makeText(this,e.message ?: "Unable to open HTML",Toast.LENGTH_LONG).show();finish()}
    }
    private fun extract(path:String,dest:File){
        val children=assets.list(path).orEmpty()
        children.forEach{name->require(name!=".." && !name.contains('/') && !name.contains('\\'));val source="$path/$name";val file=File(dest,name);if(assets.list(source).orEmpty().isNotEmpty()){file.mkdirs();extract(source,file)}else assets.open(source).use{input->file.outputStream().use{input.copyTo(it)}}}
    }
}
