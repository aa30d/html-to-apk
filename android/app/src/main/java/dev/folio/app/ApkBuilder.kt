package dev.folio.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.android.apksig.ApkSigner
import com.android.apksig.ApkVerifier
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FilterOutputStream
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class ApkBuilder(private val context: Context, private val library: LibraryStore) {
    fun build(options: JSONObject): File {
        val page=library.page(options.getString("pageId"));val root=library.root(page)
        val packageName=options.getString("packageName");require(packageName!=context.packageName){"Choose a package name different from Folio itself"}
        val name=options.getString("name").trim();val version=options.getString("versionName").trim();val code=options.getInt("versionCode");val network=options.optBoolean("network",false);val fullscreen=options.optBoolean("fullscreen",false)
        val temp=File(context.cacheDir,"export-${java.util.UUID.randomUUID()}").apply{mkdirs()}
        try {
            val template=File(temp,"template.apk");context.assets.open("runtime.apk").use{input->template.outputStream().use{input.copyTo(it)}}
            val unsigned=File(temp,"unsigned.apk");val signed=File(temp,"$packageName.apk")
            ZipFile(template).use { source ->
                val original=source.getInputStream(source.getEntry("AndroidManifest.xml")).use{it.readBytes()}
                val manifest=BinaryManifest.create(packageName,name,version,code,BinaryManifest.iconId(original),network)
                val iconEntry=TemplateIcon.find(source)
                val replacement=options.optString("icon").takeIf{it.isNotEmpty()}?.let{normalizeIcon(it)}
                val counting=CountingOutputStream(unsigned.outputStream())
                ZipOutputStream(counting).use { out ->
                    source.entries().asSequence().forEach { entry ->
                        if(entry.isDirectory || entry.name.startsWith("META-INF/") || entry.name.startsWith("assets/site/") || entry.name=="assets/folio.json")return@forEach
                        val bytes=when(entry.name){"AndroidManifest.xml"->manifest;iconEntry->replacement ?: source.getInputStream(entry).use{it.readBytes()};else->source.getInputStream(entry).use{it.readBytes()}}
                        add(out,counting,entry.name,bytes,entry.name=="resources.arsc")
                    }
                    // Include the entire imported root: relative CSS/JS/images and nested pages are retained.
                    root.walkTopDown().filter{it.isFile}.forEach{file->add(out,counting,"assets/site/"+file.relativeTo(root).invariantSeparatorsPath,file.readBytes())}
                    val config=JSONObject().put("entry",page.getString("path")).put("network",network).put("fullscreen",fullscreen)
                    add(out,counting,"assets/folio.json",config.toString().toByteArray())
                }
            }
            val identity=SigningKeys(context).identity()
            val signer=ApkSigner.SignerConfig.Builder("folio",identity.key,listOf(identity.certificate)).build()
            // API 15–23 devices only understand the v1 (JAR) signature; newer devices also get v2/v3.
            ApkSigner.Builder(listOf(signer)).setInputApk(unsigned).setOutputApk(signed).setMinSdkVersion(15).setV1SigningEnabled(true).setV2SigningEnabled(true).setV3SigningEnabled(true).setCreatedBy("Folio").build().sign()
            val result=ApkVerifier.Builder(signed).setMinCheckedPlatformVersion(15).build().verify()
            check(result.isVerified){"APK signature verification failed: ${result.errors.joinToString()}"}
            unsigned.delete();template.delete();return signed
        }catch(e:Exception){temp.deleteRecursively();throw e}
    }
    private fun normalizeIcon(data: String): ByteArray {
        require(data.startsWith("data:image/png;base64,") && data.length<1_500_000){"Choose a PNG icon smaller than 1 MB"}
        val bytes=Base64.decode(data.substringAfter(','),Base64.DEFAULT)
        val dimensions=BitmapFactory.Options().apply{inJustDecodeBounds=true};BitmapFactory.decodeByteArray(bytes,0,bytes.size,dimensions)
        require(dimensions.outWidth in 1..4096 && dimensions.outHeight in 1..4096){"Invalid icon dimensions"}
        val bitmap=BitmapFactory.decodeByteArray(bytes,0,bytes.size) ?: error("Invalid PNG image")
        val scaled=Bitmap.createScaledBitmap(bitmap,192,192,true)
        return try{ByteArrayOutputStream().also{scaled.compress(Bitmap.CompressFormat.PNG,100,it)}.toByteArray()}finally{if(scaled!==bitmap)scaled.recycle();bitmap.recycle()}
    }
    private fun add(zip: ZipOutputStream, counter: CountingOutputStream, name: String, bytes: ByteArray, stored: Boolean=false) {
        val entry=ZipEntry(name).apply{time=0L}
        if(stored){
            entry.method=ZipEntry.STORED;entry.size=bytes.size.toLong();entry.compressedSize=bytes.size.toLong();entry.crc=CRC32().apply{update(bytes)}.value
            // Valid ZIP extra field gives resources.arsc its required 4-byte alignment.
            // time=0 triggers an extended timestamp extra field (9 bytes) in ZipOutputStream;
            // use a DOS-representable fixed date instead, so the local header is predictable.
            entry.time=315619200000L
            val padding=((4-(counter.count+30+name.toByteArray().size+4)%4)%4).toInt()
            entry.extra=byteArrayOf(0xff.toByte(),0xff.toByte(),padding.toByte(),0)+ByteArray(padding)
        }
        zip.putNextEntry(entry);zip.write(bytes);zip.closeEntry()
    }
    private class CountingOutputStream(output: OutputStream): FilterOutputStream(output) {
        var count=0L;private set
        override fun write(b:Int){out.write(b);count++}
        override fun write(b:ByteArray,off:Int,len:Int){out.write(b,off,len);count+=len}
    }
}
