# Limits

- iOS and Android devices may reclaim the audio link after a takeover attempt.
- Multipoint speakers can retain two or more links, so behavior varies by firmware.
- BLE addresses may rotate and hide a stable classic address.
- OEM hidden-API blocklists may prevent reflected A2DP or HFP calls.
- HFP support depends on the speaker and Android implementation.
- A speaker may reject a second page or require manual pairing.
- A2DP reflection is greylisted on supported Android builds but is not a stable public API.
- Classic discovery and BLE scanning may stop automatically after 60 seconds.
- No root is assumed. The app cannot bypass hardware policy or manufacture a stronger connection.
