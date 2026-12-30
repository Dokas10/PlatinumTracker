package com.platinumtracker.app.tracking

import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.time.Instant
import java.util.Collections

// Keep the quoted validator intact. Only a full GET representation can enter Room.
internal object TrackingCodec {
    fun version(value: String): String {
        require(value.length >= 2 && value.first() == '"' && value.last() == '"')
        require(value.drop(1).dropLast(1).all { it == '!' || it in '#'..'~' })
        return value
    }

    private fun JsonReader.text(): String {
        require(peek() == JsonToken.STRING)
        return nextString()
    }

    private fun JsonReader.number(): Long {
        require(peek() == JsonToken.NUMBER)
        return nextString().toLong()
    }

    private inline fun JsonReader.fields(read: (String) -> Unit) {
        beginObject()
        val seen = mutableSetOf<String>()
        while (hasNext()) {
            val name = nextName()
            require(seen.add(name))
            read(name)
        }
        endObject()
    }

    private fun JsonReader.item(position: Int?): TrackedGame {
        var id: Long? = null
        var state: JourneyState? = null
        var supported: Boolean? = null
        var added: Instant? = null
        var index: Long? = null
        fields {
            when (it) {
                "app_id" -> id = number().also { n -> require(n > 0) }
                "position" -> index = number()
                "state" -> state = text().let { value -> JourneyState.entries.single { s -> s.name.lowercase() == value } }
                "support_status" -> supported = when (text()) {
                    "supported" -> true
                    "unsupported" -> false
                    else -> error("Invalid support")
                }
                "added_at" -> added = Instant.parse(text())
                else -> error("Unexpected field")
            }
        }
        require(requireNotNull(index) >= 0 && (position == null || index == position.toLong()))
        return TrackedGame(requireNotNull(id), requireNotNull(supported), requireNotNull(state), requireNotNull(added))
    }

    fun decode(encoded: String): TrackingSnapshot =
        collection(encoded.substringBefore('\n'), encoded.substringAfter('\n'))

    fun collection(tag: String, body: String, single: Boolean = false): TrackingSnapshot {
        val games = mutableListOf<TrackedGame>()
        var source: String? = null
        var present = false
        JsonReader(body.reader()).use { reader ->
            reader.fields { key ->
                when (key) {
                    "data_source" -> source = reader.text()
                    "items" -> {
                        require(!single)
                        present = true
                        reader.beginArray()
                        while (reader.hasNext()) games.add(reader.item(games.size))
                        reader.endArray()
                    }
                    "item" -> {
                        require(single)
                        present = true
                        games.add(reader.item(null))
                    }
                    else -> error("Unexpected response field")
                }
            }
            require(reader.peek() == JsonToken.END_DOCUMENT)
        }
        require(source == "synthetic" && present)
        require(games.map { it.appId }.distinct().size == games.size)
        require(games.count { it.state == JourneyState.Active } <= 5)
        return TrackingSnapshot(version(tag), Collections.unmodifiableList(games), "synthetic")
    }
}
