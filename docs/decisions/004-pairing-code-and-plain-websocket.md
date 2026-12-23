# 004: Pairing code and unencrypted WebSocket

## Context
The agent listens on the local network, so any device on the Wi-Fi could connect and trigger actions.

## Decision
The agent generates a random 8-character pairing code, stored in `%APPDATA%\DeckPad\token.txt` and shown in the tray menu. The tablet sends it as a query parameter, and the agent closes any connection with a wrong code. The code is compared in constant time.

## Consequences
- Other devices on the network cannot use the buttons.
- Traffic uses plain `ws://`, so someone sniffing the network could read the code. This is acceptable on a trusted home network and is documented in the README.
- TLS (`wss://`) would be the next step if the project is used on untrusted networks.
