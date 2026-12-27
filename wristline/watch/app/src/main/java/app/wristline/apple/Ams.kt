package app.wristline.apple

import java.util.UUID

/** Constants from Apple's Media Service specification. */
object Ams {
    val SERVICE: UUID = UUID.fromString("89D3502B-0F36-433A-8EF4-C502AD55F8DC")
    val REMOTE_COMMAND: UUID = UUID.fromString("9B3C81D8-57B1-4A8A-B8DF-0E56F7CA51C2")
    val ENTITY_UPDATE: UUID = UUID.fromString("2F7CABCE-808D-411F-9A0C-BB92BA96C102")

    /** Player (app name, playback info, volume) and track (artist, album, title). */
    val SUBSCRIPTIONS = listOf(byteArrayOf(0, 0, 1, 2), byteArrayOf(2, 0, 1, 2))
}

enum class MediaCommand(val id: Byte) { TOGGLE(2), NEXT(3), PREVIOUS(4), VOLUME_UP(5), VOLUME_DOWN(6) }

data class NowPlaying(
    val player: String = "", val title: String = "", val artist: String = "", val album: String = "",
    val playing: Boolean = false, val volume: Float? = null,
) {
    fun updated(packet: ByteArray): NowPlaying {
        if (packet.size < 3) return this
        val value = String(packet, 3, packet.size - 3, Charsets.UTF_8)
        return when (packet[0].toInt() to packet[1].toInt()) {
            0 to 0 -> copy(player = value)
            // "state,rate,elapsed"; 1 is playing, 2 and 3 are seeking
            0 to 1 -> copy(playing = value.substringBefore(',').toIntOrNull() in 1..3)
            0 to 2 -> copy(volume = value.toFloatOrNull())
            2 to 0 -> copy(artist = value)
            2 to 1 -> copy(album = value)
            2 to 2 -> copy(title = value)
            else -> this
        }
    }
}

