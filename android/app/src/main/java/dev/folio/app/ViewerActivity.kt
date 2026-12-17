package dev.folio.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import dev.folio.shared.LocalServer
import dev.folio.shared.PageActivity
import dev.folio.shared.PageWebView

class ViewerActivity : PageActivity() {
    private var openedPolicy: Pair<Boolean,Boolean>?=null
    override fun onCreate(savedInstanceState:Bundle?) {
        setTheme(android.R.style.Theme_Material_Light_NoActionBar)
        super.onCreate(savedInstanceState)
        try {
            val library=LibraryStore(this);val page=library.page(intent.getStringExtra("page") ?: error("Missing page"));val root=library.root(page)
            openedPolicy=page.getBoolean("network") to page.getBoolean("cors")
            val server=LocalServer(root,page.getBoolean("network"),page.getBoolean("cors"),page.getString("path"));localServer=server
            val view=PageWebView.create(this,root,page.getString("path"),page.getBoolean("network"),server){relative->
                val list=library.all();val target=(0 until list.length()).map{list.getJSONObject(it)}.firstOrNull{it.getString("rootId")==page.getString("rootId") && it.getString("path")==relative}
                if(target!=null){startActivity(Intent(this,ViewerActivity::class.java).putExtra("page",target.getString("id")));true}else false
            };pageView=view
            val layout=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setBackgroundColor(Color.rgb(244,247,236))}
            val bar=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;setPadding(8,8,16,8)}
            bar.addView(Button(this).apply{text="‹";textSize=30f;contentDescription="Back / بازگشت";setBackgroundColor(Color.TRANSPARENT);setOnClickListener{finish()}},LinearLayout.LayoutParams(dp(48),dp(48)))
            bar.addView(TextView(this).apply{text=page.getString("title")+"\n"+server.origin+" · "+if(page.getBoolean("network"))"Network on / شبکه فعال" else "Offline / آفلاین";textSize=11f;setTextColor(Color.rgb(66,86,53));setOnLongClickListener{getSystemService(ClipboardManager::class.java)!!.setPrimaryClip(ClipData.newPlainText("Local page",server.url(page.getString("path"))));Toast.makeText(this@ViewerActivity,"Local URL copied / نشانی کپی شد",Toast.LENGTH_SHORT).show();true}},LinearLayout.LayoutParams(0,dp(48),1f))
            layout.addView(bar);layout.addView(view,LinearLayout.LayoutParams(-1,0,1f))
            if(android.os.Build.VERSION.SDK_INT>=35)layout.setOnApplyWindowInsetsListener{v,insets->val b=insets.getInsets(android.view.WindowInsets.Type.systemBars());v.setPadding(b.left,b.top,b.right,b.bottom);insets}
            setContentView(layout)
        }catch(e:Exception){Toast.makeText(this,e.message ?: "Unable to open page",Toast.LENGTH_LONG).show();finish()}
    }
    override fun onResume(){
        super.onResume()
        val policy=openedPolicy ?: return
        try{val page=LibraryStore(this).page(intent.getStringExtra("page") ?: "");if(policy!=(page.getBoolean("network") to page.getBoolean("cors"))){pageView?.destroy();pageView=null;localServer?.close();localServer=null;recreate()}}
        catch(_:Exception){finish()}
    }
    private fun dp(value:Int)=(value*resources.displayMetrics.density).toInt()
}

/** Exported only for pinned shortcuts: accepts a library ID, never a path or a remote URL. */
class ShortcutActivity : android.app.Activity() {
    override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState);val id=intent.getStringExtra("page");if(id!=null)runCatching{LibraryStore(this).page(id);startActivity(Intent(this,ViewerActivity::class.java).putExtra("page",id))};finish()}
}
