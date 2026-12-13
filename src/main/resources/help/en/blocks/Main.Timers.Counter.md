---
title: Counter (Up/Down Counter)
tags: [counter, ctud, up, down, count]
level: reference
see: [blocks/Main.Counters.CTU, blocks/Main.Counters.CTD, getting-started/traffic-light]
---

`Main.Timers.Counter` is an up/down counter. Each rising edge (`0 -> 1`) of `CU` adds `1` to `CV`, each rising edge of `CD` subtracts `1`. `Q` is `1` while `CV >= PV`. Typical uses are counting parts, cycles or button presses, and tracking how many items are inside a zone (in on `CU`, out on `CD`).

{{auto:image}}

## Behaviour

On every scan with `En=1` the inputs are checked in this order:

1. `R=1`: `CV` becomes `0`. Edges on `CU` and `CD` are ignored.
2. `LD=1`: `CV` takes the value of `LV`. Edges are ignored.
3. Otherwise `CU` and `CD` edges are counted.

`R` and `LD` act on the level, not the edge: while they stay `1`, `CV` is held at `0` or `LV`.

- Only `0 -> 1` transitions count. A held `CU` counts once. Each input must go back to `0` for at least one scan before the next count, so pulses shorter than one scan of the block's thread can be missed.
- If `CU` and `CD` both rise in the same scan, they cancel out (as long as `CV` is not negative).
- `CD` stops at `0`: it never takes `CV` below zero. `LD` can still load a negative `LV`; `CU` then counts up from there.
- There is no upper stop. `CV` keeps counting past `PV`; `CV` is a 32-bit signed value.
- `Q` is compared on every scan, so a new `PV` takes effect at once. With `PV=0` (or a negative `PV`), `Q` is always `1`.
- The counter does not reset itself when `Q` turns on. A repeating count needs `Q` wired back to `R` (or a pulse on `LD`).

## Enable and Start-up

With `En=0` the block does nothing: `CV` and `Q` hold their values and edges are not seen. If `CU` rose while the block was disabled, that edge is counted on the first enabled scan.

`CV` starts at `0` after power-up, a program upload and a PLC Stop. If `CU` or `CD` is already `1` on the first scan, that counts as an edge. A count survives a power cut when `CV` is stored in a retentive register and loaded back through `LV` with a pulse on `LD` at start-up.

## Example

```fbd
block part IO.IREF             at 2,4  channel=DI2 name=PartSensor
block rst  IO.IREF             at 2,6  channel=DI3 name=EmptyBtn
block cnt  Main.Timers.Counter at 14,1 name=BoxFill { PV=24 }
block full IO.OREF             at 27,3 channel=DO4 name=BoxFull
wire part.Y -> cnt.CU
wire rst.Y  -> cnt.R
wire cnt.Q  -> full.X
live part.Y=0 rst.Y=0 cnt.Q=1 cnt.CV=24
caption "Each part on sensor DI2 adds 1. At 24 parts DO4 signals a full box; button DI3 resets the count for the next box."
```

{{auto:pins}}

{{auto:facts}}
