package ai.venice.btsteal

import android.Manifest
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.method.ScrollingMovementMethod
import android.view.MenuItem
import android.view.View
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.Button
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import ai.venice.btsteal.model.DeviceEntry
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import rikka.shizuku.Shizuku
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {
    private lateinit var repo: DeviceRepo
    private lateinit var adapter: DevAdapter
    private lateinit var connector: Connector
    private lateinit var logPane: TextView
    private lateinit var emptyState: TextView
    private lateinit var scanButton: Button
    private lateinit var shizukuChip: Chip
    private lateinit var manualMac: AutoCompleteTextView
    private val visible = linkedMapOf<String, DeviceEntry>()
    private val logLines = mutableListOf<String>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var scanRunning = false
    private var debouncePending = false

    private val permissionListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == 4242) updateShizukuStatus(grantResult == PackageManager.PERMISSION_GRANTED)
    }

    private val serviceReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != ScanService.ACTION_DEVICE) return
            val mac = intent.getStringExtra(ScanService.EXTRA_MAC) ?: return
            val entry = DeviceEntry(
                mac = mac,
                name = intent.getStringExtra(ScanService.EXTRA_NAME) ?: mac,
                rssi = intent.getIntExtra(ScanService.EXTRA_RSSI, -127),
                transport = intent.getStringExtra(ScanService.EXTRA_TRANSPORT) ?: "BR/EDR",
                bonded = intent.getBooleanExtra(ScanService.EXTRA_BONDED, false),
                currentlyVisible = true,
                lastSeen = System.currentTimeMillis()
            )
            visible[mac.uppercase()] = entry
            repo.persist(entry)
            scheduleUiUpdate()
        }
    }

    private val scanStoppedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != ScanService.ACTION_SCAN_STOPPED) return
            if (!scanRunning) return
            scanRunning = false
            scanButton.text = getString(R.string.scan_start)
            log("Scanning auto-stopped after 60 s")
        }
    }

    private val connectionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, BluetoothProfile.STATE_DISCONNECTED)
            if (state != BluetoothProfile.STATE_CONNECTED) return
            val device = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
            val name = device?.name ?: device?.address ?: "Bluetooth device"
            val profile = when (intent.action) {
                BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED -> "A2DP"
                BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED -> "HFP"
                else -> "Bluetooth"
            }
            Toast.makeText(this@MainActivity, "$profile connected: $name", Toast.LENGTH_LONG).show()
            log("$profile connected: $name")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        repo = DeviceRepo(this)
        logPane = findViewById(R.id.logPane)
        emptyState = findViewById(R.id.emptyState)
        scanButton = findViewById(R.id.scanButton)
        shizukuChip = findViewById(R.id.shizukuChip)
        manualMac = findViewById(R.id.manualMac)
        connector = Connector(this, ::log)

        logPane.movementMethod = ScrollingMovementMethod()
        logPane.setOnClickListener { copyLog() }
        logPane.setOnLongClickListener {
            logLines.clear()
            logPane.text = ""
            true
        }

        adapter = DevAdapter(
            this,
            onA2dp = { entry -> connectByMac(entry.mac, a2dp = true) },
            onHfp = { entry -> connectByMac(entry.mac, hfp = true) },
            onBle = { entry -> connector.connectGatt(entry.mac) },
            onLongPress = { entry -> showDeviceSheet(entry) }
        )
        findViewById<RecyclerView>(R.id.deviceList).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            this.adapter = this@MainActivity.adapter
        }

        manualMac.setAdapter(ArrayAdapter(this, android.R.layout.simple_dropdown_item_1line, repo.macs()))
        findViewById<Button>(R.id.connectMacButton).setOnClickListener {
            val mac = manualMac.text.toString().trim().uppercase()
            if (!BluetoothAdapter.checkBluetoothAddress(mac)) {
                Toast.makeText(this, "Invalid Bluetooth MAC address", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            connectByMac(mac, a2dp = true)
        }

        scanButton.setOnClickListener {
            if (scanRunning) stopScan() else startScan()
        }
        findViewById<Button>(R.id.resetButton).setOnClickListener { resetBluetooth() }
        findViewById<Button>(R.id.overflowButton).setOnClickListener { showOverflow(it) }

        Shell.addListener(permissionListener)
        updateShizukuStatus()
        registerReceivers()
        requestRuntimePermissions()
        mergeCacheAddresses()
        updateUi()
        log("BtSteal ready")
    }

    override fun onDestroy() {
        connector.close()
        try {
            unregisterReceiver(serviceReceiver)
        } catch (_: IllegalArgumentException) {
        }
        try {
            unregisterReceiver(scanStoppedReceiver)
        } catch (_: IllegalArgumentException) {
        }
        try {
            unregisterReceiver(connectionReceiver)
        } catch (_: IllegalArgumentException) {
        }
        Shell.removeListener(permissionListener)
        super.onDestroy()
    }

    private fun registerReceivers() {
        val serviceFilter = IntentFilter(ScanService.ACTION_DEVICE)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(serviceReceiver, serviceFilter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(serviceReceiver, serviceFilter)
        }
        val stoppedFilter = IntentFilter(ScanService.ACTION_SCAN_STOPPED)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(scanStoppedReceiver, stoppedFilter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(scanStoppedReceiver, stoppedFilter)
        }
        val connectionFilter = IntentFilter().apply {
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(connectionReceiver, connectionFilter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(connectionReceiver, connectionFilter)
        }
    }

    private fun requestRuntimePermissions() {
        val needed = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= 31) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED) {
                needed += Manifest.permission.BLUETOOTH_SCAN
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                needed += Manifest.permission.BLUETOOTH_CONNECT
            }
        } else {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                needed += Manifest.permission.ACCESS_FINE_LOCATION
            }
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            needed += Manifest.permission.POST_NOTIFICATIONS
        }
        if (needed.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, needed.toTypedArray(), 4241)
        }
    }

    private fun startScan() {
        requestRuntimePermissions()
        scanRunning = true
        scanButton.text = getString(R.string.scan_stop)
        emptyState.visibility = View.VISIBLE
        ScanService.start(this)
        log("Scanning started")
    }

    private fun stopScan() {
        scanRunning = false
        scanButton.text = getString(R.string.scan_start)
        ScanService.stop(this)
        log("Scanning stopped")
    }

    private fun scheduleUiUpdate() {
        if (debouncePending) return
        debouncePending = true
        mainHandler.postDelayed({
            debouncePending = false
            updateUi()
        }, 400)
    }

    private fun updateUi() {
        val merged = linkedMapOf<String, DeviceEntry>()
        repo.all().forEach { merged[it.mac.uppercase()] = it }
        visible.forEach { (mac, entry) ->
            merged[mac] = entry
        }
        val sorted = merged.values.sortedWith(
            compareByDescending<DeviceEntry> { it.bonded }
                .thenByDescending { if (it.currentlyVisible) it.rssi else -127 }
                .thenByDescending { it.lastSeen }
        )
        adapter.submit(sorted)
        emptyState.visibility = if (sorted.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun connectByMac(mac: String, a2dp: Boolean = false, hfp: Boolean = false) {
        val adapter = (getSystemService(BLUETOOTH_SERVICE) as BluetoothManager).adapter
        if (adapter == null) {
            log("Bluetooth: adapter unavailable")
            return
        }
        val device = adapter.getRemoteDevice(mac)
        if (a2dp) connector.connectA2dp(device)
        if (hfp) connector.connectHfp(device)
    }

    private fun showDeviceSheet(entry: DeviceEntry) {
        val dialog = BottomSheetDialog(this)
        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 48)
            addView(TextView(context).apply {
                text = entry.name
                textSize = 18f
            })
        }
        fun action(title: String, onClick: () -> Unit) {
            sheet.addView(MaterialButton(this).apply {
                text = title
                setOnClickListener {
                    onClick()
                    dialog.dismiss()
                }
            })
        }
        action("Steal audio") {
            val device = (getSystemService(BLUETOOTH_SERVICE) as BluetoothManager).adapter
                ?.getRemoteDevice(entry.mac)
            if (device != null) connector.steal(device)
        }
        action("Copy MAC") {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Bluetooth MAC", entry.mac))
            Toast.makeText(this, "MAC copied", Toast.LENGTH_SHORT).show()
        }
        action("Forget") {
            repo.forget(entry.mac)
            visible.remove(entry.mac.uppercase())
            updateUi()
        }
        action("Force-pair") {
            val device = (getSystemService(BLUETOOTH_SERVICE) as BluetoothManager).adapter
                ?.getRemoteDevice(entry.mac)
            if (device?.bondState != BluetoothDevice.BOND_BONDED) {
                device?.createBond()
            }
            log("Force-pair requested for ${entry.mac}")
        }
        dialog.setContentView(sheet)
        dialog.show()
    }

    private fun showOverflow(anchor: View) {
        val popup = PopupMenu(this, anchor)
        popup.menu.add("Shizuku permission")
        popup.menu.add("Steal best bonded")
        popup.menu.add("Refresh Bluetooth cache")
        popup.menu.add("Clear log")
        popup.setOnMenuItemClickListener { item: MenuItem ->
            when (item.title) {
                "Shizuku permission" -> Shell.requestPermission(4242)
                "Steal best bonded" -> stealBest()
                "Refresh Bluetooth cache" -> mergeCacheAddresses()
                "Clear log" -> {
                    logLines.clear()
                    logPane.text = ""
                }
            }
            true
        }
        popup.show()
    }

    private fun stealBest() {
        val target = repo.all().filter { it.bonded }
            .sortedByDescending { if (it.currentlyVisible) it.rssi else -127 }
            .firstOrNull()
        if (target == null) {
            log("STEAL: no bonded speakers saved")
            Toast.makeText(this, "No bonded speakers saved", Toast.LENGTH_SHORT).show()
            return
        }
        val device = (getSystemService(BLUETOOTH_SERVICE) as BluetoothManager).adapter
            ?.getRemoteDevice(target.mac)
        if (device != null) connector.steal(device)
    }

    private fun mergeCacheAddresses() {
        if (!Shell.checkPermission()) {
            log("Shizuku unavailable; cache not refreshed")
            updateShizukuStatus(false)
            return
        }
        Thread {
            val output = Shell.run("dumpsys bluetooth_manager")
            val addresses = Connector.parseCacheAddresses(output)
            mainHandler.post {
                addresses.forEach { mac ->
                    val entry = visible[mac] ?: repo.all().firstOrNull { it.mac.equals(mac, true) }
                        ?: DeviceEntry(mac = mac, name = "Cached speaker", transport = "cache")
                    entry.transport = "cache"
                    entry.currentlyVisible = false
                    repo.persist(entry)
                    visible[mac] = entry
                }
                scheduleUiUpdate()
                log("Bluetooth cache: ${addresses.size} address(es)")
            }
        }.start()
    }

    private fun resetBluetooth() {
        log("RESET BT requested")
        if (!Shell.checkPermission()) {
            log("RESET BT needs Shizuku permission")
            Shell.requestPermission(4242)
            return
        }
        Thread {
            val output = Shell.run("svc bluetooth disable; sleep 1; svc bluetooth enable")
            mainHandler.post {
                log("RESET BT: ${output.replace('\n', ' ')}")
                mainHandler.postDelayed({ mergeCacheAddresses() }, 4000)
            }
        }.start()
    }

    private fun updateShizukuStatus(granted: Boolean = Shell.checkPermission()) {
        shizukuChip.text = if (granted) "Shizuku: granted" else {
            if (Shell.pingBinder()) "Shizuku: denied" else "Shizuku: off"
        }
        if (granted) log("Shizuku: granted")
    }

    private fun log(message: String) {
        val stamp = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        val line = "$stamp $message"
        mainHandler.post {
            logLines += line
            while (logLines.size > 300) logLines.removeAt(0)
            logPane.text = logLines.joinToString("\n")
            val scroll = logPane.layout?.height ?: 0
            if (scroll > 0) {
                val amount = logPane.layout.getLineTop(logPane.lineCount) - logPane.height
                if (amount > 0) logPane.scrollTo(0, amount)
            }
        }
    }

    private fun copyLog() {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("BtSteal log", logLines.joinToString("\n")))
        Toast.makeText(this, "Log copied", Toast.LENGTH_SHORT).show()
    }
}
            compareByDescending<DeviceEntry> { it.bonded }
                .thenByDescending { if (it.currentlyVisible) it.rssi else -127 }
                .thenByDescending { it.lastSeen }
        )
        adapter.submit(sorted)
        emptyState.visibility = if (sorted.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun connectByMac(mac: String, a2dp: Boolean = false, hfp: Boolean = false) {
        val adapter = (getSystemService(BLUETOOTH_SERVICE) as BluetoothManager).adapter
        if (adapter == null) {
            log("Bluetooth: adapter unavailable")
            return
        }
        val device = adapter.getRemoteDevice(mac)
        if (a2dp) connector.connectA2dp(device)
        if (hfp) connector.connectHfp(device)
    }

    private fun showDeviceSheet(entry: DeviceEntry) {
        val dialog = BottomSheetDialog(this)
        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 48)
            addView(TextView(context).apply {
                text = entry.name
                textSize = 18f
            })
        }
        fun action(title: String, onClick: () -> Unit) {
            sheet.addView(MaterialButton(this).apply {
                text = title
                setOnClickListener {
                    onClick()
                    dialog.dismiss()
                }
            })
        }
        action("Copy MAC") {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Bluetooth MAC", entry.mac))
            Toast.makeText(this, "MAC copied", Toast.LENGTH_SHORT).show()
        }
        action("Forget") {
            repo.forget(entry.mac)
            visible.remove(entry.mac.uppercase())
            updateUi()
        }
        action("Force-pair") {
            val device = (getSystemService(BLUETOOTH_SERVICE) as BluetoothManager).adapter
                ?.getRemoteDevice(entry.mac)
            if (device?.bondState != BluetoothDevice.BOND_BONDED) {
                device?.createBond()
            }
            log("Force-pair requested for ${entry.mac}")
        }
        dialog.setContentView(sheet)
        dialog.show()
    }

    private fun showOverflow(anchor: View) {
        val popup = PopupMenu(this, anchor)
        popup.menu.add("Shizuku permission")
        popup.menu.add("Refresh Bluetooth cache")
        popup.menu.add("Clear log")
        popup.setOnMenuItemClickListener { item: MenuItem ->
            when (item.title) {
                "Shizuku permission" -> Shell.requestPermission(4242)
                "Refresh Bluetooth cache" -> mergeCacheAddresses()
                "Clear log" -> {
                    logLines.clear()
                    logPane.text = ""
                }
            }
            true
        }
        popup.show()
    }

    private fun mergeCacheAddresses() {
        if (!Shell.checkPermission()) {
            log("Shizuku unavailable; cache not refreshed")
            updateShizukuStatus(false)
            return
        }
        Thread {
            val output = Shell.run("dumpsys bluetooth_manager")
            val addresses = Connector.parseCacheAddresses(output)
            mainHandler.post {
                addresses.forEach { mac ->
                    val entry = visible[mac] ?: repo.all().firstOrNull { it.mac.equals(mac, true) }
                        ?: DeviceEntry(mac = mac, name = "Cached speaker", transport = "cache")
                    entry.transport = "cache"
                    entry.currentlyVisible = false
                    repo.persist(entry)
                    visible[mac] = entry
                }
                scheduleUiUpdate()
                log("Bluetooth cache: ${addresses.size} address(es)")
            }
        }.start()
    }

    private fun resetBluetooth() {
        log("RESET BT requested")
        if (!Shell.checkPermission()) {
            log("RESET BT needs Shizuku permission")
            Shell.requestPermission(4242)
            return
        }
        Thread {
            val output = Shell.run("svc bluetooth disable; sleep 1; svc bluetooth enable")
            mainHandler.post {
                log("RESET BT: ${output.replace('\n', ' ')}")
                mainHandler.postDelayed({ mergeCacheAddresses() }, 4000)
            }
        }.start()
    }

    private fun updateShizukuStatus(granted: Boolean = Shell.checkPermission()) {
        shizukuChip.text = if (granted) "Shizuku: granted" else {
            if (Shell.pingBinder()) "Shizuku: denied" else "Shizuku: off"
        }
        if (granted) log("Shizuku: granted")
    }

    private fun log(message: String) {
        val stamp = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        val line = "$stamp $message"
        mainHandler.post {
            logLines += line
            while (logLines.size > 300) logLines.removeAt(0)
            logPane.text = logLines.joinToString("\n")
            val scroll = logPane.layout?.height ?: 0
            if (scroll > 0) {
                val amount = logPane.layout.getLineTop(logPane.lineCount) - logPane.height
                if (amount > 0) logPane.scrollTo(0, amount)
            }
        }
    }

    private fun copyLog() {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("BtSteal log", logLines.joinToString("\n")))
        Toast.makeText(this, "Log copied", Toast.LENGTH_SHORT).show()
    }
}
