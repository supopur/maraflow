---
title: Encoder (Quadrature Counter)
tags: [io, encoder, quadrature, counter, position, velocity]
level: reference
see: [blocks/IO.Tachometer, blocks/IO.PWM, blocks/IO.StepperStepDir]
---

`IO.Encoder` counts the A/B signals of an incremental quadrature encoder. `Cnt` is the signed position in counts, `Vel` the speed in counts per second. Typical uses are shaft position, hand wheels, and feedback on conveyors or spindles. A single pulse train without direction is measured by [IO.Tachometer](help:blocks/IO.Tachometer).

{{auto:image}}

## Counting

The block counts every edge of both channels (x4 decoding): an encoder with 100 lines gives `400` counts per revolution. `Cnt` counts up when `A` leads `B` and down when `B` leads `A`. Swapping the A and B wires reverses the direction.

**Counts per Revolution** in Block Properties does not scale the outputs. `Cnt` and `Vel` are always raw counts; conversion is up to the program, for example with [Math.Scale](help:blocks/Math.Scale).

`Vel` is an `INT` in counts per second, averaged over a window of up to about `50` ms.

## Hardware and software counting

**Encoder Mode**, **Pin A** and **Pin B** are set in Block Properties.

- `Hardware Timer TIM3/TIM4` counts in a hardware timer and does not miss fast edges. It only works on two pin pairs: **Pin A** `DI4` with **Pin B** `DI5` (`TIM4`), or **Pin A** `DI9` with **Pin B** `DI10` (`TIM3`). The inputs get internal pull-ups and a short digital filter. On any other pins the block silently counts in software, and the project check warns about it.
- `Software EXTI` reads both inputs once per scan. It can only follow one edge per scan, so faster signals lose counts. It suits slow hand wheels and selector knobs.

The hardware timer is 16 bits wide and is read every scan, so it must not move more than 32767 counts between two scans.

## Limits

- At most 4 `IO.Encoder` blocks per program, of which 2 can count in hardware.
- The hardware encoder takes over its timer. While an encoder uses `TIM4`, hardware PWM on `PWM4..PWM7` is not available; while it uses `TIM3`, hardware PWM on `PWM9..PWM12` is not available.

## Rst and En

`Rst = 1` resets `Cnt` to `0`, again in every scan while `Rst` stays `1`.
With `En = 0` the block does not run and `Cnt` and `Vel` keep their last values. In hardware mode the timer keeps counting, and the edges that arrived meanwhile are added when `En` returns to `1`. In software mode edges during `En = 0` are lost.

## Example

A 1000-line spindle encoder on `DI4`/`DI5` (4000 counts per revolution), zeroed by a home switch on `DI2`, switches an overspeed alarm on `DO3` above 3000 rpm (`200000` counts/s):

```fbd
block home IO.IREF                     at 1,4  channel=DI2 name=HomeSw
block enc  IO.Encoder                  at 11,1 name=Spindle
block hyst Main.Comparators.Hysteresis at 25,1 name=Overspeed { Lo=190000 Hi=200000 }
block alm  IO.OREF                     at 37,3 channel=DO3 name=OverspeedAlarm
wire home.Y  -> enc.Rst
wire enc.Vel -> hyst.In
wire hyst.Y  -> alm.X
caption "Encoder Mode = Hardware Timer TIM3/TIM4, Pin A = DI4, Pin B = DI5. Cnt is zeroed while DI2 is on; DO3 turns on above 200000 counts/s and off again below 190000."
```

{{auto:pins}}

{{auto:facts}}
