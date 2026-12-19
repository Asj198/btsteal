# Permissions

- `BLUETOOTH` and `BLUETOOTH_ADMIN` provide classic discovery and bonding compatibility on Android 11 and older.
- `ACCESS_FINE_LOCATION` is required for classic and BLE discovery on Android 11 and older.
- `BLUETOOTH_SCAN` allows BLE and classic discovery on Android 12 and newer without using location.
- `BLUETOOTH_CONNECT` allows profile, pairing, and connection operations on Android 12 and newer.
- `FOREGROUND_SERVICE` keeps the foreground scan service running.
- `FOREGROUND_SERVICE_CONNECTED_DEVICE` identifies the foreground scan as a connected-device service on Android 14.
- `POST_NOTIFICATIONS` displays the persistent foreground-service and stop action on Android 13 and newer.
