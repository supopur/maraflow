---
title: Timer (TON / TOF / TP)
tags: [timer, ton, tof, tp, delay, pulse]
level: reference
see: [blocks/Main.Timers.TONR, blocks/Main.Timers.PulseLen, getting-started/timers-and-edges, concepts/execution-order]
---

`Main.Timers.Timer` is the general purpose timer. **Timer Mode** in Block Properties selects its behaviour: `TON (On-Delay)` (the default), `TOF (Off-Delay)` or `TP (Pulse)`. `PT` is the preset time in milliseconds and `ET` shows the elapsed time.

`TON` delays a start or confirms that a signal stays on, `TOF` keeps something running for a while after its command drops (fan run-on), and `TP` produces a fixed-length pulse from a short trigger.

{{auto:image}}

## Timer Mode

| Mode | `Q` | `ET` |
|---|---|---|
| `TON` | Rises when `In` has been `1` for `PT`. Falls as soon as `In=0`. | Counts up while `In=1`, stops at `PT`, returns to `0` when `In=0`. |
| `TOF` | `1` while `In=1`. After `In` falls it stays `1` for `PT`, then falls. | `0` while `In=1`, counts up after `In` falls, back to `0` one scan after `Q` falls. |
| `TP` | A rising edge of `In` starts a pulse of length `PT`. | Counts up during the pulse and then holds `PT` until the next pulse starts. |

- `TON`: a single scan with `In=0` clears `ET`. The delay always starts again from `0`. A delay that keeps its time is [TONR](help:blocks/Main.Timers.TONR).
- `TOF`: if `In` returns to `1` during the off-delay, `Q` stays `1` and `ET` restarts on the next falling edge. After a start or reset, `Q` stays `0` until `In` has been `1` at least once.
- `TP`: the pulse is not retriggerable. Edges of `In` during a running pulse are ignored, and the pulse ends after `PT` even if `In` is still `1`.

## Timing Resolution

The timer does not read a clock. On every scan it adds the period of its thread to `ET` (`T:4` 5 ms, `T:3` 20 ms, `T:2` 100 ms, `T:1` 1000 ms). The scan that first sees the new `In` value already counts one full period. As a result:

- `Q` changes on the scan where `ET` reaches `PT`.
- Counted from the scan that first sees the change of `In`, a delay (`TON`, `TOF`) or a pulse (`TP`) lasts `PT` rounded up to whole periods, minus one period. Example: `PT=1000` in `T:2` gives 900 ms.
- With `PT` not longer than one period, `TON` and `TOF` have no delay at all and `TP` produces no pulse.

Short or precise times need the timer in a fast thread.

`PT` is read on every scan. Changing it while the timer runs takes effect at once: lowering `PT` below `ET` ends the delay or pulse immediately. A negative `PT` counts as `0`.

## Enable

With `En=0` the timer is cancelled and `Q=0`. In `TON` and `TP` mode `ET` is set to `0`; in `TOF` mode `ET` shows `PT`. If `In` is already `1` when `En` returns to `1`, a `TP` timer starts a new pulse.

Timer state is not retained. It starts from `0` after power-up, a program upload and a PLC Stop.

## Example

```fbd
block btn IO.IREF           at 2,4  channel=DI2 name=StartBtn
block tmr Main.Timers.Timer at 14,1 name=StartDelay { PT=3000 }
block out IO.OREF           at 27,3 channel=DO3 name=Motor
wire btn.Y -> tmr.In
wire tmr.Q -> out.X
live btn.Y=1 tmr.Q=1 tmr.ET=3000
caption "TON mode: the motor on DO3 starts after DI2 has been on for 3 s. Releasing DI2 switches DO3 off at once."
```

{{auto:pins}}

{{auto:facts}}
