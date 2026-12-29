package dev.folio.app

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import androidx.documentfile.provider.DocumentFile
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.io.File
import java.util.UUID
import dev.folio.shared.LocalServer

class LibraryStore(private val context: Context) {
    private val state = AtomicFile(File(context.filesDir,"library.json"))
    private val projects = File(context.filesDir,"projects").apply { mkdirs() }.canonicalFile
    @Synchronized fun all(): JSONArray = if(state.baseFile.exists()) state.openRead().use { JSONArray(it.reader().readText()) } else JSONArray()
    @Synchronized private fun save(pages: JSONArray) { val output=state.startWrite();try{output.write(pages.toString().toByteArray());state.finishWrite(output)}catch(e:Exception){state.failWrite(output);throw e} }
    fun page(id: String): JSONObject = all().let { list -> (0 until list.length()).map { list.getJSONObject(it) }.firstOrNull { it.getString("id")==id } ?: error("Page not found") }
    fun root(page: JSONObject): File { val id=page.getString("rootId");require(id.matches(Regex("[a-f0-9-]{36}")));return File(projects,id) }
    @Synchronized fun policy(id: String, network: Boolean, cors: Boolean) { val list=all();for(i in 0 until list.length()){val p=list.getJSONObject(i);if(p.getString("id")==id){p.put("network",network);p.put("cors",network && cors)}};save(list) }
    @Synchronized fun remove(id: String) {
        val list=all();val kept=JSONArray();var rootId:String?=null
        for(i in 0 until list.length()){val p=list.getJSONObject(i);if(p.getString("id")==id)rootId=p.getString("rootId") else kept.put(p)}
        save(kept)
        // Keep shared assets until the last page from this import is removed.
        if(rootId!=null && (0 until kept.length()).none { kept.getJSONObject(it).getString("rootId")==rootId }) { File(projects,rootId).deleteRecursively() }
    }
    @Synchronized fun import(uri: Uri, folder: Boolean): JSONArray {
        val source=if(folder)DocumentFile.fromTreeUri(context,uri) else DocumentFile.fromSingleUri(context,uri)
        require(source!=null){"Cannot read the selected document"}
        val rootId=UUID.randomUUID().toString();val dest=File(projects,rootId).apply{mkdirs()};var bytes=0L;var count=0
        val htmls=mutableListOf<File>()
        try {
            fun copy(node: DocumentFile, relative: String, depth: Int) {
                require(depth<32){"Folder nesting exceeds 32 levels"}
                if(node.isDirectory){node.listFiles().sortedBy{it.name}.forEach { child ->
                    val name=child.name ?: return@forEach
                    require(name !in setOf(".","..") && !name.contains('/') && !name.contains('\\')){"Unsupported document name"}
                    copy(child,if(relative.isEmpty())name else "$relative/$name",depth+1)
                };return}
                require(++count<=10000){"An import can contain at most 10,000 files"}
                val file=LocalServer.safeFile(dest,relative) ?: error("Invalid file path")
                file.parentFile?.mkdirs()
                context.contentResolver.openInputStream(node.uri).use { input ->
                    requireNotNull(input){"Cannot read ${node.name}"}
                    file.outputStream().use { output -> val buf=ByteArray(32*1024);while(true){val n=input.read(buf);if(n<0)break;bytes+=n;require(bytes<=100L*1024*1024){"An import can be at most 100 MB"};output.write(buf,0,n)} }
                }
                if(file.extension.lowercase() in setOf("html","htm")){require(file.length()<=8*1024*1024){"HTML files must be smaller than 8 MB"};htmls.add(file)}
            }
            if(folder)copy(source,"",0) else copy(source,source.name ?: "index.html",0)
            require(htmls.isNotEmpty()){"No HTML files found"}
            val added=JSONArray();val list=all();val palette=arrayOf("sage","peach","lavender","blue","yellow","pink")
            htmls.forEachIndexed { i,file ->
                val doc=Jsoup.parse(file,"UTF-8");val path=file.relativeTo(dest).invariantSeparatorsPath
                val title=doc.title().trim().ifEmpty{file.nameWithoutExtension}.take(300)
                val description=doc.selectFirst("meta[name=description]")?.attr("content")?.trim()?.take(1000) ?: ""
                added.put(JSONObject().put("id",UUID.randomUUID().toString()).put("rootId",rootId).put("title",title).put("description",description).put("path",path).put("folder",if(folder)(source.name ?: "Imported") + path.substringBeforeLast('/',"").let{if(it.isEmpty())"" else "/$it"} else "Imported").put("network",false).put("cors",false).put("symbol","code-2").put("color",palette[(list.length()+i)%palette.size]).put("native",true))
            }
            val merged=JSONArray();for(i in 0 until added.length())merged.put(added.getJSONObject(i));for(i in 0 until list.length())merged.put(list.getJSONObject(i));save(merged)
            return added
        } catch(e:Exception){dest.deleteRecursively();throw e}
    }
}
