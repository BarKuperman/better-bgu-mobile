package com.betterbgu.app.core.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Pure-JVM string encryption abstraction returning `(ciphertextBase64, ivBase64)`.
 */
interface StringCipher {
    fun encrypt(plaintext: String): Pair<String, String>
    fun decrypt(ciphertextB64: String, ivB64: String): String
}

/**
 * AES-GCM string cipher usable both with Android Keystore keys on device and standard JCA keys in JVM tests.
 */
class AesGcmStringCipher(
    private val keyProvider: () -> SecretKey,
) : StringCipher {

    override fun encrypt(plaintext: String): Pair<String, String> {
        val secretKey = keyProvider()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val iv = cipher.iv
        val encryptedBytes = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val encoder = Base64.getEncoder()
        return encoder.encodeToString(encryptedBytes) to encoder.encodeToString(iv)
    }

    override fun decrypt(ciphertextB64: String, ivB64: String): String {
        val secretKey = keyProvider()
        val decoder = Base64.getDecoder()
        val ciphertext = decoder.decode(ciphertextB64)
        val iv = decoder.decode(ivB64)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(ciphertext).toString(Charsets.UTF_8)
    }

    companion object {
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
    }
}

/**
 * Provides Android Keystore-backed AES-256-GCM ciphers without persisting raw key material on disk.
 */
object AndroidKeystoreCrypto {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val COOKIE_KEY_ALIAS = "better_bgu_session_cookies_aes256"
    private const val AES_KEY_BITS = 256

    fun createCookieCipher(): StringCipher = AesGcmStringCipher {
        getOrCreateSecretKey(COOKIE_KEY_ALIAS)
    }

    @Synchronized
    private fun getOrCreateSecretKey(alias: String): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existingKey = keyStore.getEntry(alias, null) as? KeyStore.SecretKeyEntry
        if (existingKey != null) {
            return existingKey.secretKey
        }
        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(AES_KEY_BITS)
            .setRandomizedEncryptionRequired(true)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }
}
