package dev.folio.app

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Small, original Android binary XML writer. No apktool, AGPL code, or resource compiler on-device. */
object BinaryManifest {
    private const val ANDROID = "http://schemas.android.com/apk/res/android"
    private val ids = linkedMapOf(
        "name" to 0x01010003, "label" to 0x01010001, "icon" to 0x01010002,
        "versionCode" to 0x0101021b, "versionName" to 0x0101021c,
        "minSdkVersion" to 0x0101020c, "targetSdkVersion" to 0x01010270,
        "exported" to 0x01010010, "allowBackup" to 0x01010280,
        "supportsRtl" to 0x010103af, "usesCleartextTraffic" to 0x010104ec
    )
    private data class Attr(val name: String, val value: String, val type: Int = 3, val data: Int = 0, val android: Boolean = true)
    private data class Event(val name: String, val attributes: List<Attr>?, val start: Boolean)

    fun create(packageName: String, label: String, versionName: String, versionCode: Int, iconId: Int, network: Boolean): ByteArray {
        require(packageName.matches(Regex("[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+")))
        require(label.isNotBlank() && label.length<=60 && versionName.isNotBlank() && versionName.length<=40 && versionCode in 1..2_100_000_000)
        val events=mutableListOf<Event>()
        fun start(name:String,vararg attrs:Attr){ events.add(Event(name,attrs.toList(),true)) }
        fun end(name:String){events.add(Event(name,null,false))}
        fun int(name:String,value:Int)=Attr(name,"",0x10,value)
        fun bool(name:String,value:Boolean)=Attr(name,"",0x12,if(value)-1 else 0)
        start("manifest",Attr("package",packageName,android=false),int("versionCode",versionCode),Attr("versionName",versionName))
        // Android 4.0.3 (API 15) is the oldest version the runtime WebView code supports.
        start("uses-sdk",int("minSdkVersion",15),int("targetSdkVersion",35));end("uses-sdk")
        if(network){start("uses-permission",Attr("name","android.permission.INTERNET"));end("uses-permission")}
        start("application",Attr("label",label),Attr("icon","",1,iconId),bool("allowBackup",false),bool("supportsRtl",true),bool("usesCleartextTraffic",network))
        start("activity",Attr("name","dev.folio.runtime.EntryActivity"),bool("exported",true))
        start("intent-filter");start("action",Attr("name","android.intent.action.MAIN"));end("action");start("category",Attr("name","android.intent.category.LAUNCHER"));end("category");end("intent-filter");end("activity");end("application");end("manifest")
        val strings=linkedSetOf<String>().apply{addAll(ids.keys);add("android");add(ANDROID);events.forEach { ev -> add(ev.name);ev.attributes?.forEach { a -> add(a.name);if(a.type==3)add(a.value) } }}.toList()
        val index=strings.withIndex().associate{it.value to it.index}
        fun idx(s:String)=index.getValue(s)
        val body=Out()
        val poolData=Out();val offsets=mutableListOf<Int>()
        for(s in strings){offsets.add(poolData.size());val utf=s.toByteArray(Charsets.UTF_8);poolData.length8(s.length);poolData.length8(utf.size);poolData.bytes(utf);poolData.u8(0)}
        while(poolData.size()%4!=0)poolData.u8(0)
        body.header(1,28,28+4*strings.size+poolData.size());body.i32(strings.size);body.i32(0);body.i32(0x100);body.i32(28+4*strings.size);body.i32(0);offsets.forEach{body.i32(it)};body.bytes(poolData.array())
        body.header(0x180,8,8+ids.size*4);ids.values.forEach{body.i32(it)}
        fun namespace(type:Int){body.header(type,16,24);body.i32(1);body.i32(-1);body.i32(idx("android"));body.i32(idx(ANDROID))}
        namespace(0x100)
        events.forEach { ev ->
            val attrs=ev.attributes.orEmpty().sortedBy { if(it.android)ids.getValue(it.name) else 0 }
            body.header(if(ev.start)0x102 else 0x103,16,if(ev.start)36+attrs.size*20 else 24)
            body.i32(1);body.i32(-1);body.i32(-1);body.i32(idx(ev.name))
            if(ev.start){
                body.u16(20);body.u16(20);body.u16(attrs.size);body.u16(0);body.u16(0);body.u16(0)
                attrs.forEach { a -> body.i32(if(a.android)idx(ANDROID) else -1);body.i32(idx(a.name));body.i32(if(a.type==3)idx(a.value) else -1);body.u16(8);body.u8(0);body.u8(a.type);body.i32(if(a.type==3)idx(a.value) else a.data) }
            }
        }
        namespace(0x101)
        return Out().apply{header(3,8,8+body.size());bytes(body.array())}.array()
    }
    /** Read the original icon resource ID; never guess resource IDs assigned by aapt2. */
    fun iconId(xml: ByteArray): Int {
        val buf=ByteBuffer.wrap(xml).order(ByteOrder.LITTLE_ENDIAN)
        require(buf.getShort(0).toInt()==3)
        var resources=IntArray(0);var offset=8
        while(offset+8<=xml.size){
            val type=buf.getShort(offset).toInt() and 0xffff;val header=buf.getShort(offset+2).toInt() and 0xffff;val size=buf.getInt(offset+4)
            require(size>=header && header>=8 && offset+size<=xml.size)
            if(type==0x180)resources=IntArray((size-header)/4){buf.getInt(offset+header+it*4)}
            if(type==0x102){
                val count=buf.getShort(offset+28).toInt() and 0xffff
                val attrSize=buf.getShort(offset+26).toInt() and 0xffff
                val attrStart=buf.getShort(offset+24).toInt() and 0xffff
                for(i in 0 until count){val pos=offset+16+attrStart+i*attrSize;val name=buf.getInt(pos+4);if(resources.getOrNull(name)==ids["icon"] && xml[pos+15].toInt()==1)return buf.getInt(pos+16)}
            }
            offset+=size
        }
        error("Runtime template has no icon resource")
    }
    private class Out {
        private val out=ByteArrayOutputStream()
        fun size()=out.size();fun array()=out.toByteArray();fun bytes(bytes:ByteArray){out.write(bytes)}
        fun u8(n:Int){out.write(n and 255)};fun u16(n:Int){u8(n);u8(n ushr 8)};fun i32(n:Int){u16(n);u16(n ushr 16)}
        fun header(type:Int,header:Int,size:Int){u16(type);u16(header);i32(size)}
        fun length8(n:Int){require(n<=32767);if(n>127){u8((n ushr 8) or 128);u8(n)}else u8(n)}
    }
}
