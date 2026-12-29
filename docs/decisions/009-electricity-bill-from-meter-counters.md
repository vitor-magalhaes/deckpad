# 009: Electricity bill from the counters of the meter

## Context

The House page should show how much electricity was bought and what it will cost. The agent only runs while the
PC is on, but the house uses electricity all day.

## Decision

- The agent reads the total counters of the Shelly EM once a minute and keeps the differences by half hour.
  The counters keep running while the PC is off, so no energy is missed.
- The energy of a gap is spread evenly over its hours.
- Only the energy is kept. Prices are applied when the bill is shown, so a corrected tariff also fixes the past.
- The tariff is written by hand in `energy.json`. Prices depend on the contract, and no public source has them all.
- The history file of the meter is not read by the agent: it takes about 5 minutes and has missing days.

## Consequences

- After a gap, the total is right but the division between the two prices, and between days, is approximate.
- The official meter balances bought and returned energy every 15 minutes, and the Shelly does not. With solar
  panels, the estimate can be a little above the real bill.
- Electricity sold to the grid is not counted.
