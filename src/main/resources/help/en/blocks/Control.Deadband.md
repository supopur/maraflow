---
title: Deadband (Hysteresis Filter)
tags: [control, deadband, filter, hysteresis]
level: reference
see: [blocks/Control.Ramp]
---

`Control.Deadband` suppresses small input jitter by holding `Out` constant until `|In - Out| > DB`. When the input moves outside the band, `Out` jumps to the new `In` value.

{{auto:image}}

## Example

Keeping the last digit of a temperature display from flickering. A DS18B20 reading that sits between two values toggles the shown `23.4` and `23.5` every few seconds; with `DB = 0.2` the display only changes when the temperature really moves:

```fbd
block ds  Comm.DS18B20.DS18B20Read at 1,3  name=WaterT
block db  Control.Deadband         at 18,2 name=TempFilter { DB=0.2 }
block dsp IO.CH455G                at 34,1 name=Display { Dec=1 Brt=4 }
wire ds.Tmp -> db.In
wire db.Out -> dsp.Val
live ds.Tmp=23.56 ds.Ok=1 db.Out=23.44 dsp.Act=1
caption "The sensor reads 23.56, only 0.12 away from the held 23.44, so Out stays put and the display keeps showing 23.4."
```

{{auto:pins}}

{{auto:facts}}
