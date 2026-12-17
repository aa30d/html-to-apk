package dev.folio.app

import com.android.apksig.ApkSigner
import com.android.apksig.ApkVerifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * JVM-level proof that exported APKs stay installable on Android 4.0.3 (API 15):
 * a v1 (JAR) signature is produced, the verifier passes at minSdk 15, and the
 * stored resources.arsc keeps its 4-byte alignment after signing.
 */
class ApkSigningTest {
    @Test
    fun signsForApi15WithV1AndKeepsResourceAlignment() {
        val dir = File(System.getProperty("java.io.tmpdir"), "folio-sign-${System.nanoTime()}").apply { mkdirs() }
        try {
            val unsigned = File(dir, "unsigned.apk")
            val signed = File(dir, "signed.apk")
            // resources.arsc first and stored: its data begins at offset 44 (30 + 14), already aligned.
            val arsc = ByteArray(64) { 1 }
            val manifest = BinaryManifest.create("com.example.signcheck", "Sign check", "1.0", 1, 0x7f010000, false)
            ZipOutputStream(unsigned.outputStream()).use { out ->
                val stored = ZipEntry("resources.arsc").apply {
                    method = ZipEntry.STORED
                    size = arsc.size.toLong()
                    compressedSize = arsc.size.toLong()
                    crc = CRC32().apply { update(arsc) }.value
                    time = 315619200000L
                }
                out.putNextEntry(stored); out.write(arsc); out.closeEntry()
                out.putNextEntry(ZipEntry("AndroidManifest.xml")); out.write(manifest); out.closeEntry()
            }
            val identity = SigningCrypto.createIdentity()
            val config = ApkSigner.SignerConfig.Builder("test", identity.key, listOf(identity.certificate)).build()
            ApkSigner.Builder(listOf(config))
                .setInputApk(unsigned).setOutputApk(signed)
                .setMinSdkVersion(15)
                .setV1SigningEnabled(true).setV2SigningEnabled(true).setV3SigningEnabled(true)
                .setCreatedBy("test").build().sign()
            val result = ApkVerifier.Builder(signed).setMinCheckedPlatformVersion(15).build().verify()
            assertTrue("APK did not verify at minSdk 15: ${result.errors}", result.isVerified)
            assertTrue("v1 (JAR) signature missing", result.isVerifiedUsingV1Scheme)
            ZipFile(signed).use { zip ->
                assertNotNull("META-INF/MANIFEST.MF missing", zip.getEntry("META-INF/MANIFEST.MF"))
                val signatureFiles = zip.entries().asSequence().map { it.name }.filter {
                    it.startsWith("META-INF/") && it.endsWith(".SF")
                }.toList()
                assertTrue("v1 signature file missing", signatureFiles.isNotEmpty())
            }
            // Signing must not move stored entries: resources.arsc stays 4-byte aligned.
            val bytes = signed.readBytes()
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val eocd = (bytes.size - 22 downTo maxOf(0, bytes.size - 65557)).first { buffer.getInt(it) == 0x06054b50 }
            var offset = buffer.getInt(eocd + 16)
            val entries = buffer.getShort(eocd + 10).toInt() and 0xffff
            var found = false
            repeat(entries) {
                assertEquals(0x02014b50, buffer.getInt(offset))
                val length = buffer.getShort(offset + 28).toInt() and 0xffff
                val extra = buffer.getShort(offset + 30).toInt() and 0xffff
                val comment = buffer.getShort(offset + 32).toInt() and 0xffff
                val name = String(bytes, offset + 46, length, Charsets.UTF_8)
                if (name == "resources.arsc") {
                    val local = buffer.getInt(offset + 42)
                    val nameLength = buffer.getShort(local + 26).toInt() and 0xffff
                    val extraLength = buffer.getShort(local + 28).toInt() and 0xffff
                    val data = local + 30 + nameLength + extraLength
                    assertEquals("resources.arsc must stay 4-byte aligned after signing", 0, data % 4)
                    found = true
                }
                offset += 46 + length + extra + comment
            }
            assertTrue("Missing resource table", found)
        } finally {
            dir.deleteRecursively()
        }
    }
}
