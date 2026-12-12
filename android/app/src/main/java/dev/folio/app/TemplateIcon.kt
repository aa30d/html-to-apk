package dev.folio.app

import java.util.zip.ZipFile

/** aapt2 may shorten resource paths in release APKs. Our original runtime has
 * exactly one PNG resource (its launcher icon); identify its bytes, not its name.
 * Fail closed if that template invariant changes rather than overwrite an
 * unrelated drawable or guess resource IDs/path names. */
object TemplateIcon {
    private val png = intArrayOf(0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)
    fun find(archive: ZipFile): String {
        val candidates = archive.entries().asSequence().filter { entry ->
            !entry.isDirectory && entry.name.startsWith("res/") && archive.getInputStream(entry).use { input ->
                png.all { expected -> input.read() == expected }
            }
        }.map { it.name }.toList()
        check(candidates.size == 1) { "Runtime template must contain exactly one PNG launcher icon; found ${candidates.size}" }
        return candidates.single()
    }
}
