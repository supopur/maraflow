---
title: SR (Set-Dominant Latch)
tags: [bool, latch, bistable, sr]
level: reference
see: [blocks/Bool.RS, getting-started/first-latch]
---

`Bool.SR` is a **set-dominant** bistable flip-flop. It suits cases where a simultaneous Set (`S=1`) and Reset (`R=1`) must keep the output `Q` on, for example an alarm latch that a held acknowledge button must not clear while the alarm is still active. For start/stop circuits where Stop must win, [RS](help:blocks/Bool.RS) is the right latch.

{{auto:image}}

## Truth Table

| `S` | `R` | `Q` (next) | `nQ` (next) |
|---|---|---|---|
| `0` | `0` | Hold `Q` | Hold `nQ` |
| `1` | `0` | `1` | `0` |
| `0` | `1` | `0` | `1` |
| `1` | `1` | `1` (Set wins) | `0` |

`S` and `R` act on the level, evaluated once per scan. `Q` starts at `0` after power-up, a program upload or a PLC Stop; the latch is not retained. With `En=0` the outputs are not updated and keep their last values.

## Example

Tank high-level alarm with an acknowledge button:

```fbd
block alarm IO.IREF at 2,4  channel=DI2 name=HighLevel
block ack   IO.IREF at 2,5  channel=DI3 name=Ack
block latch Bool.SR at 13,1 name=AlarmSR
block lamp  IO.OREF at 30,3 channel=DO4 name=AlarmLamp
wire alarm.Y -> latch.S
wire ack.Y   -> latch.R
wire latch.Q -> lamp.X
live alarm.Y=1 ack.Y=1 latch.Q=1 latch.nQ=0
caption "The level switch DI2 sets the alarm lamp DO4. The operator holds Acknowledge (DI3) while the level is still high: Set wins and the lamp stays on until DI2 drops."
```

{{auto:pins}}

{{auto:facts}}
