---
title: CTD (Down-Counter)
tags: [counter, ctd]
level: reference
see: [blocks/Main.Counters.CTU]
---

`Main.Counters.CTD` loads `CV := PV` while `LD=1`, and decrements `CV` by `1` (clamped at `0`) on each **rising edge (`0 -> 1`)** of `CD`. When `CV <= 0`, output `Q` becomes `1`.

{{auto:image}}

## Example

Dispensing a batch of 5 items. The start button loads the batch size, the item sensor counts down, and the feeder runs while items remain.

```fbd
block sen IO.IREF           at 1,4  channel=DI2 name=ItemSensor
block st  IO.IREF           at 1,5  channel=DI3 name=StartBtn
block ctd Main.Counters.CTD at 11,1 name=BatchLeft neg=Q { PV=5 }
block out IO.OREF           at 25,3 channel=DO4 name=Feeder
wire sen.Y -> ctd.CD
wire st.Y  -> ctd.LD
wire ctd.Q -> out.X
live ctd.CV=2 out.X=1
caption "Q is negated: the feeder on DO4 runs while CV > 0. Two items are still to come; at CV = 0 the feeder stops until the next start."
```

{{auto:pins}}

{{auto:facts}}
