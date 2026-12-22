# DeckPad

Turn an Android tablet into a customizable Stream Deck for your PC.
A native Android app sends button presses to a lightweight Java agent
that runs in the system tray and launches apps, games and scripts.

## Why

Existing solutions are paid or hard to customize. This project is a
free, open and fully scriptable alternative, built as a learning project.

## Architecture

```mermaid
flowchart TB
  subgraph Tablet["Android tablet (Kotlin)"]
    UI[Button grid] --> WS[WebSocket client]
  end
  WS <-->|"USB (adb reverse) or Wi-Fi"| SRV
  subgraph PC["PC agent (Java)"]
    SRV[WebSocket server] --> EXE[Action executor]
    CFG[(buttons.json)] --> SRV
  end
  EXE --> APPS[Spotify, Steam, Discord, OBS]
```

## Roadmap

- [ ] Agent: WebSocket server that opens an app
- [ ] Android app: one button that triggers the agent
- [ ] Configurable button grid (JSON)
- [ ] System tray icon and start with Windows
- [ ] USB connection via `adb reverse`, Wi-Fi fallback
- [ ] Installer (`jpackage`)
- [ ] Button state feedback and profiles

## Tech stack

Java, Javalin, WebSocket, Kotlin, Jetpack Compose.

## Status

Work in progress.