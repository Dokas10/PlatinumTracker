package com.platinumtracker.app.library

import com.platinumtracker.app.auth.AndroidKey
import com.platinumtracker.app.core.database.LibraryBlock
import com.platinumtracker.app.core.database.LibraryDao
import com.platinumtracker.app.core.preferences.PreferenceAccount
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal interface LibraryCache {
    suspend fun read(account: PreferenceAccount): String?
    suspend fun replace(account: PreferenceAccount, pages: String)
    suspend fun clear(account: PreferenceAccount)
}

internal class RoomLibraryCache(
    private val dao: () -> LibraryDao,
    private val obtain: (String) -> SecretKey = { AndroidKey(it).obtain() },
    private val revoke: (String) -> Unit = { AndroidKey(it).revoke() },
    private val tracking: Boolean = false,
) : LibraryCache {
    private fun scope(account: PreferenceAccount): String {
        val namespace = if (tracking) "tracking" else "library"
        val value = "$namespace.v1.${account.environment.name}.${account.uuid}"
        val id = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
        return "platinum.$namespace." + Base64.getUrlEncoder().withoutPadding().encodeToString(id)
    }

    override suspend fun read(account: PreferenceAccount): String? {
        val scope = scope(account)
        val blocks = dao().read(scope)
        if (blocks.isEmpty()) return null
        val bytes = ByteArray(blocks.sumOf { it.ciphertext.size })
        var offset = 0
        blocks.forEachIndexed { index, block ->
            require(block.position == index && block.scope == scope)
            block.ciphertext.copyInto(bytes, offset)
            offset += block.ciphertext.size
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, obtain(scope), GCMParameterSpec(128, bytes, 0, 12))
        cipher.updateAAD(scope.toByteArray())
        return cipher.doFinal(bytes, 12, bytes.size - 12).decodeToString()
    }

    override suspend fun replace(account: PreferenceAccount, pages: String) {
        val scope = scope(account)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, obtain(scope))
        check(cipher.iv.size == 12)
        cipher.updateAAD(scope.toByteArray())
        val bytes = cipher.iv + cipher.doFinal(pages.toByteArray())
        val size = 64 * 1024
        dao().replace(scope, (bytes.indices step size).mapIndexed { index, start ->
            LibraryBlock(scope, index, bytes.copyOfRange(start, minOf(bytes.size, start + size)))
        })
    }

    override suspend fun clear(account: PreferenceAccount) {
        val scope = scope(account)
        try {
            revoke(scope)
        } finally {
            dao().clear(scope)
        }
    }
}
