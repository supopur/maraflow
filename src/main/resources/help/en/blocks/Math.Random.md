---
title: Random (Random Number)
tags: [math, random, rng, dice, simulation]
level: reference
see: [blocks/Main.Timers.PulseGen, blocks/Bool.R_TRIG, concepts/data-types]
---

`Math.Random` produces a random number between `Min` and `Max`. A new number is drawn on every rising edge (`0 -> 1`) of `Trig`, and `Y` holds it until the next edge. Typical uses are presence simulation (random light patterns), random delays, test signals, and games.

On the PLC the numbers come from the hardware random number generator of the processor. The simulator uses a software generator, so its sequence differs from the PLC.

{{auto:image}}

## Behaviour

- **First scan**: the block draws one number on its first enabled scan, even without an edge on `Trig`.
- **Trig defaults to `1`**: with `Trig` left unconnected there is never a rising edge after the first scan, so `Y` keeps that one value. New numbers need a pulse on `Trig` (for example from `Main.Timers.PulseGen` or a button through `Bool.R_TRIG`).
- **Range**: `Min` and `Max` are both included. If `Min` is greater than `Max`, the two are swapped. If they are equal, `Y = Min`.
- `En = 0`: no new numbers are drawn and `Y` keeps its last value.

## Data Type

The data type is configurable (Data Type in Block Properties, default `INT`).

| Data Type | Result |
|---|---|
| `INT`, `LONG` | Whole number, every value from `Min` to `Max` equally likely (`Min = 1`, `Max = 6` gives `1..6`). |
| `FLOAT` | Real number spread evenly between `Min` and `Max`. |

The drawn value is stored internally as a `FLOAT`. Whole numbers are exact up to `16777216`; with `LONG` ranges beyond that, the last digits are rounded.

## Example

Presence simulation for a house during holidays: every 10 minutes a new random number decides whether the living room light is on, so it is on about 40 % of the time in an irregular pattern.

```fbd
block clk Main.Timers.PulseGen at 1,3  name=Every10min { THi=1000 TLo=599000 }
block rnd Math.Random          at 13,2 name=Draw { Min=1 Max=100 }
block gt  Main.Comparators.GT  at 26,1 name=LightOn { X2=60 }
block lmp IO.OREF              at 38,3 channel=DO7 name=LivingRoom
wire clk.Q -> rnd.Trig
wire rnd.Y -> gt.X1
wire gt.Y  -> lmp.X
live clk.Q=0 rnd.Y=73 gt.Y=1
caption "The last draw was 73, above 60, so the light on DO7 is on until the next draw in 10 minutes."
```

{{auto:pins}}

{{auto:facts}}
