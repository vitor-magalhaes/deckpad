# DeckPad

Turn an old Android tablet into a customizable Stream Deck for your PC.

A lightweight Java agent runs in the Windows system tray and executes actions
(open apps and games, media keys). A native Android app shows a grid of buttons
and sends button presses to the agent over the local network.

![DeckPad on a tablet](docs/images/tablet.jpg)

## Features

- Button grid defined in a JSON file on the PC; the tablet renders whatever the agent sends
- Open apps, games and websites (`spotify:`, `steam://rungameid/...`, `https://...`)
- Media controls: play/pause, next, previous, volume, mute
- Pairing code so only your tablet can trigger actions
- System tray icon, runs as a standalone `.exe` (bundled Java runtime)
- The tablet reconnects automatically and keeps the screen on

## Architecture

```mermaid
flowchart TB
  subgraph Tablet["Android tablet (Java, API 19+)"]
    UI[Button grid] --> WS[WebSocket client]
  end
  WS <-->|"Wi-Fi, pairing code"| SRV
  subgraph PC["PC agent (Java 21, Windows)"]
    SRV[WebSocket server] --> EXE[Action executor]
    CFG[(buttons.json)] --> SRV
    EXE --> MEDIA[Media keys via JNA]
  end
  EXE --> APPS[Spotify, Steam, Discord, ...]
```

The tablet only receives button IDs and labels. What each button actually does
lives in `buttons.json` on the PC, so a client can never ask the agent to run
something that was not configured.

## Getting started

### Requirements

- Windows 10/11
- JDK 21 and Maven (to build the agent)
- Android Studio (to build the tablet app)
- PC and tablet on the same Wi-Fi network

### 1. Build and run the agent

```
cd agent
mvn clean package
java -jar target/agent-0.1.0.jar
```

On first run the agent creates `%APPDATA%\DeckPad` with a default `buttons.json`
and a `token.txt`. The pairing code is shown in the tray icon menu and printed
in the console.

To build a standalone `.exe` (includes a Java runtime):

```
mkdir dist-input
copy target\agent-0.1.0.jar dist-input\
jpackage --type app-image --name DeckPad --input dist-input --main-jar agent-0.1.0.jar --main-class com.deckpad.agent.Main --dest dist
```

Windows Firewall will ask for permission the first time: allow the agent on your network.

### 2. Install the tablet app

Open `tablet-app` in Android Studio and run it on the tablet. On first launch,
enter the PC's local IP (`ipconfig`) and the pairing code. Long-press the status
text at the top to change them later.

## Configuring buttons

Edit `%APPDATA%\DeckPad\buttons.json` and restart the agent. The tablet picks up the new buttons by itself.

```json
[
  {"id": "spotify", "label": "Spotify", "action": "open", "target": "spotify:"},
  {"id": "play-pause", "label": "Play / Pause", "action": "media", "target": "play_pause"}
]
```

| Action  | Target                                                                    |
|---------|---------------------------------------------------------------------------|
| `open`  | `spotify:`, `discord://`, `steam://...`, or an `https://` URL             |
| `media` | `play_pause`, `next`, `previous`, `stop`, `volume_up`, `volume_down`, `mute` |

## Security

- Every connection must present the pairing code.
- The tablet sends button IDs only, never commands.
- Targets for `open` are validated against an allow-list of schemes.
- Traffic is **not encrypted** (`ws://`), so use it on a trusted home network.

## Design decisions

Short notes on why things are built this way are in [`docs/decisions`](docs/decisions).

## Tested on

- PC: Windows 11, Java 21
- Tablet: Samsung Galaxy Tab 3 10.1 (Android 4.4.2, a 2013 device)

## Roadmap

- [x] Agent: WebSocket server that opens an app
- [x] Android app connected to the agent
- [x] Configurable button grid (JSON)
- [x] Media keys
- [x] Pairing code
- [x] System tray icon and standalone `.exe`
- [x] Start with Windows (startup shortcut)
- [ ] Installer
- [ ] More actions: keyboard shortcuts, programs, scripts
- [ ] Button state feedback (e.g. muted microphone)
- [ ] Secondary screen mode

## Tech stack

Java 21, Javalin, Jackson, JNA, Maven, jpackage · Android (Java, API 19), OkHttp