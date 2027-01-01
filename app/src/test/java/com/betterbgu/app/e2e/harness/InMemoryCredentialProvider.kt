package com.betterbgu.app.e2e.harness

import com.betterbgu.app.core.security.CredentialProvider
import com.betterbgu.app.core.security.StoredCredentials
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * In-memory [CredentialProvider] for emulator-free JVM E2E tests.
 * Matches [com.betterbgu.app.core.security.CredentialStore] semantics (including preserving
 * `lastAuthenticatedUsername` across [clearCredentialsForReauth]) without touching AndroidKeyStore.
 */
class InMemoryCredentialProvider(
    initialCredentials: StoredCredentials? = null,
    initialLastUsername: String? = initialCredentials?.username,
    initialMobileToken: String? = null,
    initialMoodleUserId: Long? = null,
    initialGezerId: String? = null,
    initialMobittiToken: String? = null,
    initialMobittiDeviceId: String? = null,
) : CredentialProvider {

    @Volatile
    private var storedCredentials: StoredCredentials? = initialCredentials

    @Volatile
    private var lastAuthenticatedUsername: String? = initialLastUsername

    @Volatile
    private var mobileToken: String? = initialMobileToken

    @Volatile
    private var moodleUserId: Long? = initialMoodleUserId

    @Volatile
    private var gezerId: String? = initialGezerId

    @Volatile
    private var mobittiToken: String? = initialMobittiToken

    @Volatile
    private var mobittiDeviceId: String? = initialMobittiDeviceId

    @Volatile
    private var mobittiAuthPaused: Boolean = false

    private val _hasCredentialsFlow = MutableStateFlow(initialCredentials != null)
    override val hasCredentialsFlow: Flow<Boolean> = _hasCredentialsFlow.asStateFlow()

    private val _hasGezerIdFlow = MutableStateFlow(!initialGezerId.isNullOrBlank())
    override val hasGezerIdFlow: Flow<Boolean> = _hasGezerIdFlow.asStateFlow()

    override suspend fun saveCredentials(username: String, password: String) {
        storedCredentials = StoredCredentials(username = username, password = password)
        lastAuthenticatedUsername = username
        mobittiToken = null
        mobittiAuthPaused = false
        _hasCredentialsFlow.value = true
    }

    override suspend fun getCredentials(): StoredCredentials? = storedCredentials

    override suspend fun getUsername(): String? = storedCredentials?.username

    override suspend fun getLastAuthenticatedUsername(): String? =
        lastAuthenticatedUsername ?: storedCredentials?.username

    override suspend fun hasCredentials(): Boolean = storedCredentials != null

    override suspend fun saveMobileToken(token: String) {
        val trimmed = token.trim()
        if (trimmed.isNotEmpty()) {
            mobileToken = trimmed
        }
    }

    override suspend fun getMobileToken(): String? = mobileToken

    override suspend fun clearMobileToken() {
        mobileToken = null
    }

    override suspend fun saveMoodleUserId(userId: Long) {
        if (userId > 0L) {
            moodleUserId = userId
        }
    }

    override suspend fun getMoodleUserId(): Long? = moodleUserId

    override suspend fun saveGezerId(idNumber: String) {
        val trimmed = idNumber.trim()
        if (trimmed.isNotEmpty()) {
            gezerId = trimmed
            _hasGezerIdFlow.value = true
        }
    }

    override suspend fun getGezerId(): String? = gezerId

    override suspend fun clearGezerId() {
        gezerId = null
        _hasGezerIdFlow.value = false
    }

    override suspend fun saveMobittiToken(token: String) {
        val trimmed = token.trim()
        if (trimmed.isNotEmpty()) {
            mobittiToken = trimmed
        }
    }

    override suspend fun getMobittiToken(): String? = mobittiToken

    override suspend fun clearMobittiToken() {
        mobittiToken = null
    }

    override suspend fun getOrCreateMobittiDeviceId(): String {
        return mobittiDeviceId ?: CredentialProvider.DEFAULT_TEST_MOBITTI_DEVICE_ID.also {
            mobittiDeviceId = it
        }
    }

    override suspend fun clearMobittiDeviceId() {
        mobittiDeviceId = null
    }

    override suspend fun setMobittiAuthPaused(paused: Boolean) {
        mobittiAuthPaused = paused
    }

    override suspend fun isMobittiAuthPaused(): Boolean = mobittiAuthPaused

    override suspend fun clearCredentialsForReauth() {
        val owner = lastAuthenticatedUsername ?: storedCredentials?.username
        storedCredentials = null
        mobileToken = null
        moodleUserId = null
        mobittiToken = null
        mobittiAuthPaused = false
        lastAuthenticatedUsername = owner
        _hasCredentialsFlow.value = false
    }

    override suspend fun clear() {
        storedCredentials = null
        lastAuthenticatedUsername = null
        mobileToken = null
        moodleUserId = null
        gezerId = null
        mobittiToken = null
        mobittiDeviceId = null
        mobittiAuthPaused = false
        _hasCredentialsFlow.value = false
        _hasGezerIdFlow.value = false
    }
}
