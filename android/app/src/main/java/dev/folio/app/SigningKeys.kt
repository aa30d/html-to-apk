package dev.folio.app

import android.content.Context
import android.util.AtomicFile
import android.util.Base64
import java.io.File
import java.security.SecureRandom

/** Per-install RSA identity in app-private storage. Neither key nor passphrase is uploaded. */
class SigningKeys(private val context: Context) {
    private val file=AtomicFile(File(context.filesDir,"signing.folio-key"))
    private fun password(): CharArray {
        val prefs=context.getSharedPreferences("signing",Context.MODE_PRIVATE)
        var value=prefs.getString("local-password",null)
        if(value==null){value=Base64.encodeToString(ByteArray(32).also{SecureRandom().nextBytes(it)},Base64.NO_WRAP);check(prefs.edit().putString("local-password",value).commit())}
        return value.toCharArray()
    }
    @Synchronized fun identity(): SigningCrypto.Identity {
        if(file.baseFile.exists() || File(file.baseFile.path+".bak").exists())return SigningCrypto.decode(SigningCrypto.unseal(file.openRead().use{it.readBytes()},password()))
        return SigningCrypto.createIdentity().also{save(it)}
    }
    @Synchronized fun backup(password: String): ByteArray {require(password.length>=12);return SigningCrypto.seal(SigningCrypto.encode(identity()),password.toCharArray())}
    @Synchronized fun restore(data: ByteArray,password: String) {require(password.length>=12);val candidate=SigningCrypto.decode(SigningCrypto.unseal(data,password.toCharArray()));save(candidate)}
    private fun save(identity: SigningCrypto.Identity) {
        val stream=file.startWrite()
        try{stream.write(SigningCrypto.seal(SigningCrypto.encode(identity),password()));file.finishWrite(stream)}catch(e:Exception){file.failWrite(stream);throw e}
    }
}
