package dev.folio.app

import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.util.Base64
import java.io.ByteArrayOutputStream
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

/** On-device integration: actual aapt2 runtime → manifest replacement → repack → sign → Android parser. */
@RunWith(AndroidJUnit4::class)
class ApkExportInstrumentedTest {
    @Test fun producesParsableSignedApksWithCorrectPermissions() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val rootId=UUID.randomUUID().toString();val id=UUID.randomUUID().toString()
        val root=File(context.filesDir,"projects/$rootId").apply{mkdirs()}
        val state=File(context.filesDir,"library.json");val previous=state.takeIf{it.exists()}?.readBytes()
        try{
            File(root,"nested").mkdirs();File(root,"nested/index.html").writeText("<title>باغ من</title><h1>Hello</h1>")
            state.writeText(JSONArray().put(JSONObject().put("id",id).put("rootId",rootId).put("path","nested/index.html")).toString())
            for(network in listOf(false,true)){
                val packageName="dev.folio.exporttest."+if(network)"online" else "offline"
                val options=JSONObject().put("pageId",id).put("name","باغ من").put("packageName",packageName).put("versionName","2.1").put("versionCode",21).put("network",network)
                if(network){
                    val bitmap=Bitmap.createBitmap(48,48,Bitmap.Config.ARGB_8888).apply{eraseColor(Color.MAGENTA)}
                    val bytes=ByteArrayOutputStream().also{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}.toByteArray();bitmap.recycle()
                    options.put("icon","data:image/png;base64,"+Base64.encodeToString(bytes,Base64.NO_WRAP))
                }
                val apk=ApkBuilder(context,LibraryStore(context)).build(options)
                try{
                    val info=context.packageManager.getPackageArchiveInfo(apk.path,PackageManager.GET_PERMISSIONS or PackageManager.GET_SIGNATURES)
                    assertNotNull("Android refused the generated APK",info)
                    assertEquals(packageName,info!!.packageName);assertEquals("2.1",info.versionName)
                    assertEquals(21,info.versionCode)
                    assertEquals(network,info.requestedPermissions.orEmpty().contains("android.permission.INTERNET"))
                    assertTrue("No signing certificate",info.signatures.orEmpty().isNotEmpty())
                    info.applicationInfo!!.sourceDir=apk.path;info.applicationInfo!!.publicSourceDir=apk.path
                    assertEquals("باغ من",context.packageManager.getApplicationLabel(info.applicationInfo!!).toString())
                    if(network){
                        val drawable=context.packageManager.getApplicationIcon(info.applicationInfo!!)
                        val rendered=Bitmap.createBitmap(48,48,Bitmap.Config.ARGB_8888)
                        drawable.setBounds(0,0,48,48);drawable.draw(Canvas(rendered))
                        assertEquals("Custom icon was not preserved",Color.MAGENTA,rendered.getPixel(24,24));rendered.recycle()
                    }
                    val bytes=apk.readBytes();val buffer=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                    val eocd=(bytes.size-22 downTo maxOf(0,bytes.size-65557)).first{buffer.getInt(it)==0x06054b50}
                    var offset=buffer.getInt(eocd+16);val entries=buffer.getShort(eocd+10).toInt() and 65535
                    var found=false
                    repeat(entries){
                        assertEquals(0x02014b50,buffer.getInt(offset))
                        val length=buffer.getShort(offset+28).toInt() and 65535
                        val extra=buffer.getShort(offset+30).toInt() and 65535
                        val comment=buffer.getShort(offset+32).toInt() and 65535
                        val name=String(bytes,offset+46,length,Charsets.UTF_8)
                        if(name=="resources.arsc"){
                            assertEquals(0,buffer.getShort(offset+10).toInt())
                            val local=buffer.getInt(offset+42)
                            val data=local+30+(buffer.getShort(local+26).toInt() and 65535)+(buffer.getShort(local+28).toInt() and 65535)
                            assertEquals("resources.arsc must be 4-byte aligned",0,data%4);found=true
                        }
                        offset+=46+length+extra+comment
                    }
                    assertTrue("Missing resource table",found)
                    java.util.zip.ZipFile(apk).use{zip->assertNotNull(zip.getEntry("assets/site/nested/index.html"));assertNotNull(zip.getEntry("assets/folio.json"))}
                }finally{apk.parentFile?.deleteRecursively()}
            }
        }finally{root.deleteRecursively();if(previous==null)state.delete() else state.writeBytes(previous)}
    }
}
