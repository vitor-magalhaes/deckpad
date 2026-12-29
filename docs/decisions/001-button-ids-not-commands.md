# 001: The tablet sends button IDs, not commands

## Context
The first prototype sent the target to open (for example `spotify:`) from the tablet to the agent. That means anything able to talk to the agent could ask it to open arbitrary targets, and later, to run programs or scripts.

## Decision
The agent owns the configuration (`buttons.json`). It sends the tablet only what is needed to draw each button: `id`, `label`, the kind of `action` (so the app can place media buttons on the Home page) and the name of its icon, if there is one. The tablet answers with `{"type":"press","id":"..."}`. The `target` never leaves the PC. Targets of `open` actions are checked against an allow-list of URL schemes, and `launch` only runs `.lnk`, `.exe` and `.url` files.

Icons are plain PNG files in `%APPDATA%\DeckPad\icons`, served over HTTP by the agent. Each request must carry the pairing code, and only file names matching `[\w.-]+.png` inside that folder are served.

## Consequences
- A client can only trigger actions that the user configured on the PC.
- Adding or changing a button needs no change to the tablet app.
- The agent reloads `buttons.json` when it changes and sends the new buttons to the tablet.
- Anyone with the pairing code can read the icon images, which is acceptable because they contain nothing sensitive.