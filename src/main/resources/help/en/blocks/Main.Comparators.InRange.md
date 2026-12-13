---
title: InRange (Range Check)
tags: [comparator, range, window, limits, alarm]
level: reference
see: [blocks/Main.Comparators.Hysteresis, blocks/Math.Clamp, blocks/Main.Comparators.GE]
---

`Main.Comparators.InRange` is a window comparator. `Y = 1` while `In` lies between `Min` and `Max`, otherwise `Y = 0`. Typical uses are "value OK" signals, permissives and alarms: pressure within limits, a position inside a window, or an entered value that is valid.

{{auto:image}}

## Behaviour

```
Y = 1   if Min <= In <= Max     (both limits included)
Y = 0   otherwise
```

- If `Min` is greater than `Max`, the two limits are swapped.
- An `In` that is not a valid number (NaN) gives `Y = 0`.
- `En = 0`: the block does not evaluate and `Y` keeps its last value.
- The check has no hysteresis. If `In` is noisy near a limit, `Y` can flicker; a filter on `In` or `Main.Comparators.Hysteresis` avoids that.

## Data Type

The data type of `In`, `Min` and `Max` is configurable (Data Type in Block Properties, default `INT`); `Y` is always `BOOL`. `INT` and `LONG` compare exact whole numbers. Values with decimals need `FLOAT`.

## Example

Machine release only while the air pressure is within limits. `AirBar` stands for the pressure in bar, scaled from a transmitter elsewhere in the program; the release signal goes to `DO3`.

```fbd
block p   Visual.Vars.FloatVar     at 1,2  name=AirBar
block rng Main.Comparators.InRange at 14,1 name=PressOK type=FLOAT { Min=5.5 Max=7.0 }
block out IO.OREF                  at 27,3 channel=DO3
wire p.Y   -> rng.In
wire rng.Y -> out.X
live p.Y=6.2 rng.Y=1
caption "PressOK is 1 while AirBar is between 5.5 and 7.0 bar, including both limits."
```

{{auto:pins}}

{{auto:facts}}
