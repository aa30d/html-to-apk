package dev.folio.checks

import dev.folio.app.BinaryManifest
import dev.folio.app.SigningCrypto
import dev.folio.app.TemplateIcon
import dev.folio.shared.LocalServer
import java.io.File
import java.net.Socket
import java.net.URI
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files

/** Runs with plain kotlinc/java, and is also invoked by the app's Gradle/JUnit suite. */
object CoreChecks {
    fun runAll() {
        val root=Files.createTempDirectory("folio-test").toFile()
        var checks=0
        fun checkThat(condition:Boolean,message:String){check(condition){message};checks++}
        try{
            val png=byteArrayOf(0x89.toByte(),0x50,0x4e,0x47,0x0d,0x0a,0x1a,0x0a,0)
            fun template(vararg paths:String): File {
                val file=File(root,"template-${java.util.UUID.randomUUID()}.zip")
                java.util.zip.ZipOutputStream(file.outputStream()).use{zip->paths.forEach{path->zip.putNextEntry(java.util.zip.ZipEntry(path));zip.write(if(path.endsWith(".png"))png else "not an image".toByteArray());zip.closeEntry()}}
                return file
            }
            for(path in listOf("res/drawable/app_icon.png","res/a.png"))java.util.zip.ZipFile(template(path,"resources.arsc","assets/other.png")).use{zip->checkThat(TemplateIcon.find(zip)==path,"Could not discover template icon at $path")}
            java.util.zip.ZipFile(template("res/a.png","res/b.png")).use{zip->checkThat(runCatching{TemplateIcon.find(zip)}.isFailure,"Ambiguous PNG icons accepted")}
            java.util.zip.ZipFile(template("assets/icon.png")).use{zip->checkThat(runCatching{TemplateIcon.find(zip)}.isFailure,"Non-resource PNG accepted as icon")}
            val identity=SigningCrypto.createIdentity()
            identity.certificate.verify(identity.certificate.publicKey)
            identity.certificate.checkValidity()
            checkThat(identity.certificate.sigAlgName == "SHA256withRSA", "Wrong certificate signature algorithm")
            val encoded=SigningCrypto.encode(identity)
            val restored=SigningCrypto.decode(encoded)
            checkThat(identity.certificate.encoded.contentEquals(restored.certificate.encoded),"Key encoding changed the signing certificate")
            val encrypted=SigningCrypto.seal(encoded,"correct horse battery staple".toCharArray())
            checkThat(SigningCrypto.unseal(encrypted,"correct horse battery staple".toCharArray()).contentEquals(encoded),"Encrypted backup did not round-trip")
            checkThat(runCatching{SigningCrypto.unseal(encrypted,"wrong password".toCharArray())}.isFailure,"Wrong backup password was accepted")
            val tampered=encrypted.clone();tampered[tampered.lastIndex]=(tampered.last().toInt() xor 1).toByte()
            checkThat(runCatching{SigningCrypto.unseal(tampered,"correct horse battery staple".toCharArray())}.isFailure,"Tampered backup was accepted")
            val icon=0x7f010000
            val offline=BinaryManifest.create("com.example.garden","باغ من","1.2",2,icon,false)
            val online=BinaryManifest.create("com.example.garden","Garden","1.2",2,icon,true)
            checkThat(BinaryManifest.iconId(offline)==icon,"Icon reference did not round-trip")
            checkThat(offline.toString(Charsets.UTF_8).contains("باغ من"),"Persian title did not survive UTF-8 string pool")
            checkThat(!offline.toString(Charsets.UTF_8).contains("android.permission.INTERNET"),"Offline manifest requests INTERNET")
            checkThat(online.toString(Charsets.UTF_8).contains("android.permission.INTERNET"),"Online manifest is missing INTERNET")
            checkThat(runCatching{BinaryManifest.create("bad package","Name","1",1,icon,false)}.isFailure,"Invalid package accepted")
            checkThat(runCatching{BinaryManifest.create("com.example.app","Name","1",0,icon,false)}.isFailure,"Invalid version accepted")
            val buffer=ByteBuffer.wrap(offline).order(ByteOrder.LITTLE_ENDIAN)
            checkThat(buffer.getInt(4)==offline.size,"Binary XML size is incorrect")
            var offset=8;var depth=0
            while(offset<offline.size){val type=buffer.getShort(offset).toInt() and 0xffff;val size=buffer.getInt(offset+4);checkThat(size>=8 && offset+size<=offline.size,"Invalid chunk size");if(type==0x102)depth++;if(type==0x103)depth--;checkThat(depth>=0,"Unbalanced XML element");offset+=size}
            checkThat(offset==offline.size && depth==0,"Unbalanced XML document")
            checkThat(manifestIntAttribute(offline,"uses-sdk","minSdkVersion")==15,"Generated APK must support Android 4.0.3 (API 15)")
            checkThat(manifestIntAttribute(online,"uses-sdk","minSdkVersion")==15,"Online manifest raised minSdkVersion")
            checkThat(manifestIntAttribute(offline,"uses-sdk","targetSdkVersion")==35,"targetSdkVersion changed unexpectedly")

            File(root,"index.html").writeText("<!doctype html><title>باغ</title><h1>Garden</h1>")
            File(root,"second.html").writeText("<title>Separate policy</title>")
            File(root,"nested").mkdirs();File(root,"nested/a+b.css").writeText("body { color: green; }")
            checkThat(LocalServer.safeFile(root,"../secret")==null,"Traversal escaped root")
            checkThat(LocalServer.safeFile(root,"..\\secret")==null,"Backslash traversal accepted")
            LocalServer(root,false,false,"index.html").use{server->
                val page=request(server.url("index.html"))
                checkThat(page.startsWith("HTTP/1.1 200"),"Page did not load")
                checkThat(page.contains("Content-Type: text/html; charset=utf-8"),"Wrong HTML content type")
                checkThat(page.contains("connect-src 'self';"),"Offline network CSP is missing")
                checkThat(page.contains("worker-src 'none'"),"Service workers are not blocked")
                checkThat(page.contains("<title>باغ</title>"),"UTF-8 response corrupted")
                val headerLength=page.substringBefore("\r\n\r\n").lineSequence().first{it.startsWith("Content-Length:")}.substringAfter(':').trim().toInt()
                checkThat(headerLength==page.substringAfter("\r\n\r\n").toByteArray().size,"Content-Length is not UTF-8 byte length")
                checkThat(request(server.url("second.html")).startsWith("HTTP/1.1 403"),"Another HTML page inherited this page's permissions")
                checkThat(request(server.origin+"/index.html").startsWith("HTTP/1.1 404"),"Unguessable capability path was not required")
                checkThat(request(server.url("index.html"),host="attacker.example").startsWith("HTTP/1.1 403"),"Invalid Host header accepted")
                checkThat(request(server.url("index.html"),method="POST").startsWith("HTTP/1.1 405"),"Server accepted a write method")
                checkThat(request(server.url("index.html"),method="HEAD").endsWith("\r\n\r\n"),"HEAD returned a body")
                checkThat(request(server.url("nested/a+b.css")).contains("body { color: green; }"),"Nested / encoded asset failed")
                checkThat(request(server.base+"%2e%2e/secret").startsWith("HTTP/1.1 404"),"Encoded traversal accepted")
                checkThat(request(server.base+"__folio_proxy?url=https%3A%2F%2Fexample.com").startsWith("HTTP/1.1 403"),"Offline proxy was accessible")
            }
            val alias=File(root.parentFile,root.name+"-alias")
            Files.createSymbolicLink(alias.toPath(),root.toPath())
            try{LocalServer(alias,false,false,"index.html").use{server->checkThat(request(server.url("index.html")).startsWith("HTTP/1.1 200"),"Canonical root aliases broke entry permissions")}}finally{alias.delete()}
            LocalServer(root,true,true).use{server->
                checkThat(request(server.url("index.html")).contains("Folio CORS proxy is read-only"),"Read-only proxy shim is missing")
                checkThat(request(server.base+"__folio_proxy?url=http%3A%2F%2F127.0.0.1%2F").startsWith("HTTP/1.1 502"),"Proxy accepted private network target")
            }
            println("Native core: $checks checks passed")
        }finally{root.deleteRecursively()}
    }
    /** Reads one integer attribute (e.g. minSdkVersion) out of a binary AndroidManifest.xml. */
    private fun manifestIntAttribute(xml: ByteArray, element: String, attribute: String): Int? {
        val buf=ByteBuffer.wrap(xml).order(ByteOrder.LITTLE_ENDIAN)
        fun u16(off:Int)=buf.getShort(off).toInt() and 0xffff
        fun u32(off:Int)=buf.getInt(off)
        val pool=8
        require(u16(pool)==1 && u16(pool+2)==28){"Unexpected string pool header"}
        val stringsStart=u32(pool+20)
        fun lengthAt(pos:Int):Pair<Int,Int>{
            val b=xml[pos].toInt() and 0xff
            return if(b and 0x80!=0)(((b and 0x7f) shl 8)or(xml[pos+1].toInt() and 0xff)) to pos+2 else b to pos+1
        }
        fun string(index:Int):String{
            val start=pool+stringsStart+u32(pool+28+index*4)
            val(_,afterUtf16)=lengthAt(start)
            val(utf8Length,dataStart)=lengthAt(afterUtf16)
            return String(xml,dataStart,utf8Length,Charsets.UTF_8)
        }
        var offset=pool+u32(pool+4)
        while(offset+8<=xml.size){
            val type=u16(offset);val size=u32(offset+4)
            require(size>=8 && offset+size<=xml.size){"Invalid chunk size"}
            if(type==0x102 && string(u32(offset+20))==element){
                val attributeStart=offset+16+u16(offset+24)
                val attributeSize=u16(offset+26);val attributeCount=u16(offset+28)
                for(i in 0 until attributeCount){
                    val at=attributeStart+i*attributeSize
                    if(string(u32(at+4))==attribute && xml[at+15].toInt()==0x10)return u32(at+16)
                }
            }
            offset+=size
        }
        return null
    }
    private fun request(url:String,method:String="GET",host:String?=null):String {
        val uri=URI(url)
        return Socket(uri.host,uri.port).use{s->s.soTimeout=5000;s.getOutputStream().write("$method ${uri.rawPath}${uri.rawQuery?.let{"?$it"} ?: ""} HTTP/1.1\r\nHost: ${host ?: "${uri.host}:${uri.port}"}\r\nConnection: close\r\n\r\n".toByteArray());s.getInputStream().readBytes().toString(Charsets.UTF_8)}
    }
}
fun main()=CoreChecks.runAll()
