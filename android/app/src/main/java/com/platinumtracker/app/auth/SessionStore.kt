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
    suspend fun clearLogin() {
        write(Slot.SESSION, null)
        write(Slot.ATTEMPT, null)
    }
    fun revokeSessionKey() { error("No session key configured") }
    suspend fun read(slot: Slot): String?
    suspend fun write(slot: Slot, value: String?)
}

internal enum class Slot { ATTEMPT, SESSION }

internal class AndroidKey(private val alias: String) {
    private val store by lazy { KeyStore.getInstance("AndroidKeyStore").apply { load(null) } }

    @Synchronized
    fun revoke() = store.deleteEntry(alias)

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
) : SecretStore {
    constructor(data: DataStore<Preferences>, environment: PreferenceEnvironment, key: () -> SecretKey) :
        this(data, environment, key, key, { error("No session key configured") })

    override fun revokeSessionKey() = revoke()
    override suspend fun clearLogin() {
        try {
            data.edit {
                it.remove(field(Slot.SESSION))
                it.remove(field(Slot.ATTEMPT))
            }
        } catch (failure: Exception) {
            try {
                revoke()
            } finally {
                revokeAttempt()
            }
            throw failure
        }
    }
    private fun key(slot: Slot) = if (slot == Slot.SESSION) sessionKey() else attemptKey()

    private fun field(slot: Slot) = stringPreferencesKey("auth.v1.${environment.name}.${slot.name}")

    override suspend fun write(slot: Slot, value: String?) {
        val field = field(slot)
        data.edit { prefs ->
            if (value == null) {
                prefs.remove(field)
            } else {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, key(slot))
                cipher.updateAAD(field.name.toByteArray())
                check(cipher.iv.size == 12)
                prefs[field] = Base64.getEncoder().encodeToString(cipher.iv + cipher.doFinal(value.toByteArray()))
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
        if (decoded == null) data.edit { if (it.asMap()[field] == raw) it.remove(field) }
        return decoded
    }
}
