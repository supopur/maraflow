---
title: Deadband (Hysteresis Filter)
tags: [control, deadband, filter, hysteresis]
level: reference
see: [blocks/Control.Ramp]
---

`Control.Deadband` suppresses small input jitter by holding `Out` constant until `|In - Out| > DB`. When the input moves outside the band, `Out` jumps to the new `In` value.

{{auto:image}}

## Example

Ignore +/- 0.5 degC sensor noise on an analog temperature channel:

```fbd
block db Control.Deadband at 10,1 name=TempFilter { DB=0.5 }
caption "Out only updates when In changes by more than 0.5 from the last held value."
```

{{auto:pins}}

{{auto:facts}}
