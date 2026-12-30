# 011: Weather from Open-Meteo

## Context

The tablet should show the weather outside and a forecast.

## Decision

- The agent reads Open-Meteo, which is free for personal use and needs no account or key.
- The position is written by hand in `weather.json`. It is never guessed from the address of the network.
- It is rounded to one decimal, about 10 km, so the service does not learn where the house is.
- It is read at most every 15 minutes, and only while a tablet is connected.

## Consequences

- The temperature is the one of a weather model, not of a sensor at the house.
- After two hours without an answer, a new tablet connection shows no weather.
