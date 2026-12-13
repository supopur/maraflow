---
title: PulseGen (Square-Wave Generator)
tags: [timer, pulse, oscillator, blink, clock]
level: reference
see: [blocks/Main.Timers.PulseLen, blocks/Main.Timers.Timer, getting-started/timers-and-edges]
---

`Main.Timers.PulseGen` is a free-running oscillator. While `En=1`, `Q` is `1` for `THi` milliseconds and then `0` for `TLo` milliseconds, over and over. Typical uses are blinking a warning lamp, triggering a periodic action such as a Modbus poll, and a slow clock for a counter.

{{auto:image}}

## Behaviour

- When `En` turns `1`, the cycle starts at the beginning of the high phase.
- With `En=0`, `Q=0` and the cycle is reset.
- `THi` and `TLo` are read on every scan. A change applies to the running cycle without restarting it.
- Values below `1` count as `1` ms.

## Timing Resolution

The block advances by the period of its thread on every scan (`T:4` 5 ms, `T:3` 20 ms, `T:2` 100 ms, `T:1` 1000 ms), so `Q` can only change on a scan. When `THi` and `TLo` are multiples of that period the waveform is exact. Otherwise single phases can be one period longer or shorter, but the average cycle time stays `THi + TLo`.

`THi` and `TLo` should be at least one thread period long. A shorter phase can be skipped completely. A [SinglePulse](help:blocks/Main.Timers.SinglePulse) fed from `Q` gives a one-scan trigger on every cycle.

The cycle position is not retained. It starts from the beginning after power-up, a program upload and a PLC Stop.

## Example

```fbd
block alarm IO.IREF              at 2,3  channel=DI5 name=AlarmIn
block blink Main.Timers.PulseGen at 14,1 name=Blink { THi=500 TLo=500 }
block lamp  IO.OREF              at 27,3 channel=DO9 name=AlarmLamp
wire alarm.Y -> blink.En
wire blink.Q -> lamp.X
live alarm.Y=1 blink.Q=1
caption "While alarm input DI5 is on, the lamp on DO9 blinks at 1 Hz. When DI5 turns off the lamp goes dark."
```

{{auto:pins}}

{{auto:facts}}
