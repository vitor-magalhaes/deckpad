# 002: Wi-Fi instead of USB for the tablet connection

## Context
The plan was USB with `adb reverse`, so the tablet could reach the agent over the cable. The tablet is a Samsung Galaxy Tab 3 10.1 on Android 4.4.2 (API 19), and `adb reverse` needs Android 5.0 or newer.

## Decision
The app connects to the agent over the local Wi-Fi network with WebSocket. The IP address and pairing code are entered once in the app and stored on the device. (Since [007](007-finding-the-pc-with-udp-broadcast.md) the address is found automatically.)

## Consequences
- Works on any Android version and needs no cable or USB debugging.
- Depends on both devices being on the same network.
- USB remains possible later on newer devices.
