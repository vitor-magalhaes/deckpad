# 006: Now playing from the Windows media session, through a PowerShell helper

## Context
The Home page shows what is playing on the PC. Windows exposes this (the same
information as the volume flyout) through a WinRT API, `GlobalSystemMediaTransportControlsSessionManager`,
which works with any player that integrates with the system media controls.
Java cannot call WinRT directly without a binding, and a native helper would need
extra tooling.

## Decision
A PowerShell script, bundled inside the agent jar, reads the media session and
prints JSON lines on stdout only when something changes. The agent starts it when
the first tablet connects and stops it 30 seconds after the last one leaves. It
exits by itself if the agent process disappears.

The cover art is downscaled by the script, kept in memory by the agent (only the
current one) and served over HTTP at `/cover`, protected by the pairing code,
instead of being sent through the WebSocket. The tablet animates the progress bar
from the last known position, so no message is sent every second.

## Consequences
- Works with Spotify, browsers and other players, but only with Windows PowerShell 5.1.
- While a tablet is connected, one extra PowerShell process runs (tens of MB of memory).
- Cover art and album name depend on what each player provides.
- A small native helper (for example in C#) would use fewer resources if this ever matters.