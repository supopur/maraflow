---
title: MovingAvg (Moving Average Filter)
tags: [filter, average, smoothing, noise, analog]
level: reference
see: [blocks/Main.Filters.LowPass, blocks/Control.Deadband, concepts/execution-order]
---

`Main.Filters.MovingAvg` smooths a noisy signal by averaging its last `N` samples. It suits analog readings that jitter, such as a level, a weight or a temperature, when every recent sample should count equally and older samples should drop out completely.

{{auto:image}}

## How it works

The block takes one sample of `In` each time it runs, that is once per scan of its thread. `N` is **Window Size** in Block Properties (`1..64` samples, default `8`).

`Y = (sum of the last N samples) / N`

Until `N` samples have been collected, `Y` is the average of the samples so far, so the first scan gives `Y = In`. The window covers `N` times the thread period: `N = 8` in the `100` ms thread averages the last `0.8` s. A step on `In` reaches `Y` fully after `N` samples.

`Rst = 1` empties the window and then adds the current sample, so `Y = In` while `Rst` is `1`. Averaging starts again from there.

With `En = 0` no samples are taken and `Y` keeps its last value. The window is kept and averaging continues when `En` returns to `1`.

## Example

A sump is drained by a pump. The level (in mm) comes from a Modbus sensor and is unsteady because the water sloshes, so it is averaged before the two-point pump control: the pump on `DO2` starts at `800` mm and stops at `300` mm.

```fbd
block rd  Comm.ModbusRTU.MbRtuRead    at 1,3  name=LevelRaw
block avg Main.Filters.MovingAvg      at 15,2 name=LevelAvg
block hys Main.Comparators.Hysteresis at 29,1 name=DrainPump { Lo=300 Hi=800 }
block out IO.OREF                     at 42,3 channel=DO2
wire rd.Val -> avg.In
wire avg.Y  -> hys.In
wire hys.Y  -> out.X
live rd.Val=482 rd.Ok=1 avg.Y=497.25 hys.Y=1
caption "Window Size = 8: Y is the mean of the last 8 readings. The pump is draining and runs on until the average falls to 300 mm."
```

## Notes

- A program can use at most `8` MovingAvg blocks. Further blocks never update `Y`, which stays `0`.
- For a long smoothing time with little memory, [LowPass](help:blocks/Main.Filters.LowPass) is the better choice.

{{auto:pins}}

{{auto:facts}}
