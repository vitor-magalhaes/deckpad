# DeckPad

**An old Android tablet as the control panel for your PC and your home.**

DeckPad started as a do-it-yourself Stream Deck: a grid of buttons to open apps on a PC. It has grown into a
desk panel that also shows what is playing and how the PC is doing, controls the blinds and the air conditioners
from a drawing of the house, and shows the electricity and the weather. It runs on a tablet from 2013, on the local
network. Only the air conditioners need an account, and only they and the weather use the internet.

![Home page with clock, weather, PC stats and now playing](docs/images/home.png)

![House page with the blinds and air conditioners of each room](docs/images/house.png)

![Energy page with the estimated bill and a chart of the last 30 days](docs/images/energy.png)

| Air conditioner | Weather |
|---|---|
| ![Controls of an air conditioner](docs/images/climate.png) | ![Weather of the next hours and days](docs/images/weather.png) |

Names of rooms and places are blurred.

## What it does

### PC

- **Apps:** a grid of tiles with icons that opens apps, games, Steam shortcuts and websites
- **Media:** what is playing (title, artist, cover art, progress), with playback and volume controls
- **Shortcuts:** any keyboard shortcut, such as Discord mute or a screenshot, plus sleep and lock
- **Stats:** processor, memory and graphics card load. Graphics card values need an AMD card, and the processor
  temperature appears while MSI Afterburner is open

### Home

- **House:** a drawing with every room, by day and by night, with the weather outside
- **Blinds:** open, stop and close Shelly 2PM devices, one by one or all at once
- **Air conditioners:** power, temperature, mode and fan of Samsung units, through SmartThings
- **Energy:** live power from Shelly EM meters, including when the house produces more than it uses
- **Electricity bill:** estimated cost today, so far and at the end of the billing period, with a two-price tariff,
  and a chart of the last 30 days
- **Weather:** now, the next hours and the next days
- Shelly devices are found automatically and controlled directly over the local network

### Everywhere

- Full screen dark interface whose colours follow the cover art, in landscape and portrait
- The tablet finds the PC by itself and reconnects automatically
- Changes to buttons and icons appear as soon as they are saved
- A pairing code, so only your tablet can trigger actions

## How it works

A Java agent runs in the Windows system tray. A native Android app draws the pages and talks only to the agent,
which runs the actions on the PC and talks to the devices of the house.

```mermaid
flowchart LR
  subgraph Tablet["Android tablet (Java, API 19+)"]
    UI["Home, Apps and House pages"]
  end
  subgraph PC["PC agent (Java 21, Windows)"]
    SRV["WebSocket and HTTP server"]
    SRV --> ACT["Actions and shortcuts"]
    SRV --> INFO["Now playing and PC stats"]
    SRV --> HOUSE["House"]
  end
  UI <-->|"Wi-Fi, pairing code"| SRV
  ACT --> APPS["Apps, games, Windows"]
  HOUSE <-->|"local HTTP"| SHELLY["Shelly blinds and energy meters"]
```

- The tablet never sends commands, only the id of a button or device and, for blinds, one of four fixed actions.
  What a button does lives in `buttons.json` on the PC.
- The agent only measures and asks for updates while a tablet is connected. The exception is the meter used for the
  bill, which is read once a minute.
- Everything goes through the PC, so the panel works while the PC is on.

The reasons behind these choices are in [`docs/decisions`](docs/decisions).

### DeckPad or Home Assistant?

