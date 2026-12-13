---
title: LowPass (First-Order Low-Pass Filter)
tags: [filter, lowpass, smoothing, ema, noise, analog]
level: reference
see: [blocks/Main.Filters.MovingAvg, blocks/Control.Deadband, concepts/execution-order]
---

`Main.Filters.LowPass` is a first-order low-pass filter (an exponential moving average). It lets slow changes through and damps fast noise. It steadies an analog value for display or control when a simple, adjustable smoothing is enough.

{{auto:image}}

## How it works

Each time the block runs (once per scan of its thread) it moves `Y` a fraction `Alp` of the way towards `In`:

`Y = Y + Alp * (In - Y)`

- `Alp` is limited to `0..1`. `Alp = 1` passes `In` straight through; `Alp = 0` freezes `Y`. Smaller values smooth more.
- The first run after a download or a stop sets `Y = In`, so the output does not ramp up from `0`.
- The smoothing depends on the thread period `T`. The time constant is `tau = -T / ln(1 - Alp)`, about `T / Alp` for small `Alp`. Example: `Alp = 0.1` in the `100` ms thread gives `tau` of about `0.95` s; after one `tau` the output has covered about `63` % of a step.
- `Alp` is an input pin, so it can be changed while running.

With `En = 0` the block does not run and `Y` keeps its value. When `En` returns to `1`, filtering continues from that value.

## Example

A temperature reading smoothed so that the last digit on the display does not flicker.

```fbd
block t   Comm.I2C.TMP75       at 1,3  name=Temp
block lpf Main.Filters.LowPass at 16,2 name=TempSmooth { Alp=0.1 }
block dsp IO.CH455G            at 30,1 name=Display { Dec=1 }
wire t.Tmp -> lpf.In
wire lpf.Y -> dsp.Val
live t.Tmp=22.4 t.Ok=1 lpf.Y=22.1 dsp.Act=1
caption "Each scan Y moves 10 % of the remaining distance towards In. The display shows the smoothed 22.1."
```

{{auto:pins}}

{{auto:facts}}
