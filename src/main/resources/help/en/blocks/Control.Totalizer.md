---
title: Totalizer (Flow / Rate Integrator)
tags: [control, totalizer, integrator, flow]
level: reference
see: [blocks/Control.Ramp]
---

`Control.Totalizer` integrates an instantaneous rate `In` over scan time (`dt`) into `Tot`. `TimeUnit` (`per Second`, `per Minute`, or `per Hour`) matches the sensor units (e.g., `L/min` -> `per Minute`). `Rst=1` zeroes `Tot`.

{{auto:image}}

## Example

A water meter: a flow transmitter reports the rate in `L/min` (here the variable `FlowRate`), the total is shown in litres on a 4-digit display, and a push button on `DI2` zeroes it:

```fbd
block flow Visual.Vars.FloatVar at 1,2  name=FlowRate
block rst  IO.IREF              at 9,5  channel=DI2 name=ResetBtn
block tot  Control.Totalizer    at 17,1 name=WaterLiters
block dsp  IO.CH455G            at 34,0 name=Display { Dec=1 }
wire flow.Y  -> tot.In
wire rst.Y   -> tot.Rst
wire tot.Tot -> dsp.Val
live flow.Y=12 rst.Y=0 tot.Tot=348.6 dsp.Act=1
caption "TimeUnit = per Minute. At 12.0 L/min Tot rises by 0.2 L every second; the display shows 348.6. Pressing DI2 sets Tot back to 0."
```

{{auto:pins}}

{{auto:facts}}
