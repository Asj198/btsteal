package ai.venice.btsteal

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.lifecycle.LifecycleService
import ai.venice.btsteal.model.BluetoothCoD
import java.util.LinkedHashMap

class ScanService : LifecycleService() {
    companion object {
        private const val MAX_LIVE_DEVICES = 200
        private const val RESCAN_TIMEOUT_MS = 3_000L
        private val liveDevices = LinkedHashMap<String, BluetoothDevice>(16, 0.75f, true)
        private val liveDevicesLock = Any()
        private val rescanLock = Any()
        @Volatile private var rescanInProgress = false

        const val ACTION_STOP_SCAN = "ai.venice.btsteal.action.STOP_SCAN"
        const val ACTION_SCAN_STOPPED = "ai.venice.btsteal.action.SCAN_STOPPED"
        const val ACTION_DEVICE = "ai.venice.btsteal.action.DEVICE"
        const val EXTRA_MAC = "mac"
        const val EXTRA_NAME = "name"
        const val EXTRA_RSSI = "rssi"
        const val EXTRA_TRANSPORT = "transport"
        const val EXTRA_BONDED = "bonded"
        const val EXTRA_COD = "cod"
        const val EXTRA_SHOW_ALL = "show_all"
        const val ACTION_UPDATE_FILTER = "ai.venice.btsteal.action.UPDATE_FILTER"

        fun start(context: Context, showAll: Boolean = false) {
            val intent = Intent(context, ScanService::class.java)
                .putExtra(EXTRA_SHOW_ALL, showAll)
            if (Build.VERSION.SDK_INT >= 26) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun setShowAll(context: Context, showAll: Boolean) {
            context.startService(
                Intent(context, ScanService::class.java)
                    .setAction(ACTION_UPDATE_FILTER)
                    .putExtra(EXTRA_SHOW_ALL, showAll)
            )
        }

        fun stop(context: Context) {
            context.startService(Intent(context, ScanService::class.java).setAction(ACTION_STOP_SCAN))
        }

        fun rescanFor(mac: String, onResult: (BluetoothDevice?) -> Unit) {
            val address = mac.uppercase()
            synchronized(rescanLock) {
                if (rescanInProgress) {
                    onResult(null)
                    return
                }
                rescanInProgress = true
            }

            val adapter = BluetoothAdapter.getDefaultAdapter()
            val scanner = adapter?.bluetoothLeScanner
            if (scanner == null) {
                rescanInProgress = false
                onResult(null)
                return
            }

            val handler = Handler(Looper.getMainLooper())
            var finished = false
            lateinit var timeout: Runnable
            val callback = object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult) {
                    val device = result.device
                    if (!device.address.equals(address, ignoreCase = true)) return
                    finishRescan(device)
                }

                private fun finishRescan(device: BluetoothDevice) {
                    if (finished) return
                    finished = true
                    handler.removeCallbacks(timeout)
                    try {
                        scanner.stopScan(this)
                    } catch (_: Exception) {
                    }
                    rememberDevice(device)
                    rescanInProgress = false
                    onResult(device)
                }
            }
            timeout = Runnable {
                if (finished) return@Runnable
                finished = true
                try {
                    scanner.stopScan(callback)
                } catch (_: Exception) {
                }
                rescanInProgress = false
                onResult(null)
            }

            try {
                val filter = ScanFilter.Builder()
                    .setDeviceAddress(address)
                    .build()
                val settings = ScanSettings.Builder()
                    .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                    .build()
                scanner.startScan(listOf(filter), settings, callback)
                handler.postDelayed(timeout, RESCAN_TIMEOUT_MS)
            } catch (_: Exception) {
                rescanInProgress = false
                onResult(null)
            }
        }

        fun deviceFor(mac: String): BluetoothDevice? = synchronized(liveDevicesLock) {
            liveDevices[mac.uppercase()]
        }

        fun liveDeviceMacs(): Set<String> = synchronized(liveDevicesLock) {
            liveDevices.keys.toSet()
        }

