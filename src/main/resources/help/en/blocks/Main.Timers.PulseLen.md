---
title: PulseLen (Pulse Stretcher)
tags: [timer, pulse, stretch, tp, monostable]
level: reference
see: [blocks/Main.Timers.Timer, blocks/Main.Timers.SinglePulse, getting-started/timers-and-edges]
---

`Main.Timers.PulseLen` turns a rising edge (`0 -> 1`) of `In` into a pulse of fixed length: `Q` goes to `1` and stays there for `Len` milliseconds, however long `In` stays on. Typical uses are stretching a short sensor pulse so a horn or lamp is noticeable, and driving a valve for a fixed time from a push button. It behaves like the `TP (Pulse)` mode of [Timer](help:blocks/Main.Timers.Timer), without the `ET` output.

{{auto:image}}

## Behaviour

- Only a rising edge of `In` starts a pulse. If `In` is still `1` when the pulse ends, no new pulse starts until `In` has been `0` for at least one scan.
- The pulse is not retriggerable. Edges of `In` during a running pulse are ignored; they do not extend the pulse.
- `Len` is read on every scan. Lowering it during a pulse can end the pulse at once. A negative `Len` counts as `0`.
- With `En=0`, `Q=0` and a running pulse is cancelled. If `In` is `1` when `En` returns to `1`, a new pulse starts.
- After power-up, a program upload or a PLC Stop, an `In` that is already `1` on the first scan counts as a rising edge.

## Timing Resolution

The block adds the period of its thread to its internal time on every scan (`T:4` 5 ms, `T:3` 20 ms, `T:2` 100 ms, `T:1` 1000 ms), including the scan that sees the edge. The pulse therefore lasts `Len` rounded up to whole periods, minus one period. Example: `Len=1000` in `T:2` keeps `Q=1` for 9 scans (900 ms). A `Len` not longer than one period produces no pulse at all, so `Len` should be at least two periods.

## Example

```fbd
block door IO.IREF              at 2,4  channel=DI3 name=DoorSw
block hold Main.Timers.PulseLen at 14,1 name=Chime { Len=2000 }
block horn IO.OREF              at 27,3 channel=DO4 name=ChimeOut
wire door.Y -> hold.In
wire hold.Q -> horn.X
live door.Y=0 hold.Q=1
caption "A brief contact on door switch DI3 sounds the chime on DO4 for 2 s, even after DI3 has dropped back to 0."
```

{{auto:pins}}

{{auto:facts}}
