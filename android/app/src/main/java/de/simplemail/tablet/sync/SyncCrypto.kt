package de.simplemail.tablet.sync

import org.json.JSONObject
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Verschlüsselung des Sync-Dokuments – identisch zu Mac und Windows:
 * PBKDF2-HMAC-SHA256 (210 000 Runden, 16 Byte Salt) → AES-256-GCM (12 Byte Nonce, 16 Byte Tag)
 */
object SyncCrypto {
    const val KDF_ITER = 210000
    private val b64e = Base64.getEncoder()
    private val b64d = Base64.getDecoder()

    private fun key(pass: String, salt: ByteArray, iter: Int): SecretKeySpec {
        val f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val k = f.generateSecret(PBEKeySpec(pass.toCharArray(), salt, iter, 256)).encoded
        return SecretKeySpec(k, "AES")
    }

    fun isEncrypted(o: JSONObject) = o.optInt("simplemailEncrypted", 0) == 1 || o.optBoolean("simplemailEncrypted", false)

    fun encrypt(plainJson: String, pass: String): JSONObject {
        val rnd = SecureRandom()
        val salt = ByteArray(16).also { rnd.nextBytes(it) }
        val nonce = ByteArray(12).also { rnd.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key(pass, salt, KDF_ITER), GCMParameterSpec(128, nonce))
        val out = c.doFinal(plainJson.toByteArray(Charsets.UTF_8))   // Java hängt den Tag an
        val ct = out.copyOfRange(0, out.size - 16)
        val tag = out.copyOfRange(out.size - 16, out.size)
        return JSONObject()
            .put("simplemailEncrypted", 1).put("kdf", "pbkdf2-sha256").put("iterations", KDF_ITER)
            .put("salt", b64e.encodeToString(salt)).put("nonce", b64e.encodeToString(nonce))
            .put("ciphertext", b64e.encodeToString(ct)).put("tag", b64e.encodeToString(tag))
    }

    fun decrypt(env: JSONObject, pass: String?): String {
        if (pass.isNullOrEmpty()) throw SyncException("Die Synchronisation ist verschlüsselt – bitte das Sync-Passwort eingeben (wie auf Mac/Windows).")
        val iter = env.optInt("iterations", KDF_ITER)
        if (iter < 100000 || iter > 5000000) throw SyncException("Sync-Dokument ungültig (Schlüsselparameter).")
        try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(pass, b64d.decode(env.getString("salt")), iter), GCMParameterSpec(128, b64d.decode(env.getString("nonce"))))
            val plain = c.doFinal(b64d.decode(env.getString("ciphertext")) + b64d.decode(env.getString("tag")))
            return String(plain, Charsets.UTF_8)
        } catch (e: Exception) {
            throw SyncException("Sync-Passwort falsch – die Daten konnten nicht entschlüsselt werden.")
        }
    }
}

class SyncException(msg: String) : Exception(msg)
