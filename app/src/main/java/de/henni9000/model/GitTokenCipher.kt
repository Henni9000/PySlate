package de.henni9000.model

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts sensitive local credentials (such as the Git PAT) using AES-256-GCM
 * backed by the Android Keystore so plaintext tokens are never written to disk.
 */
object GitTokenCipher {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "pyslate_git_pat_aes_key"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val GCM_IV_BYTES = 12
    const val CIPHER_PREFIX = "enc:v1:"

    @Volatile
    private var robolectricTestKey: SecretKey? = null

    fun encrypt(plaintext: String): String {
        if (plaintext.isBlank()) return ""
        val key = getOrCreateKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        val iv: ByteArray
        if (isAndroidKeystoreKey(key)) {
            cipher.init(Cipher.ENCRYPT_MODE, key)
            iv = cipher.iv
        } else {
            iv = ByteArray(GCM_IV_BYTES).also { SecureRandom().nextBytes(it) }
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        }
        val encrypted = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        val ctB64 = Base64.encodeToString(encrypted, Base64.NO_WRAP)
        return "$CIPHER_PREFIX$ivB64:$ctB64"
    }

    fun decrypt(stored: String): String {
        if (stored.isBlank()) return ""
        if (!stored.startsWith(CIPHER_PREFIX)) {
            // Legacy unencrypted token prior to Keystore migration
            return stored
        }
        return runCatching {
            val payload = stored.removePrefix(CIPHER_PREFIX)
            val sep = payload.indexOf(':')
            if (sep <= 0) return@runCatching ""
            val iv = Base64.decode(payload.substring(0, sep), Base64.NO_WRAP)
            val ct = Base64.decode(payload.substring(sep + 1), Base64.NO_WRAP)
            val key = getOrCreateKey()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8)
        }.getOrDefault("")
    }

    fun isEncryptedPayload(stored: String): Boolean = stored.startsWith(CIPHER_PREFIX)

    private fun isAndroidKeystoreKey(key: SecretKey): Boolean =
        key !== robolectricTestKey

    @Synchronized
    private fun getOrCreateKey(): SecretKey {
        val keystoreRes = runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
            if (existing != null) return@runCatching existing
            val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            keyGen.init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            keyGen.generateKey()
        }
        if (keystoreRes.isSuccess) {
            return keystoreRes.getOrThrow()
        }

        // Robolectric JVM tests do not ship AndroidKeyStore provider; use an ephemeral process key only in tests.
        if (Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) {
            return robolectricTestKey ?: KeyGenerator.getInstance("AES").apply {
                init(256)
            }.generateKey().also { robolectricTestKey = it }
        }
        throw keystoreRes.exceptionOrNull()
            ?: IllegalStateException("AndroidKeyStore unavailable for Git PAT encryption")
    }
}
