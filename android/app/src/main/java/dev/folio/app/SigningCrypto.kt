package dev.folio.app

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPrivateKey
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec


/** Original JVM-only certificate, key encoding, and authenticated backup format. */
object SigningCrypto {
    data class Identity(val key: PrivateKey, val certificate: X509Certificate)
    private val random=SecureRandom()
    fun createIdentity(): Identity {
        val pair=KeyPairGenerator.getInstance("RSA").apply{initialize(3072)}.generateKeyPair()
        val algorithm=der(0x30,byteArrayOf(0x06,0x09,0x2a,0x86.toByte(),0x48,0x86.toByte(),0xf7.toByte(),0x0d,0x01,0x01,0x0b,0x05,0x00))
        val name=der(0x30,der(0x31,der(0x30,byteArrayOf(0x06,0x03,0x55,0x04,0x03)+der(0x0c,"Folio local signing key".toByteArray()))))
        val format=SimpleDateFormat("yyyyMMddHHmmss'Z'",Locale.US).apply{timeZone=TimeZone.getTimeZone("UTC")}
        val validity=der(0x30,der(0x18,format.format(Date(System.currentTimeMillis()-86_400_000)).toByteArray())+der(0x18,format.format(Date(System.currentTimeMillis()+30L*365*86_400_000)).toByteArray()))
        val tbs=der(0x30,der(0xa0,der(0x02,byteArrayOf(2)))+der(0x02,BigInteger(128,random).add(BigInteger.ONE).toByteArray())+algorithm+name+validity+name+pair.public.encoded)
        val sig=Signature.getInstance("SHA256withRSA").apply{initSign(pair.private);update(tbs)}.sign()
        val cert=CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(der(0x30,tbs+algorithm+der(0x03,byteArrayOf(0)+sig)))) as X509Certificate
        cert.verify(pair.public)
        return Identity(pair.private,cert)
    }
    fun encode(id: Identity): ByteArray {
        val store=KeyStore.getInstance("PKCS12");store.load(null,null);store.setKeyEntry("folio",id.key,CharArray(0),arrayOf(id.certificate));return ByteArrayOutputStream().also{store.store(it,CharArray(0))}.toByteArray()
    }
    fun decode(bytes: ByteArray): Identity {
        val store=KeyStore.getInstance("PKCS12");store.load(ByteArrayInputStream(bytes),CharArray(0))
        val key=store.getKey("folio",CharArray(0)) as? RSAPrivateKey ?: error("Backup does not contain an RSA signing key")
        require(key.modulus.bitLength()>=2048)
        val cert=store.getCertificate("folio") as? X509Certificate ?: error("Invalid certificate")
        val challenge=ByteArray(32).also{random.nextBytes(it)}
        val signature=Signature.getInstance("SHA256withRSA").apply{initSign(key);update(challenge)}.sign()
        require(Signature.getInstance("SHA256withRSA").apply{initVerify(cert);update(challenge)}.verify(signature)){"Signing key and certificate do not match"}
        return Identity(key,cert)
    }
    private val magic="FOLIOKEY1".toByteArray()
    fun seal(bytes: ByteArray,password: CharArray): ByteArray {
        val salt=ByteArray(16).also{random.nextBytes(it)};val iv=ByteArray(12).also{random.nextBytes(it)}
        val cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,derive(password,salt),GCMParameterSpec(128,iv));cipher.updateAAD(magic)
        return magic+salt+iv+cipher.doFinal(bytes)
    }
    fun unseal(bytes: ByteArray,password: CharArray): ByteArray {
        require(bytes.size in (magic.size+44)..1_048_576 && bytes.copyOfRange(0,magic.size).contentEquals(magic)){"Not a Folio signing key backup"}
        val salt=bytes.copyOfRange(magic.size,magic.size+16);val iv=bytes.copyOfRange(magic.size+16,magic.size+28)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,derive(password,salt),GCMParameterSpec(128,iv));cipher.updateAAD(magic)
        return try{cipher.doFinal(bytes,magic.size+28,bytes.size-magic.size-28)}catch(e:Exception){error("Incorrect password or damaged key backup")}
    }
    private fun derive(password: CharArray,salt: ByteArray): SecretKeySpec {
        val spec=PBEKeySpec(password,salt,210_000,256)
        return try{SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded,"AES")}finally{spec.clearPassword();password.fill('\u0000')}
    }
    private fun der(tag: Int, content: ByteArray): ByteArray {
        val length=if(content.size<128)byteArrayOf(content.size.toByte()) else {val n=BigInteger.valueOf(content.size.toLong()).toByteArray().dropWhile{it==0.toByte()}.toByteArray();byteArrayOf((128+n.size).toByte())+n}
        return byteArrayOf(tag.toByte())+length+content
    }
}
