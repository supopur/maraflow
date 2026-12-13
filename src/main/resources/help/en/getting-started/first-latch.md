---
title: "First Circuit: Start / Stop of a Motor"
tags: [fbd, latch, rs, start, stop, motor, beginner]
level: beginner
see: [getting-started/scan-cycle, getting-started/simulate, blocks/Bool.RS, blocks/Bool.SR]
---

# First Circuit: Start / Stop of a Motor

The most common circuit in automation: a motor starts with a **Start** push button and keeps running after the button is released, until someone presses **Stop**. A push button gives `1` only while it is held, so the PLC has to remember that the motor was started. A **latch** (memory) block does exactly that.

## The circuit

- `DI2`: Start push button (normally open)
- `DI3`: Stop push button
- `DO4`: motor contactor

```fbd
block start IO.IREF at 2,3 channel=DI2
block stop  IO.IREF at 2,4 channel=DI3
block rs    Bool.RS at 12,0 name=MotorLatch
block motor IO.OREF at 24,2 channel=DO4
wire start.Y -> rs.S
wire stop.Y  -> rs.R
wire rs.Q    -> motor.X
caption "Start (DI2) sets the latch, Stop (DI3) resets it, the latch output Q drives the motor (DO4)."
```

How it behaves:

1. Start is pressed: `S = 1`, the latch sets, `Q = 1` and the motor runs.
2. Start is released: `S = 0`, but `Q` stays `1`. The latch remembers.
3. Stop is pressed: `R = 1`, the latch resets, `Q = 0` and the motor stops.

## Building the circuit

1. Two **I/O > IREF** blocks and one **I/O > OREF** block are dragged onto the page. A double-click on each opens its properties, where the channel is chosen (`DI2`, `DI3`, `DO4`).
2. A **Bool > RS** block goes between them.
3. Wires are drawn by dragging from an output pin (right side of a block) to an input pin (left side).
4. `F5` starts the simulation. A click on `DI2` presses Start (a second click releases it): `DO4` turns on and stays on. Two clicks on `DI3` press and release Stop: `DO4` turns off. More in [Simulating a Program](help:getting-started/simulate).

## Why RS and not SR

What if both buttons are pressed at the same time? [RS](help:blocks/Bool.RS) is **reset-dominant**: when `S = 1` and `R = 1`, the output goes to `0`. Stop wins, which is the right behaviour for a motor. [SR](help:blocks/Bool.SR) is **set-dominant**: Set wins. It suits only places where staying on is the safe state.

> **Wiring safety:** on a real machine the Stop button is usually wired as normally closed, so a broken wire stops the motor. Then the input is `1` when all is well, and it is inverted before `R` (with **Negate Pin** in the context menu of the `R` pin, or with a [Not](help:blocks/Bool.Not) block).
