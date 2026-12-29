# 008: Shelly blinds and energy meters through the agent

## Context

The tablet should also control the blinds and show the energy balance of the house. Everything is made by
Shelly. The tablet is only used while the PC is on, and there is no other machine that is always on.

## Decision

- The agent talks to each device over its local HTTP API. No Shelly account, cloud or extra server is used.
- The agent finds the devices by asking every address of the network of the PC for `/shelly`, which only reads.
  Other private networks can be added in `house.json`, for houses with two routers.
- Devices are remembered by their id, so a new IP address does not lose their name.
- The tablet sends a device id and one of `open`, `close`, `stop` or `position`. The agent builds the request.
- A command to a blind is never queued or repeated. Other buttons are sent again after reconnecting, but a
  blind must not move by surprise later.

## Consequences

- Nothing works while the PC is off. The Shelly app still does.
- Percentages only exist on blinds that were calibrated in the Shelly app.
- Devices protected with a password are ignored for now.
- Home Assistant would support more brands, but needs a machine that is always on.
