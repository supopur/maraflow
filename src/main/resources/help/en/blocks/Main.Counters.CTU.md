---
title: CTU (Up-Counter)
tags: [counter, ctu]
level: reference
see: [blocks/Main.Counters.CTD]
---

`Main.Counters.CTU` increments `CV` by `1` on each **rising edge (`0 -> 1`)** of `CU`. When `CV >= PV`, output `Q` becomes `1`. Asserting `R=1` resets `CV` to `0` and `Q` to `0`.

To restore a saved count (for example from retentive EEPROM on startup), assert `LD=1` with the saved value on `LV` (`CV := LV`).

{{auto:image}}

## Example

Count 10 parts on a conveyor sensor and trigger a box-full output:

```fbd
block ctu Main.Counters.CTU at 10,1 name=PartCount { PV=10 R=0 }
live ctu.Q=0
caption "Each 0->1 transition on CU increments CV. Pulse LD=1 to preset CV to LV (e.g. from EEPROM)."
```

{{auto:pins}}

{{auto:facts}}
