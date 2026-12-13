---
title: CTU (Up-Counter)
tags: [counter, ctu]
level: reference
see: [blocks/Main.Counters.CTD]
---

`Main.Counters.CTU` increments `CV` by `1` on each **rising edge (`0 -> 1`)** of `CU`. When `CV >= PV`, output `Q` becomes `1`. Asserting `R=1` resets `CV` to `0` and `Q` to `0`.

A saved count (for example from retentive EEPROM on startup) is restored by `LD=1` with the saved value on `LV` (`CV := LV`).

{{auto:image}}

## Example

Counting parts on a conveyor and signalling a full box after 10 parts. A reset button starts the next box.

```fbd
block sen IO.IREF           at 1,4  channel=DI2 name=PartSensor
block rst IO.IREF           at 1,5  channel=DI3 name=ResetBtn
block ctu Main.Counters.CTU at 11,1 name=PartCount { PV=10 }
block out IO.OREF           at 25,3 channel=DO4 name=BoxFull
wire sen.Y -> ctu.CU
wire rst.Y -> ctu.R
wire ctu.Q -> out.X
live ctu.CV=10 ctu.Q=1
caption "The tenth part on DI2 makes CV = PV, so Q switches the box full lamp on DO4 on. DI3 resets the count to 0."
```

{{auto:pins}}

{{auto:facts}}
