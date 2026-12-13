---
title: R_TRIG (Rising Edge Detector)
tags: [bool, edge, r_trig, rising, one-shot]
level: reference
see: [blocks/Bool.F_TRIG, blocks/Main.Timers.SinglePulse, getting-started/timers-and-edges]
---

`Bool.R_TRIG` sets `Q=1` for exactly one scan when `Clk` changes from `0` to `1`. On every other scan `Q=0`. It turns a level signal into an event: starting something once per button press, counting an event, or making a set input react to the press rather than to the held button.

[SinglePulse](help:blocks/Main.Timers.SinglePulse) does the same with an input named `In`. The `1 -> 0` transition is detected by [F_TRIG](help:blocks/Bool.F_TRIG).

{{auto:image}}

## Behaviour

| `Clk` (previous scan) | `Clk` (now) | `Q` |
|---|---|---|
| `0` | `1` | `1` (one scan) |
| `1` | `1` | `0` |
| any | `0` | `0` |

- The pulse lasts one scan of the block's thread. `Q` should be read in the same thread; a slower thread can miss it.
- `Clk` is sampled once per scan, so a `0 -> 1 -> 0` blip between two scans is not detected.
- First scan: the previous value starts as `0`. If `Clk` is already `1` on the first scan after power-up, a program upload or a PLC Stop, `Q` pulses once.
- With `En=0`, `Q=0` and the previous value is cleared. If `Clk` is `1` when `En` returns to `1`, `Q` pulses once.

## Example

Motor start/stop where the Start button acts only on its press. The set-dominant [SR](help:blocks/Bool.SR) latch would let a held Start button override Stop; with `R_TRIG` in front, `S` is `1` for one scan only.

```fbd
block start IO.IREF     at 2,5  channel=DI2 name=Start
block edge  Bool.R_TRIG at 13,2 name=StartEdge
block stop  IO.IREF     at 23,5 channel=DI3 name=Stop
block latch Bool.SR     at 31,1 name=Motor
block motor IO.OREF     at 46,3 channel=DO4 name=Contactor
wire start.Y -> edge.Clk
wire edge.Q  -> latch.S
wire stop.Y  -> latch.R
wire latch.Q -> motor.X
live start.Y=1 stop.Y=1 edge.Q=0 latch.Q=0 latch.nQ=1
caption "Start (DI2) is stuck at 1 and Stop (DI3) is pressed. The start edge is long gone, so Stop resets the latch and the contactor on DO4 is off."
```

{{auto:pins}}

{{auto:facts}}
