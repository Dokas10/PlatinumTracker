package com.platinumtracker.app.library

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.platinumtracker.app.auth.canonicalId
import java.time.Instant
import java.util.UUID

internal const val PAGE_SIZE = 100

private fun JsonObject.field(key: String) = requireNotNull(get(key))

private fun JsonElement.text(): String {
    require(isJsonPrimitive && asJsonPrimitive.isString)
    return asString.also { require(it.isNotBlank()) }
}

private fun JsonObject.optional(key: String) = field(key).takeUnless { it.isJsonNull }?.text()

private fun JsonObject.number(key: String): Int {
    val value = field(key)
    require(value.isJsonPrimitive && value.asJsonPrimitive.isNumber)
    return value.asString.toInt()
}

private fun JsonObject.game(): LibraryGame {
    val supported = when (field("support_status").text()) {
        "supported" -> true
        "unsupported" -> false
        else -> error("Invalid support status")
    }
    val label = optional("support_label")
    require(label == if (supported) null else "Not yet supported")
    val minutes = number("playtime_minutes")
    val played = optional("last_played_at")
    val artwork = optional("artwork_url")
    require(minutes == 0 && played == null && artwork == null) // D82 synthetic only.
    return LibraryGame(number("app_id"), field("name").text(), supported, label, minutes, null, null)
}

internal fun conflictId(body: String): UUID {
    val error = JsonParser.parseString(body).asJsonObject.field("error").asJsonObject
    require(error.field("code").text() == "snapshot_changed")
    return canonicalId(error.field("current_snapshot_id").text())
}

/** One accumulator per read, discarded wholesale on conflict or error. */
internal class LibraryPages(private val requested: UUID? = null) {
    private val raw = JsonArray()
    private val games = mutableListOf<LibraryGame>()
    private val seen = mutableSetOf<String>()
    private var metadata: LibrarySnapshot? = null
    private var refresh: LibraryRefresh? = null
    val id get() = metadata?.id ?: requested
    var cursor: String? = null
        private set

    fun append(page: JsonObject) {
        require(raw.size() == 0 || cursor != null)
        val source = page.field("data_source").text()
        require(source == "synthetic")
        val next = page.optional("next_cursor")
        val sid = page.optional("snapshot_id")?.let(::canonicalId)
        val latest = page.field("last_refresh").takeUnless { it.isJsonNull }?.asJsonObject?.let {
            LibraryRefresh(it.field("outcome").text(), it.field("data_status").text(),
                Instant.parse(it.field("checked_at").text()))
        }
        val items = page.field("items")
        val stale = page.field("snapshot_is_stale")
        if (sid == null) {
            require(id == null && next == null && items.isJsonNull && stale.isJsonNull &&
                page.optional("synced_at") == null && page.optional("data_status") == null)
            require(latest == null || (latest.outcome in setOf("failed", "timed_out", "not_processed") &&
                latest.dataStatus in setOf("private", "unavailable")))
        } else {
            require(id == null || sid == id)
            require(page.field("data_status").text() == "available")
            require(stale.isJsonPrimitive && stale.asJsonPrimitive.isBoolean)
            val synced = Instant.parse(page.field("synced_at").text())
            requireNotNull(latest)
            require(latest.checkedAt >= synced)
            if (stale.asBoolean) {
                require(latest.outcome in setOf("failed", "timed_out", "not_processed") &&
                    latest.dataStatus in setOf("private", "unavailable", "available"))
            } else {
                require(latest.outcome == "success" && latest.dataStatus == "available")
            }
            val header = LibrarySnapshot(sid, synced, stale.asBoolean, latest, emptyList(), source)
            require(metadata == null || metadata == header)
            metadata = header
            val entries = items.asJsonArray
            require(entries.size() <= PAGE_SIZE)
            require(entries.size() > 0 || (games.isEmpty() && next == null))
            if (next != null) require(seen.add(next))
            for (entry in entries) {
                val game = entry.asJsonObject.game()
                require(game.appId > (games.lastOrNull()?.appId ?: 0))
                games.add(game)
            }
        }
        refresh = latest
        cursor = next
        raw.add(page)
    }

    fun complete(): LibraryState {
        require(raw.size() > 0 && cursor == null)
        val snapshot = metadata?.copy(games = games.toList())
        val status = when {
            snapshot == null && refresh == null -> LibraryStatus.Absent
            snapshot == null -> LibraryStatus.Failed
            games.isEmpty() -> LibraryStatus.Empty
            else -> LibraryStatus.Available
        }
        return LibraryState(status, snapshot, refresh)
    }

    fun encode(): String {
        check(metadata != null && cursor == null)
        return raw.toString()
    }

    companion object {
        fun restore(encoded: String): LibrarySnapshot {
            val pages = LibraryPages()
            JsonParser.parseString(encoded).asJsonArray.forEach { pages.append(it.asJsonObject) }
            return checkNotNull(pages.complete().snapshot)
        }
    }
}
