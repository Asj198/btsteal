# How BtSteal Works

## Single-point and multipoint speakers

Most speakers maintain one primary audio link. On a single-point speaker, a successful page request from another phone makes the speaker's own firmware replace or drop the old phone. BtSteal itself does not disconnect the other phone. A multipoint speaker may allow both connections, so link takeover depends on the manufacturer's firmware and selected primary device.

## Discovery

Classic Bluetooth devices are found with `ACTION_FOUND`, while BLE devices are found with `BluetoothLeScanner`. The app merges both sources by MAC address. A connected speaker may stop answering classic inquiry while continuing to advertise over BLE. The app therefore combines both sources to recover the speaker's BLE or classic address.

## A2DP takeover

BtSteal cancels discovery, optionally pairs, obtains the `BluetoothA2dp` profile proxy, and reflects the hidden `connect(BluetoothDevice)` method. The profile proxy is the standard mechanism used by A2DP switching apps. The app retries the request because a page may be dropped while another phone owns the link.

## Fallback chain

If reflection is unavailable or hidden-API blocked, BtSteal asks Shizuku to run `cmd bluetooth_manager connect <MAC>`. On older Android releases, if Shizuku is absent, or if the command reports `Unknown command`, it resets this phone's Bluetooth stack and waits four seconds before retrying the A2DP proxy call. BtSteal does not disconnect the other phone.

## Cache and address rotation

Shizuku can read `dumpsys bluetooth_manager` and merge discovered MAC addresses into the app's device list. This cache can reveal a real classic address hidden behind a rotated BLE address.

## Privilege limits

There is no root and no MAC spoofing. Shizuku over Wireless debugging is the maximum privilege supported by BtSteal.