        private fun rememberDevice(device: BluetoothDevice) {
            val address = device.address?.uppercase() ?: return
            synchronized(liveDevicesLock) {
                liveDevices[address] = device
                while (liveDevices.size > MAX_LIVE_DEVICES) {
                    val oldest = liveDevices.entries.iterator()
                    oldest.next()
                    oldest.remove()
                }
            }
        }

        private fun clearLiveDevices() = synchronized(liveDevicesLock) {
            liveDevices.clear()
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var scannerRunning = false
    private var showAllDevices = false
    private val repo by lazy { DeviceRepo(this) }
    private val publishedRssi = java.util.LinkedHashMap<String, Int>()
    private var classicReceiver: BroadcastReceiver? = null
    private val classicDiscoveryRunnable = object : Runnable {
        override fun run() {
            val manager = getSystemService(BLUETOOTH_SERVICE) as BluetoothManager
            val adapter = manager.adapter ?: return
            try {
                adapter.cancelDiscovery()
                val started = adapter.startDiscovery()
                if (started) {
                    android.util.Log.d("BtSteal", "SCAN: discovery started")
                } else {
                    android.util.Log.d("BtSteal", "SCAN: discovery start returned false")
                }
            } catch (e: Exception) {
                android.util.Log.d("BtSteal", "SCAN: discovery start returned false")
            }
            if (scannerRunning) handler.postDelayed(this, 12_000)
        }
    }

    private val leCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device = result.device
            rememberDevice(device)
            val name = result.scanRecord?.deviceName ?: device.name
            val cod = BluetoothCoD.fromAdvertisingBytes(result.scanRecord?.bytes)
            if (!showAllDevices && !BluetoothCoD.isAudioVideo(cod)) return
            val transport = when (device.type) {
                BluetoothDevice.DEVICE_TYPE_LE -> "LE-only"
                BluetoothDevice.DEVICE_TYPE_DUAL -> "dual"
                else -> "BLE"
            }
            publish(device.address, name ?: "Unknown speaker", result.rssi, transport, device.bondState, cod)
        }
    }

    private val stopScanRunnable = Runnable {
        try {
            stopScanning()
            stopForeground(STOP_FOREGROUND_REMOVE)
            sendBroadcast(Intent(ACTION_SCAN_STOPPED).setPackage(packageName))
            stopSelf()
        } catch (e: Throwable) {
            android.util.Log.e("BtSteal", "TAKE: crash ${e.message}")
        }
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == ACTION_UPDATE_FILTER) {
            showAllDevices = intent.getBooleanExtra(EXTRA_SHOW_ALL, false)
            return START_STICKY
        }
        if (intent?.action == ACTION_STOP_SCAN) {
            stopScanning()
            stopForeground(STOP_FOREGROUND_REMOVE)
            sendBroadcast(Intent(ACTION_SCAN_STOPPED).setPackage(packageName))
            stopSelf()
            return START_NOT_STICKY
        }
        showAllDevices = intent?.getBooleanExtra(EXTRA_SHOW_ALL, false) ?: showAllDevices
        startForeground(1001, notification())
        startScanning()
        return START_STICKY
    }

    override fun onDestroy() {
        stopScanning()
        super.onDestroy()
    }

    private fun startScanning() {
        if (scannerRunning) return
        clearLiveDevices()
        val manager = getSystemService(BLUETOOTH_SERVICE) as BluetoothManager
        val adapter = manager.adapter
        if (adapter == null) return
        if (classicReceiver == null) {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context, intent: Intent) {
                    val device = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
                        ?: return
                    val rssi = intent.getShortExtra(BluetoothDevice.EXTRA_RSSI, Short.MIN_VALUE).toInt()
                    android.util.Log.d("BtSteal", "SCAN: found classic ${device.address} $rssi")
                    rememberDevice(device)
                    val cod = device.bluetoothClass?.deviceClass
                    // Classic discovery is authoritative for BR/EDR devices. Do not let
                    // an absent or unrelated advertising CoD hide it.
                    publish(
                        device.address,
                        device.name ?: "Unknown speaker",
                        rssi,
                        "BR/EDR",
                        device.bondState,
                        cod
                    )
                }
            }
            classicReceiver = receiver
            try {
                if (Build.VERSION.SDK_INT >= 33) {
                    registerReceiver(
                        receiver,
                        IntentFilter(BluetoothDevice.ACTION_FOUND),
                        Context.RECEIVER_EXPORTED
                    )
                } else {
                    registerReceiver(receiver, IntentFilter(BluetoothDevice.ACTION_FOUND))
                }
                android.util.Log.d("BtSteal", "SCAN: classic receiver registered")
            } catch (e: Exception) {
                classicReceiver = null
                android.util.Log.d("BtSteal", "SCAN: classic register failed ${e.message}")
            }
        }
        try {
            val settings = ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .build()
            adapter.bluetoothLeScanner?.startScan(emptyList<ScanFilter>(), settings, leCallback)
            val classicStarted = adapter.startDiscovery()
            if (classicStarted) {
                android.util.Log.d("BtSteal", "SCAN: discovery started")
            } else {
                android.util.Log.d("BtSteal", "SCAN: discovery start returned false")
            }
            scannerRunning = true
            handler.postDelayed(classicDiscoveryRunnable, 12_000)
        } catch (e: Exception) {
            android.util.Log.d("BtSteal", "SCAN: discovery start returned false")
            scannerRunning = false
        }
        handler.postDelayed(stopScanRunnable, 60_000)
    }

    private fun stopScanning() {
        handler.removeCallbacks(stopScanRunnable)
        handler.removeCallbacks(classicDiscoveryRunnable)
        if (scannerRunning) {
            try {
                val adapter = (getSystemService(BLUETOOTH_SERVICE) as BluetoothManager).adapter
                adapter?.bluetoothLeScanner?.stopScan(leCallback)
                adapter?.cancelDiscovery()
            } catch (_: SecurityException) {
            }
            scannerRunning = false
        }
        classicReceiver?.let { receiver ->
            try {
                unregisterReceiver(receiver)
            } catch (_: IllegalArgumentException) {
            }
        }
        classicReceiver = null
    }

    private fun publish(mac: String, name: String, rssi: Int, transport: String, bondState: Int, cod: Int?) {
        val bonded = bondState == BluetoothDevice.BOND_BONDED
        val key = mac.uppercase()
        val previousRssi = publishedRssi[key]
        val rssiMoved = previousRssi == null || kotlin.math.abs(previousRssi - rssi) > 5
        publishedRssi[key] = rssi
        val entry = ai.venice.btsteal.model.DeviceEntry(
            mac = mac,
            name = name,
            rssi = rssi,
            transport = transport,
            bonded = bonded,
            currentlyVisible = true,
            lastSeen = System.currentTimeMillis(),
            cod = cod
        )
        if (rssiMoved) repo.persist(entry)
        sendBroadcast(Intent(ACTION_DEVICE).apply {
            setPackage(packageName)
            putExtra(EXTRA_MAC, mac)
            putExtra(EXTRA_NAME, name)
            putExtra(EXTRA_RSSI, rssi)
            putExtra(EXTRA_TRANSPORT, transport)
            putExtra(EXTRA_BONDED, bonded)
            putExtra(EXTRA_COD, cod ?: -1)
        })
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                "btsteal_scan",
                "Bluetooth scanning",
                NotificationManager.IMPORTANCE_LOW
            )
            manager.createNotificationChannel(channel)
        }
    }

    private fun notification(): Notification {
        val stopIntent = Intent(this, ScanService::class.java).setAction(ACTION_STOP_SCAN)
        val stopPending = PendingIntent.getService(
            this,
            1002,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openPending = PendingIntent.getActivity(
            this,
            1003,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, "btsteal_scan")
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("BtSteal scanning")
            .setContentText("Looking for nearby Bluetooth speakers")
            .setContentIntent(openPending)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_delete, "Stop", stopPending)
            .build()
    }
}
