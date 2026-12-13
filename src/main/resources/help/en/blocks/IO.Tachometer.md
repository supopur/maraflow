---
title: Tachometer (RPM / Frequency Counter)
tags: [io, tachometer, rpm, frequency]
level: reference
see: [blocks/IO.Encoder]
---

`IO.Tachometer` measures pulse frequency (`Hz`), rotational speed (`RPM`), and total pulse count (`Cnt`) from a hardware digital input (`DI2..DI27`) using EXTI edge timestamps.

$$RPM = \frac{Hz \times 60}{\text{PulsesPerRev}}$$

If no edge arrives within `TimeoutMs`, `RPM` and `Hz` return `0`.

{{auto:image}}

## Example

Belt monitor on a conveyor: an inductive sensor on `DI3` sees one target per turn of the tail pulley. `DO4` is on while the pulley turns, so a broken or slipping belt (drive running, pulley stopped) is easy to detect:

```fbd
block tach IO.Tachometer               at 1,2  name=TailPulley
block run  Main.Comparators.Hysteresis at 19,1 name=PulleyTurns { Lo=30 Hi=50 }
block out  IO.OREF                     at 32,3 channel=DO4 name=BeltRunning
wire tach.RPM -> run.In
wire run.Y    -> out.X
live tach.RPM=120 tach.Hz=2 tach.Cnt=5321 run.Y=1
caption "Input Pin = DI3, Pulses per Revolution = 1. 2 Hz from the sensor is 120 rpm; DO4 turns on above 50 rpm and off below 30 rpm."
```

{{auto:pins}}

{{auto:facts}}
