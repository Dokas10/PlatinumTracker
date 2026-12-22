package com.platinumtracker.app.auth

import java.time.Instant
import java.util.UUID

// Keep credentials out of generated toString(), UI state and saved instance state.
internal class Session(
    val owner: UUID,
    val token: String,
    private val validatedAt: Instant,
    val expiresAt: Instant,
    val subject: String?,
) {
    fun encode(): String = "$owner|$validatedAt|$expiresAt|$token" + (subject?.let { "|$it" } ?: "")

    val deadline: Instant get() = minOf(expiresAt, validatedAt.plusSeconds(30L * 86400))
    fun validAt(now: Instant) = now >= validatedAt && now < deadline

    companion object {
        const val CHECKING = "checking|"
        internal fun decode(value: String): Session {
            val parts = value.split('|', limit = 5)
            require(parts.size >= 4 && parts[3].isNotBlank())
            return Session(UUID.fromString(parts[0]), parts[3], Instant.parse(parts[1]), Instant.parse(parts[2]), parts.getOrNull(4))
        }

        suspend fun restore(store: SecretStore, now: Instant, expectedOwner: UUID? = null): Session? {
            val value = store.read(Slot.SESSION) ?: return null
            if (value.startsWith(CHECKING)) return null
            return decode(value).takeIf { it.validAt(now) && (expectedOwner == null || it.owner == expectedOwner) }
        }
    }
}
