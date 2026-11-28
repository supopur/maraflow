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

{{auto:pins}}

{{auto:facts}}
