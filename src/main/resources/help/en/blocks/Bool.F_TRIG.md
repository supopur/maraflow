---
title: F_TRIG (Falling Edge Detector)
tags: [bool, edge, f_trig, falling, one-shot]
level: reference
see: [blocks/Bool.R_TRIG, blocks/Main.Timers.PulseLen, getting-started/timers-and-edges]
---

`Bool.F_TRIG` sets `Q=1` for exactly one scan when `Clk` changes from `1` to `0`. On every other scan `Q=0`. It reacts when something stops or is released: a motor switching off, a part leaving a sensor, a button being let go.

{{auto:image}}

## Behaviour

| `Clk` (previous scan) | `Clk` (now) | `Q` |
|---|---|---|
| `1` | `0` | `1` (one scan) |
| `0` | `0` | `0` |
| any | `1` | `0` |

- The pulse lasts one scan of the block's thread. `Q` should be read in the same thread; a slower thread can miss it.
- `Clk` is sampled once per scan, so a `1 -> 0 -> 1` dip between two scans is not detected.
- First scan: the previous value starts as `0`, so nothing fires at start-up even if `Clk` is `0`. If `Clk` is `1` at start-up, the first fall produces a pulse.

## Notes

With `En=0` the block treats `Clk` as `0`. If `Clk` is `1` at the moment `En` drops to `0`, `Q` pulses once, just as if `Clk` had fallen. After that `Q` stays `0` while the block is disabled.

## Example

Cooling fan run-on for an electric heater: the fan keeps blowing for 60 s after the heater switches off, so no residual heat builds up in the housing.

```fbd
block heat IO.IREF              at 2,5  channel=DI2 name=Heater
block fall Bool.F_TRIG          at 14,2 name=HeaterOff
block run  Main.Timers.PulseLen at 30,1 name=FanRunOn { Len=60000 }
block fan  IO.OREF              at 46,3 channel=DO3 name=Fan
wire heat.Y -> fall.Clk
wire fall.Q -> run.In
wire run.Q  -> fan.X
live heat.Y=0 fall.Q=0 run.Q=1
caption "The heater contact DI2 has just dropped to 0: HeaterOff pulsed once and FanRunOn keeps the fan on DO3 running for 60 s."
```

{{auto:pins}}

{{auto:facts}}
