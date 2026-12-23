# 003: Javalin instead of Spring Boot for the agent

## Context
The agent runs all the time in the system tray and only needs a WebSocket endpoint, some JSON and a few OS calls.

## Decision
Use Javalin (embedded Jetty) with Jackson, packaged as a single jar and then as a `.exe` with `jpackage`.

## Consequences
- Small footprint and fast startup, which suits a background program.
- No dependency injection or auto-configuration, so wiring is manual. That is fine at this size.
- Spring Boot would be reasonable if the agent grows into a larger application.
