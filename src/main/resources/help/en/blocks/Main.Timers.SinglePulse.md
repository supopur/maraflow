---
title: SinglePulse (One-Shot)
tags: [timer, edge, one-shot, pulse, r_trig]
level: reference
see: [blocks/Bool.R_TRIG, blocks/Bool.F_TRIG, blocks/Main.Timers.PulseLen, getting-started/timers-and-edges]
---

`Main.Timers.SinglePulse` sets `Q=1` for exactly one scan when `In` changes from `0` to `1`. On every other scan `Q=0`, no matter how long `In` stays on. It fits wherever an action must happen once per press or once per event, for example resetting a latch, loading a counter, or triggering a block that would otherwise act on every scan.

It works exactly like [R_TRIG](help:blocks/Bool.R_TRIG); only the pin name differs (`In` instead of `Clk`).

{{auto:image}}

## Behaviour

| Scan | `In` (previous) | `In` (now) | `Q` |
|---|---|---|---|
| Rising edge | `0` | `1` | `1` |
| Held | `1` | `1` | `0` |
| Falling or idle | any | `0` | `0` |

- The pulse lasts one scan of the block's thread. A block in a slower thread can miss it, and a block in a faster thread sees it for several of its own scans. `Q` belongs in the same thread.
- `In` is sampled once per scan. If `In` goes `0 -> 1 -> 0` between two scans, no pulse is produced.
- First scan: the previous value starts as `0`. If `In` is already `1` on the first scan after power-up, a program upload or a PLC Stop, `Q` pulses once.
- With `En=0`, `Q=0` and the block forgets the previous value of `In`. If `In` is `1` when `En` returns to `1`, `Q` pulses once.

## Example

```fbd
block ack   IO.IREF                 at 2,6  channel=DI3 name=AckBtn
block once  Main.Timers.SinglePulse at 12,3 name=AckPulse
block alarm IO.IREF                 at 20,4 channel=DI2 name=HighLevel
block latch Bool.RS                 at 31,1 name=AlarmLatch
block horn  IO.OREF                 at 43,3 channel=DO5 name=Horn
wire ack.Y   -> once.In
wire once.Q  -> latch.R
wire alarm.Y -> latch.S
wire latch.Q -> horn.X
live ack.Y=1 once.Q=0 alarm.Y=1 latch.Q=1 latch.nQ=0
caption "The acknowledge button DI3 is stuck on, but AckPulse reset AlarmLatch for one scan only. The new high level alarm on DI2 latches again and sounds the horn on DO5."
```

{{auto:pins}}

{{auto:facts}}
