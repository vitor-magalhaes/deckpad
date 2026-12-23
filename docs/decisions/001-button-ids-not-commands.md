# 001: The tablet sends button IDs, not commands

## Context
The first prototype sent the target to open (for example `spotify:`) from the tablet to the agent. That means anything able to talk to the agent could ask it to open arbitrary targets, and later, to run programs or scripts.

## Decision
The agent owns the configuration (`buttons.json`). It sends the tablet only the `id` and `label` of each button, and the tablet answers with `{"type":"press","id":"..."}`. Targets of `open` actions are also checked against an allow-list of URL schemes.

## Consequences
- A client can only trigger actions that the user configured on the PC.
- Adding or changing a button needs no change to the tablet app.
- The agent must be restarted to reload `buttons.json`.
