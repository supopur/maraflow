---
title: Scale (Linear Scaling)
tags: [math, scale, scaling, analog, conversion, engineering-units]
level: reference
see: [blocks/Math.Clamp, blocks/Control.LookupTable, blocks/Main.Filters.LowPass]
---

`Math.Scale` converts a value from one range to another along a straight line. Typical uses are turning a raw analog signal into engineering units (mA into degC, a raw count into bar) and mapping a percentage onto a device range.

{{auto:image}}

## Formula

```
Y = Olo + (In - Ilo) / (Ihi - Ilo) * (Ohi - Olo)
```

`In = Ilo` gives `Olo`, `In = Ihi` gives `Ohi`, and values in between are interpolated.

- **No limiting**: an input outside `Ilo..Ihi` is extrapolated along the same line. A `Math.Clamp` after the block keeps the result inside `Olo..Ohi`.
- **Reversed ranges** are allowed. `Olo > Ohi` (or `Ilo > Ihi`) gives a falling characteristic, for example `0..100` into `100..0`.
- **Zero input span**: if `Ihi = Ilo`, `Y = Olo`.
- `En = 0`: the block does not calculate and `Y` keeps its last value.

## Data Type

The data type is configurable (Data Type in Block Properties, default `FLOAT`) and applies to all pins. The calculation always runs in `FLOAT`. With `INT` or `LONG` the result is truncated toward zero, so `7.9` becomes `7`. `FLOAT` keeps the decimals, which matters for small output ranges.

## Example

A 4..20 mA temperature transmitter with a 0..250 degC range. Its loop current flows through a 150 ohm resistor into `AI0`, which gives 0.6..3.0 V, that is ADC counts `745..3723` of the 0..3.3 V input. The temperature is shown on a 4-digit LED display:

```fbd
block ai  IO.IREF    at 1,6  channel=AI0 name=TempLoop
block sc  Math.Scale at 12,3 name=TempScale { Ilo=745 Ihi=3723 Olo=0 Ohi=250 }
block clp Math.Clamp at 25,2 name=TempClamp type=FLOAT { Min=0 Max=250 }
block led IO.CH455G  at 38,1 name=Display { Dec=1 }
wire ai.Y  -> sc.In
wire sc.Y  -> clp.In
wire clp.Y -> led.Val
live ai.Y=2234 sc.Y=125 clp.Y=125 led.Act=1
caption "2234 counts (12 mA) give (2234 - 745) / 2978 * 250 = 125 degC. A broken loop (0 counts) would give about -62.5, so TempClamp keeps the value in 0..250."
```

{{auto:pins}}

{{auto:facts}}

## Tips

- A sensor that is not linear needs `Control.LookupTable` in `Interpolate (Linear)` mode instead.
