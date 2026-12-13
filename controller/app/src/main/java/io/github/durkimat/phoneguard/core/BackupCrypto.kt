package io.github.durkimat.phoneguard.core

import io.github.durkimat.phoneguard.companion.SealedSecret
import org.json.JSONObject
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * A backup is compressed and encrypted on the phone to the family's backup key: a one-off EC P-256 pair, ECDH, HKDF-SHA256, AES-256-GCM.
 * Only the parent's recovery code unlocks the private half (companion/worker/src/page/backup-model.js). [did] is the phone that made it.
 */
object BackupCrypto {
    private val enc = Base64.getEncoder(); private val dec = Base64.getDecoder()
    private fun key(shared: ByteArray, salt: ByteArray, did: String) = SecretKeySpec(SealedSecret.hkdf(shared, salt, "phoneguard-backup-v1|$did".toByteArray()), "AES")
    private fun cipher(mode: Int, k: SecretKeySpec, iv: ByteArray, did: String) =
        Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, k, GCMParameterSpec(128, iv)); updateAAD("$did|backup".toByteArray()) }

    fun encrypt(pubSpkiB64: String, did: String, plain: ByteArray): Pair<JSONObject, ByteArray> {
        val to = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(dec.decode(pubSpkiB64)))
        val eph = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val shared = KeyAgreement.getInstance("ECDH").run { init(eph.private); doPhase(to, true); generateSecret() }
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }; val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val packed = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(plain) } }.toByteArray()
        val head = JSONObject().put("epk", enc.encodeToString(eph.public.encoded)).put("salt", enc.encodeToString(salt)).put("iv", enc.encodeToString(iv))
        return head to cipher(Cipher.ENCRYPT_MODE, key(shared, salt, did), iv, did).doFinal(packed)
    }

    fun privateKey(pkcs8B64: String): PrivateKey = KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(dec.decode(pkcs8B64)))

    /** The backup's contents; throws if the key is wrong or anything was changed. */
    fun decrypt(priv: PrivateKey, head: JSONObject, did: String, data: ByteArray): ByteArray {
        val epk = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(dec.decode(head.getString("epk"))))
        val shared = KeyAgreement.getInstance("ECDH").run { init(priv); doPhase(epk, true); generateSecret() }
        val packed = cipher(Cipher.DECRYPT_MODE, key(shared, dec.decode(head.getString("salt")), did), dec.decode(head.getString("iv")), did).doFinal(data)
        return GZIPInputStream(packed.inputStream()).use { it.readBytes() }
    }
}