[Home Assistant](https://www.home-assistant.io) supports far more devices and automations, but needs a machine that
is always on. DeckPad is for controlling a few things from the desk while the PC is on, with nothing else to run.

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
enter the pairing code: the tablet finds the PC by itself. If your network blocks that,
also enter the PC's local IP (`ipconfig`). Use the settings button at the bottom left to
change them later. The dot on it shows the state of the connection.

## Configuration

Everything is in `%APPDATA%\DeckPad`:

| File           | What it holds                                             |
|----------------|-----------------------------------------------------------|
| `buttons.json` | the buttons of the Home and Apps pages                    |
| `icons\`       | one PNG for each button, named after its id               |
| `house.json`   | names and addresses of the Shelly devices (made by the agent) |
| `energy.json`  | the electricity tariff (optional)                         |
| `energy-history.json` | electricity bought and returned, by half hour (made by the agent) |
| `rooms.json`   | the drawing of the house (optional)                       |
| `smartthings.json` | where the SmartThings tool is (optional)              |
| `weather.json` | the place of the weather forecast (optional)               |
| `token.txt`    | the pairing code                                          |

### Buttons

Edit `%APPDATA%\DeckPad\buttons.json` and save it. The tablet updates within a few seconds, and
tells you if the file has an error (the previous buttons keep working until it is fixed).
Buttons with the `media`, `keys` and `system` actions appear on the Home page, all others on the Apps page.
The symbols on the Home page are chosen from the `id`, so keep names like `play-pause`, `next`, `vol-up`, `mute`, `screenshot` or `sleep`.

```json
[
  {"id": "spotify", "label": "Spotify", "action": "open", "target": "spotify:"},
  {"id": "play-pause", "label": "Play / Pause", "action": "media", "target": "play_pause"},
  {"id": "screenshot", "label": "Screenshot", "action": "keys", "target": "win+printscreen"},
  {"id": "app-firefox", "label": "Firefox", "action": "launch", "target": "C:/Users/me/AppData/Roaming/Microsoft/Windows/Start Menu/Programs/Firefox.lnk"}
]
```

| Action   | Target                                                                       |
|----------|------------------------------------------------------------------------------|
| `open`   | `spotify:`, `discord://`, `steam://...`, or an `https://` URL                |
| `launch` | path to a `.lnk`, `.exe` or `.url` file (Start Menu shortcuts, Steam games)  |
| `media`  | `play_pause`, `next`, `previous`, `stop`, `volume_up`, `volume_down`, `mute` |
| `keys`   | a shortcut such as `ctrl+shift+m`, `win+printscreen` or `f13`                 |
| `system` | `sleep` (asks for a second tap) or `lock`                                    |

#### Muting Discord

Discord only reacts to `ctrl+shift+m` while its window is active, so use a global keybind on a key
that no keyboard has:

1. Add `{"id": "discord-mute", "label": "Discord mute", "action": "keys", "target": "f13"}` (it is in the default file).
2. In Discord open User Settings > Keybinds, add a keybind with the action *Toggle Mute* and click *Record Keybind*.
3. Tap *Discord mute* on the tablet, so Discord records F13, and stop recording. The tablet sends the key, so your
   keyboard does not need to have it.

### Icons

```
powershell -ExecutionPolicy Bypass -File tools\generate-icons.ps1
```

This creates `%APPDATA%\DeckPad\icons\<button id>.png` for every button it can.
Put your own PNG with the same name in that folder to override an icon.
Use `-Force` to regenerate everything.

### Blinds and energy meters (Shelly)

The page appears by itself when the agent finds a supported Shelly on the network of the PC. The Shelly app
is not needed on the PC, and neither is an account.

- Supported: Shelly 2PM (Plus and Gen3) in cover mode, and Shelly EM (first channel). Devices with a password are ignored.
- Hold a card to give it a name.
- A meter that never counted any energy is hidden. Values below 10 W are shown as zero.
- On an energy meter, a negative value means that more is produced than used.
- Names and addresses are kept in `%APPDATA%\DeckPad\house.json`. If the house has a second router, add its network
  there and restart the agent: `"networks": ["192.168.1"]`.

### Rooms

To see the blinds as a drawing of the house, create `%APPDATA%\DeckPad\rooms.json` and restart the agent. Floors go
from top to bottom and rooms from left to right. The devices are ids from `house.json`. `scene` is the furniture:
`bedroom`, `studio`, `kitchen` or `living`. The arrows open and close a blind, and stop it while it moves. Hold a window
to rename its blind. Blinds that are in no room stay in a list below.

```json
{
  "floors": [
    [ { "name": "Bedroom", "scene": "bedroom", "devices": ["shelly2pmg3-aabbccddeeff"] } ],
    [ { "name": "Kitchen", "scene": "kitchen", "devices": ["shelly2pmg3-112233445566", "shelly2pmg3-778899aabbcc"] } ]
  ]
}
```

### Air conditioners (Samsung SmartThings)

The agent uses the official SmartThings command line tool (it needs Node.js), which keeps the login. Internet is needed.

1. `npm install --prefix %LOCALAPPDATA%\DeckPad-smartthings --ignore-scripts @smartthings/cli`
2. `node %LOCALAPPDATA%\DeckPad-smartthings\node_modules\@smartthings\cli\dist\src\run.js devices --capability airConditionerMode`
   opens a login page in the browser and then lists the air conditioners.
3. Create `%APPDATA%\DeckPad\smartthings.json` with the full path of `run.js`:
   `{ "cli": "C:/Users/me/AppData/Local/DeckPad-smartthings/node_modules/@smartthings/cli/dist/src/run.js" }`
4. In `rooms.json`, add `"climate": "<device id>"` to each room with an air conditioner and restart the agent.

Touch the air conditioner of a room to control it. If the login ends, the page opens again and the tablet says so.

### Whole house

Below the house there are three buttons. They ask for a second tap, and the tablet says which devices did not answer.

- **Good morning** opens every blind.
- **Good night** closes every blind. The air conditioners stay as they are.
- **Leave home** closes every blind and turns off every air conditioner.

### Weather

Create `%APPDATA%\DeckPad\weather.json` and restart the agent. The forecast comes from [Open-Meteo](https://open-meteo.com),
which needs no account. Only the position is sent, rounded to about 10 km. Touch the weather to see the next hours and days.

```json
{ "place": "Porto", "latitude": 41.2, "longitude": -8.6 }
```

### Electricity bill

Create `%APPDATA%\DeckPad\energy.json` and restart the agent. `meter` is the id, in `house.json`, of the Shelly EM
between the house and the grid. This example has the Endesa Digital two-price tariff for 4.6 kVA in Portugal (2026):

```json
{
  "meter": "AABBCCDDEEFF",
  "plan": "Endesa Digital",
  "billingDay": 29,
  "offPeakStart": "22:00",
  "offPeakEnd": "08:00",
  "peakPrice": 0.174177,
  "offPeakPrice": 0.119112,
  "powerPrice": 0.4076,
  "taxPerKwh": 0.001,
  "audiovisualPerMonth": 2.85,
  "feePerMonth": 0.07,
  "vat": 0.23,
  "reducedVat": 0.06,
  "reducedVatKwh": 200
}
```

- Prices are without VAT: per kWh, and `powerPrice` per day. The reduced VAT applies to the first `reducedVatKwh`
  of each 30 days.
- The same hours are used every day, as in the Portuguese daily cycle. The weekly cycle is not supported.
- The forecast needs 3 complete days. It uses the average of the last 30.
- It is an estimate. The reasons are in [decision 009](docs/decisions/009-electricity-bill-from-meter-counters.md).

## Security

- Every connection, and every icon or cover request, must present the pairing code.
- The tablet only connects to a PC that proves it knows the pairing code when it is found automatically.
- The tablet sends button IDs only, never commands.
- Targets for `open` are validated against an allow-list of schemes, and `launch` only runs `.lnk`, `.exe` and `.url` files.
- For blinds, the tablet can only open, close, stop or set a position. The agent only searches private networks.
- Traffic is **not encrypted** (`ws://`, `http://`), so use it on a trusted home network.

## Tested on

- PC: Windows 11, Java 21, AMD graphics card
- Tablet: Samsung Galaxy Tab 3 10.1 (Android 4.4.2, a 2013 device)
- House: Shelly Plus 2PM, Shelly 2PM Gen3 and Shelly EM, on two networks

## Roadmap

**Done**

- [x] Apps, media controls, keyboard shortcuts and system actions
- [x] Now playing, PC stats, colours from the cover art
- [x] Pairing code, automatic discovery, live reload
- [x] System tray icon, standalone `.exe`, start with Windows
- [x] Shelly blinds and energy meters
- [x] Electricity bill estimate

**Next**

- [ ] Doorbell alert with a picture
- [ ] Electric car battery and charging state
- [ ] Dim the screen at night

**Later**

- [ ] Installer
- [ ] Graphics card stats for NVIDIA and Intel
- [ ] Button state feedback (e.g. muted microphone)
- [ ] Script actions

## Tech stack

Java 21, Javalin, Jackson, JNA, Maven, jpackage · Android (Java, API 19), OkHttp · PowerShell (icon generation, Windows media session)
