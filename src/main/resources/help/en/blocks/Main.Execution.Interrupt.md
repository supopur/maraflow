---
title: Interrupt (Hardware Edge Capture)
tags: [interrupt, exti, capture, pulse, period, edge, counter]
level: intermediate
see: [blocks/IO.Tachometer, blocks/IO.Encoder, concepts/execution-order]
---

`Main.Execution.Interrupt` watches a digital input with a hardware interrupt, so it catches edges that are much shorter than a scan. Between two scans the interrupt timestamps the edges in microseconds; when the block runs, it reports what happened on `Val` and raises `Flg`. It suits short pulses, pulse width signals (such as RC receiver or PWM feedback), periods, and fast edge counts.

{{auto:image}}

## Settings

In Block Properties:

- **Interrupt Pin**: the digital input (`DI..`). The chip has one interrupt line per pin number, shared by all ports, so two inputs on the same pin number cannot both be captured; the project check reports it.
- **Trigger Edge**: `Rising`, `Falling` or `Both`.
- **Capture Mode**: what `Val` reports.
  - `Pulse Width`: the length of the last high pulse (rising to falling edge) in microseconds. Trigger Edge is ignored in this mode.
  - `Period`: the time between the last two accepted edges in microseconds.
  - `Edge Count`: the number of edges since the last reset.
  - `GPIO State`: the input level (`0` or `1`) at the last edge, most useful with `Both`.
- **Latch Policy**: `Hold First Until Reset` keeps the first captured value until `Rst`; `Overwrite Latest` updates `Val` with every new capture.
- **Min Pulse** (`0..65535` us, default `50`): edges closer than this to the previous accepted edge are ignored, which filters contact bounce and glitches. `0` turns the filter off.
- **Simulated Capture**: the value the simulator uses for `Val` in `Pulse Width` and `Period` mode. It has no effect on the PLC.

## Flg and Rst

`Flg` becomes `1` with the first capture (in `Edge Count`: the first edge) and stays `1` until it is reset.

`Rst = 1` clears `Flg` after the block has written its outputs, so the scan with `Rst = 1` still shows the latched `Val` and `Flg = 1`. In `Edge Count` mode the reset also sets the count to `0`; in the other modes `Val` keeps its last value. `Rst` is level sensitive: while it stays `1`, `Flg` is `1` only in scans in which new captures arrived.

The input is set up for interrupts the first time the block runs with `En = 1`. With `En = 0` the block is not polled: `Val` and `Flg` keep their values and `Rst` is ignored. Edges that arrive meanwhile are still recorded (up to the limit in the notes) and are reported when `En` returns to `1`.

## Example

The throttle channel of an RC receiver (a `1000..2000` us pulse) on `DI2`, scaled to `0..100` % and used as the duty of a motor PWM.

```fbd
block ic  Main.Execution.Interrupt at 1,4  name=RcPulse
block sc  Math.Scale               at 17,3 name=ToPercent { Ilo=1000 Ihi=2000 Olo=0 Ohi=100 }
block pwm IO.PWM                   at 31,1 channel=PWM4 name=MotorPwm { Frq=20000 }
wire ic.Val -> sc.In
wire sc.Y   -> pwm.Dty
live ic.Val=1500 ic.Flg=1 sc.Y=50 pwm.Act=1
caption "Interrupt Pin = DI2, Capture Mode = Pulse Width, Latch Policy = Overwrite Latest. A 1500 us pulse gives 50 % duty."
```

## Notes

- If more than about `500` edges arrive between two executions of the block, the interrupt is paused until the next execution and further edges are lost. High rates need the block in a fast thread.
- In `Period` mode the first edge after start has no previous edge, so the first capture can be `0`. With `Hold First Until Reset`, one `Rst` pulse after start discards it.
- `Edge Count` is exact up to `16777216` edges; it needs a reset before that.

{{auto:pins}}

{{auto:facts}}
