package ai.venice.btsteal.model

data class DeviceEntry(
    val mac: String,
    var name: String,
    var rssi: Int = -127,
    var transport: String = "BR/EDR",
    var bonded: Boolean = false,
    var currentlyVisible: Boolean = false,
    var lastSeen: Long = System.currentTimeMillis(),
    var cod: Int? = null
)

object BluetoothCoD {
    const val MAJOR_AUDIO_VIDEO = 0x0400
    const val MAJOR_WEARABLE = 0x0700

    fun isAudioVideo(cod: Int?): Boolean =
        cod == null || (cod and 0x1F00) == MAJOR_AUDIO_VIDEO

    fun fromAdvertisingBytes(bytes: ByteArray?): Int? {
        if (bytes == null) return null
        var index = 0
        while (index < bytes.size) {
            val length = bytes[index].toInt() and 0xff
            if (length == 0) break
            if (index + length >= bytes.size) break
            val type = bytes[index + 1].toInt() and 0xff
            if (type == 0x0D) {
                if (length >= 4) {
                    val payload = index + 2
                    return (bytes[payload].toInt() and 0xff) or
                        ((bytes[payload + 1].toInt() and 0xff) shl 8) or
                        ((bytes[payload + 2].toInt() and 0xff) shl 16)
                }
            }
            index += length + 1
        }
        return null
    }

    fun minorLabel(cod: Int?): String? {
        if (cod == null) return null
        val minor = cod and 0xFC
        if ((cod and 0x1F00) == MAJOR_WEARABLE) {
            return when (minor) {
                0x04 -> "watch"
                0x10 -> "pager"
                0x40 -> "glasses"
                0x80 -> "helmet"
                else -> null
            }
        }
        if ((cod and 0x1F00) != MAJOR_AUDIO_VIDEO) return null
        return when (minor) {
            0x04, 0x08 -> "headset"
            0x14 -> "speaker"
            0x18 -> "headphones"
            0x1C -> "earbuds"
            0x20 -> "car"
            else -> null
        }
    }
}
