---
title: Timers and Edge Detection
tags: [timer, ton, tof, tp, pulse, edge, r_trig, f_trig, singlepulse]
level: beginner
see: [getting-started/scan-cycle, getting-started/traffic-light, blocks/Main.Timers.Timer]
---

# Timers and Edge Detection

A PLC program never stops to wait: it runs its [scan](help:getting-started/scan-cycle) again and again. So "wait 5 seconds" is not a pause in the program. A timer block keeps counting from scan to scan and switches its output when the time is up. Times are in milliseconds (`1000` = 1 s).

## The Timer block

[Timer](help:blocks/Main.Timers.Timer) has three modes, selected with **Timer Mode** in the block properties; the block shows the mode (`TON`, `TOF`, `TP`):

| Mode | What it does | Typical use |
|---|---|---|
| `TON` on-delay | `Q` turns on when `In` has been on for `PT` | start a motor 3 s after the button, ignore short glitches |
| `TOF` off-delay | `Q` turns on with `In` and turns off `PT` after `In` went off | run a fan on after a motor stops |
| `TP` pulse | a rising edge of `In` gives a pulse of length `PT` on `Q` | a horn for 2 s, a fixed-length output |

`ET` shows the elapsed time in ms.

### Example: fan after-run (TOF)

A cooling fan has to keep running for 30 s after the motor stops:

```fbd
block run IO.IREF           at 2,4  channel=DI2
block tmr Main.Timers.Timer at 12,1 name=FanAfterRun mode=TOF { PT=30000 }
block fan IO.OREF           at 26,3 channel=DO3
wire run.Y -> tmr.In
wire tmr.Q -> fan.X
live run.Y=0 tmr.Q=1 tmr.ET=12000
caption "The motor (DI2) has just stopped. The fan (DO3) keeps running until 30 s have passed; ET shows 12 s so far."
```

## Other timing blocks

- [PulseGen](help:blocks/Main.Timers.PulseGen): blinks: `Q` is on for `THi` ms and off for `TLo` ms, repeatedly. For a warning lamp or a periodic poll.
- [PulseLen](help:blocks/Main.Timers.PulseLen): a rising edge of `In` gives a pulse of `Len` ms.
- [TONR](help:blocks/Main.Timers.TONR): an on-delay that remembers the time when `In` goes off, for run-hour counters.
- [WeeklySchedule](help:blocks/Main.Timers.WeeklySchedule): on and off at set times of the week.

## Edges: reacting to the change, not to the state

A push button is `1` for as long as it is held, which can be hundreds of scans. Often something should happen **once**, at the moment the signal changes. That moment is an **edge**:

- [R_TRIG](help:blocks/Bool.R_TRIG): `Q = 1` for one scan when `Clk` goes from `0` to `1` (rising edge).
- [F_TRIG](help:blocks/Bool.F_TRIG): `Q = 1` for one scan when `Clk` goes from `1` to `0` (falling edge).

Counters ([CTU](help:blocks/Main.Counters.CTU)) and [Toggle](help:blocks/Bool.Toggle) already react to edges themselves; they need no extra R_TRIG in front of them.

### Example: alarm horn with acknowledge

A horn must sound when an alarm appears. The operator silences it with Acknowledge. If the alarm is still active after that, the horn must stay silent; only a new alarm sounds it again:

```fbd
block alarm IO.IREF       at 2,4  channel=DI4
block edge  Bool.R_TRIG   at 12,1 name=NewAlarm
block ack   IO.IREF       at 23,4 channel=DI5
block latch Bool.RS       at 33,0 name=HornLatch
block horn  IO.OREF       at 46,2 channel=DO6
wire alarm.Y -> edge.Clk
wire edge.Q  -> latch.S
wire ack.Y   -> latch.R
wire latch.Q -> horn.X
caption "A new alarm on DI4 sets the horn latch once. Acknowledge (DI5) silences it, and it stays silent while DI4 is still on."
```

Without `NewAlarm`, the still active alarm would set the latch again in the very next scan, and Acknowledge would not silence the horn.

## Timers and Edges in Structured Text

In ST the same blocks are `TON`, `TOF`, `TP`, `R_TRIG` and `F_TRIG`; `PT` is in milliseconds:

```st
// On-delay: DO3 turns on 1500 ms after DI2 turns on
Delay_TON(IN := DI2, PT := 1500);
DO3 := Delay_TON.Q;

// Rising edge: REG_0 grows by 1 once per button press
BtnEdge_R_TRIG(CLK := DI7);
IF BtnEdge_R_TRIG.Q THEN
    REG_0 := REG_0 + 1;
END_IF;
```
