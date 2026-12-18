package ai.venice.btsteal.model

data class DeviceEntry(
    val mac: String,
    val name: String,
    var rssi: Int = -127,
    var transport: String = "BR/EDR",
    var bonded: Boolean = false,
    var currentlyVisible: Boolean = false,
    var lastSeen: Long = System.currentTimeMillis()
)
