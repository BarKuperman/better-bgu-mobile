package com.betterbgu.app.core.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

@Serializable
data class StoredCredentials(
    val username: String,
    val password: String,
)

interface CredentialProvider {
    val hasCredentialsFlow: Flow<Boolean>
    suspend fun saveCredentials(username: String, password: String)
    suspend fun getCredentials(): StoredCredentials?
    suspend fun getUsername(): String?
    suspend fun hasCredentials(): Boolean
    suspend fun clear()
}

private val Context.credentialsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "better_bgu_secure_credentials",
)

class CredentialStore(
    private val context: Context,
) : CredentialProvider {

    private val json = Json { ignoreUnknownKeys = true }

    override val hasCredentialsFlow: Flow<Boolean> = context.credentialsDataStore.data.map { prefs ->
        !prefs[KEY_CIPHERTEXT].isNullOrBlank() && !prefs[KEY_IV].isNullOrBlank()
    }

    override suspend fun saveCredentials(username: String, password: String) {
        val payload = json.encodeToString(StoredCredentials(username = username, password = password))
        val secretKey = getOrCreateSecretKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val iv = cipher.iv
        val encryptedBytes = cipher.doFinal(payload.toByteArray(Charsets.UTF_8))

        context.credentialsDataStore.edit { prefs ->
            prefs[KEY_CIPHERTEXT] = Base64.encodeToString(encryptedBytes, Base64.NO_WRAP)
            prefs[KEY_IV] = Base64.encodeToString(iv, Base64.NO_WRAP)
            prefs[KEY_USERNAME_HINT] = username
        }
    }

    override suspend fun getCredentials(): StoredCredentials? {
        val prefs = context.credentialsDataStore.data.first()
        val ciphertextB64 = prefs[KEY_CIPHERTEXT] ?: return null
        val ivB64 = prefs[KEY_IV] ?: return null
        return runCatching {
            val secretKey = getOrCreateSecretKey()
            val ciphertext = Base64.decode(ciphertextB64, Base64.NO_WRAP)
            val iv = Base64.decode(ivB64, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            val plaintext = cipher.doFinal(ciphertext).toString(Charsets.UTF_8)
            json.decodeFromString<StoredCredentials>(plaintext)
        }.getOrNull()
    }

    override suspend fun getUsername(): String? {
        val prefs = context.credentialsDataStore.data.first()
        return prefs[KEY_USERNAME_HINT] ?: getCredentials()?.username
    }

    override suspend fun hasCredentials(): Boolean {
        return hasCredentialsFlow.first()
    }

    override suspend fun clear() {
        context.credentialsDataStore.edit { it.clear() }
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existingKey = keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
        if (existingKey != null) {
            return existingKey.secretKey
        }
        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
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

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "better_bgu_moodle_credentials_aes256"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val AES_KEY_BITS = 256
        private const val GCM_TAG_BITS = 128

        private val KEY_CIPHERTEXT = stringPreferencesKey("enc_credentials")
        private val KEY_IV = stringPreferencesKey("enc_iv")
        private val KEY_USERNAME_HINT = stringPreferencesKey("username_hint")
    }
}
