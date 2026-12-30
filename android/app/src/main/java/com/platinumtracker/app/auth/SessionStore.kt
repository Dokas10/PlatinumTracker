package com.platinumtracker.app.auth

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.platinumtracker.app.core.preferences.PreferenceEnvironment
import java.security.KeyStore
import javax.crypto.BadPaddingException
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.flow.first

internal interface SecretStore {
    // Atomically replace both credentials with the encrypted cleanup record.
    suspend fun markLogout(owner: java.util.UUID)
    fun revokeAttemptKey() { error("No attempt key configured") }
    suspend fun eraseCredentials()
    suspend fun clearLogin() {
        try {
            eraseCredentials()
        } catch (_: Exception) {
            val sessionGone = runCatching { revokeSessionKey() }.isSuccess
            val attemptGone = runCatching { revokeAttemptKey() }.isSuccess
            if (!sessionGone || !attemptGone) throw java.io.IOException()
        }
    }
    fun revokeSessionKey() { error("No session key configured") }
    suspend fun read(slot: Slot): String?
    suspend fun write(slot: Slot, value: String?)
}

internal enum class Slot { ATTEMPT, SESSION, LOGOUT }

internal class AndroidKey(private val alias: String) {
    private val store by lazy { KeyStore.getInstance("AndroidKeyStore").apply { load(null) } }

    @Synchronized
    fun revoke() {
        store.deleteEntry(alias)
        check(!store.containsAlias(alias))
    }

    @Synchronized
    fun obtain(): SecretKey {
        val existing = store.getKey(alias, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }
}

// One active identity per environment. The authenticated payload includes its owner UUID.
// Separate entries allow an abandoned login to leave an existing session intact.
internal class SessionStore(
    private val data: DataStore<Preferences>,
    private val environment: PreferenceEnvironment,
    private val sessionKey: () -> SecretKey,
    private val attemptKey: () -> SecretKey,
    private val revoke: () -> Unit,
    private val revokeAttempt: () -> Unit = { error("No attempt key configured") },
    private val logoutKey: () -> SecretKey = { error("No logout key configured") },
) : SecretStore {
    constructor(data: DataStore<Preferences>, environment: PreferenceEnvironment, key: () -> SecretKey) :
        this(data, environment, key, key, { error("No session key configured") })

    override fun revokeSessionKey() = revoke()
    override fun revokeAttemptKey() = revokeAttempt()
    override suspend fun markLogout(owner: java.util.UUID) {
        data.edit {
            it[field(Slot.LOGOUT)] = encrypt(Slot.LOGOUT, owner.toString())
            it.remove(field(Slot.SESSION))
            it.remove(field(Slot.ATTEMPT))
        }
    }
    override suspend fun eraseCredentials() {
        data.edit {
            it.remove(field(Slot.SESSION))
            it.remove(field(Slot.ATTEMPT))
        }
    }
    private fun key(slot: Slot) = when (slot) {
        Slot.SESSION -> sessionKey()
        Slot.ATTEMPT -> attemptKey()
        Slot.LOGOUT -> logoutKey()
    }

    private fun encrypt(slot: Slot, value: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(slot))
        cipher.updateAAD(field(slot).name.toByteArray())
        check(cipher.iv.size == 12)
        return Base64.getEncoder().encodeToString(cipher.iv + cipher.doFinal(value.toByteArray()))
    }

    private fun field(slot: Slot) = stringPreferencesKey("auth.v1.${environment.name}.${slot.name}")

    override suspend fun write(slot: Slot, value: String?) {
        val field = field(slot)
        data.edit { prefs ->
            if (value == null) {
                prefs.remove(field)
            } else {
                prefs[field] = encrypt(slot, value)
            }
        }
    }

    override suspend fun read(slot: Slot): String? {
        val field = field(slot)
        val raw = data.data.first().asMap()[field] ?: return null
        val decoded = try {
            val bytes = Base64.getDecoder().decode(raw as? String ?: "")
            require(bytes.size >= 28)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(slot), GCMParameterSpec(128, bytes, 0, 12))
            cipher.updateAAD(field.name.toByteArray())
            String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8)
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: BadPaddingException) {
            // Includes AEADBadTagException. Other provider failures must not erase a recoverable record.
            null
        }
        if (decoded == null) {
            check(slot != Slot.LOGOUT)
            data.edit { if (it.asMap()[field] == raw) it.remove(field) }
        }
        return decoded
    }
}
