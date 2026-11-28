---
title: Totalizer (Flow / Rate Integrator)
tags: [control, totalizer, integrator, flow]
level: reference
see: [blocks/Control.Ramp]
---

`Control.Totalizer` integrates an instantaneous rate `In` over scan time (`dt`) into `Tot`. Configure `TimeUnit` (`per Second`, `per Minute`, or `per Hour`) to match your sensor units (e.g., `L/min` -> `per Minute`). Assert `Rst=1` to zero `Tot`.

{{auto:image}}

## Example

Totalize a flow meter reading in `L/min` into total liters:

```fbd
block tot Control.Totalizer at 10,1 name=WaterLiters { In=12.0 Rst=0 }
caption "With TimeUnit = per Minute and In = 12.0 L/min, Tot increases by 0.2 L every second."
```

{{auto:pins}}

{{auto:facts}}
