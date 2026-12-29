# DeckPad

Turn an old Android tablet into a customizable Stream Deck for your PC.

A lightweight Java agent runs in the Windows system tray and executes actions
(open apps and games, media keys). A native Android app shows a home page with a
clock, a now playing card and media controls, plus an apps page with icons, and
sends button presses to the agent over the local network.

![DeckPad on a tablet](docs/images/tablet.jpg)

## Features

- Home page with a large clock, the date, a now playing card and media controls
- Now playing: title, artist, cover art and progress bar of whatever plays on the PC (Spotify, browser, ...)
- Full screen dark interface whose background and accent colour follow the cover art
- Apps page: a grid of tiles with icons, defined in a JSON file on the PC
- Open apps, games and websites (`spotify:`, `steam://rungameid/...`, `https://...`)
- Launch any Start Menu shortcut, `.exe` or Steam game shortcut
- Media controls: play/pause, next, previous, volume, mute
- Icons generated from Windows shortcuts and site favicons, or your own PNGs
- Pairing code so only your tablet can trigger actions
- System tray icon, runs as a standalone `.exe` (bundled Java runtime)
- The tablet reconnects automatically and keeps the screen on

## Architecture

```mermaid
flowchart TB
  subgraph Tablet["Android tablet (Java, API 19+)"]
    UI[Home and Apps pages] --> WS[WebSocket client]
    UI --> IMG[Icon and cover loader]
  end
  WS <-->|"Wi-Fi, pairing code"| SRV
  IMG -->|"HTTP GET /icons, /cover"| HTTP
  subgraph PC["PC agent (Java 21, Windows)"]
    SRV[WebSocket server] --> EXE[Action executor]
    HTTP[HTTP routes] --- ICONS[(icons folder)]
    CFG[(buttons.json)] --> SRV
    EXE --> MEDIA[Media keys via JNA]
    NP[Now playing helper] --> SRV
    NP --> HTTP
  end
  EXE --> APPS[Spotify, Steam, Discord, ...]
  PS["PowerShell script"] -->|"JSON lines"| NP
  WIN["Windows media session"] --> PS
```

The tablet only receives what it needs to draw each button: id, label, kind of
action and icon name. What a button actually does lives in `buttons.json` on the
PC, so a client can never ask the agent to run something that was not configured.

The now playing helper (a PowerShell script bundled in the jar) only runs while a
tablet is connected. It reports changes only, the cover is sent over HTTP when the
track changes, and the tablet animates the progress bar by itself.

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
enter the PC's local IP (`ipconfig`) and the pairing code. Use the settings button at
the bottom left to change them later. The dot on it shows the state of the connection.

### 3. Generate icons (optional)

```
powershell -ExecutionPolicy Bypass -File tools\generate-icons.ps1
```

This creates `%APPDATA%\DeckPad\icons\<button id>.png` for every button it can.
Put your own PNG with the same name in that folder to override an icon.
Use `-Force` to regenerate everything.

## Configuring buttons

Edit `%APPDATA%\DeckPad\buttons.json` and restart the agent. The tablet picks up the new buttons by itself.
Buttons with the `media` action appear on the Home page, all others on the Apps page.
The symbol of a media button is chosen from its `id`, so keep names like `play-pause`, `next`, `vol-up` or `mute`.

```json
[
  {"id": "spotify", "label": "Spotify", "action": "open", "target": "spotify:"},
  {"id": "play-pause", "label": "Play / Pause", "action": "media", "target": "play_pause"},
  {"id": "app-firefox", "label": "Firefox", "action": "launch", "target": "C:/Users/me/AppData/Roaming/Microsoft/Windows/Start Menu/Programs/Firefox.lnk"}
]
```

| Action   | Target                                                                       |
|----------|------------------------------------------------------------------------------|
| `open`   | `spotify:`, `discord://`, `steam://...`, or an `https://` URL                |
| `launch` | path to a `.lnk`, `.exe` or `.url` file (Start Menu shortcuts, Steam games)  |
| `media`  | `play_pause`, `next`, `previous`, `stop`, `volume_up`, `volume_down`, `mute` |

## Security

- Every connection, and every icon or cover request, must present the pairing code.
- The tablet sends button IDs only, never commands.
- Targets for `open` are validated against an allow-list of schemes, and `launch` only runs `.lnk`, `.exe` and `.url` files.
- Traffic is **not encrypted** (`ws://`, `http://`), so use it on a trusted home network.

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
- [x] Launch action for shortcuts, executables and Steam games
- [x] Home page with clock and media controls
- [x] Apps page with icons
- [x] Now playing (title, artist, cover art, progress)
- [ ] Installer
- [ ] More actions: keyboard shortcuts, scripts, system actions (lock, sleep)
- [ ] PC stats (CPU, RAM, GPU temperature)
- [ ] Button state feedback (e.g. muted microphone)
- [ ] Secondary screen mode

## Tech stack

Java 21, Javalin, Jackson, JNA, Maven, jpackage · Android (Java, API 19), OkHttp · PowerShell (icon generation, Windows media session)