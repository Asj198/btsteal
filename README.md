# BtSteal

BtSteal is a local Android utility that finds nearby Bluetooth speakers and earbuds, recovers useful addresses, and attempts to take over or switch their Bluetooth audio link. A normal paired phone can use the on-screen controls without root or accounts.

## Screenshots

Screenshots will be added after first run: place images here when available.

## Build

Requirements: Android SDK 34 and JDK 17.

```bash
./gradlew assembleDebug
```

The unsigned APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

## Install

1. Enable developer options and install unknown apps on an Android 8 or newer phone.
2. Build or download `app-debug.apk`.
3. Copy the APK to the phone, open it, and allow installation.
4. Start BtSteal and grant Bluetooth, location (Android 11 and older), and notifications when requested.

## Shizuku setup

Shizuku is optional. Without it, BtSteal can still use the A2DP proxy and repeated connection requests.

1. Install and open Shizuku.
2. Enable **Wireless debugging** in the phone's developer options.
3. Start Shizuku by following its Wireless debugging setup instructions.
4. Open BtSteal, choose the overflow menu, and select **Shizuku permission**.
5. Approve the prompt. The chip should change to `Shizuku: granted`.

## Features

| Feature | Purpose |
|---|---|
| BLE + Classic discovery | Merge nearby advertising and page-scannable devices |
| A2DP | Request the speaker audio profile through the profile proxy |
| HFP | Request a headset profile connection |
| BLE GATT | Connect to BLE-only peripherals and list service UUIDs |
| Bonding | Pair with a device that is in pairing mode |
| Bluetooth cache | Recover classic addresses from `dumpsys` through Shizuku |
| Manual MAC | Connect directly with a validated Bluetooth address |
| Persistent history | Keep recently seen devices available for later use |
| Foreground scanning | Continue scanning while BtSteal is backgrounded |
| RESET BT | Restart this phone's Bluetooth stack with Shizuku |

## What this is / isn't

BtSteal is a local convenience utility for switching and recovering the Bluetooth audio link of nearby single-point speakers. It is not a cloud service, analytics product, rooting utility, or account-based system. It does not provide MAC spoofing: the bootloader may be locked and the app requires no root.