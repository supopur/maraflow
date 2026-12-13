---
title: RS (Reset-Dominant Latch)
tags: [bool, latch, bistable, rs]
level: reference
see: [blocks/Bool.SR, getting-started/first-latch]
---

`Bool.RS` is a **reset-dominant** bistable flip-flop. It suits safety-critical start/stop latches where a simultaneous Stop (`R=1`) and Start (`S=1`) must keep the output `Q` off.

{{auto:image}}

## Truth Table

| `S` | `R` | `Q` (next) | `nQ` (next) |
|---|---|---|---|
| `0` | `0` | Hold `Q` | Hold `nQ` |
| `1` | `0` | `1` | `0` |
| `0` | `1` | `0` | `1` |
| `1` | `1` | `0` (Reset wins) | `1` |

## Example

Motor start/stop with two push buttons:

```fbd
block start IO.IREF at 2,4  channel=DI2 name=Start
block stop  IO.IREF at 2,5  channel=DI3 name=Stop
block latch Bool.RS at 13,1 name=MotorRS
block motor IO.OREF at 30,3 channel=DO4 name=Contactor
wire start.Y -> latch.S
wire stop.Y  -> latch.R
wire latch.Q -> motor.X
live start.Y=1 stop.Y=1 latch.Q=0 latch.nQ=1
caption "A press of Start (DI2) sets the latch and the motor contactor on DO4 stays on. Here both buttons are pressed at once: Stop (DI3) wins and Q=0."
```

{{auto:pins}}

{{auto:facts}}
