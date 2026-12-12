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
    private fun request(url:String,method:String="GET",host:String?=null):String {
        val uri=URI(url)
        return Socket(uri.host,uri.port).use{s->s.soTimeout=5000;s.getOutputStream().write("$method ${uri.rawPath}${uri.rawQuery?.let{"?$it"} ?: ""} HTTP/1.1\r\nHost: ${host ?: "${uri.host}:${uri.port}"}\r\nConnection: close\r\n\r\n".toByteArray());s.getInputStream().readBytes().toString(Charsets.UTF_8)}
    }
}
fun main()=CoreChecks.runAll()
