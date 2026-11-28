---
title: CTD (Down-Counter)
tags: [counter, ctd]
level: reference
see: [blocks/Main.Counters.CTU]
---

`Main.Counters.CTD` loads `CV := PV` while `LD=1`, and decrements `CV` by `1` (clamped at `0`) on each **rising edge (`0 -> 1`)** of `CD`. When `CV <= 0`, output `Q` becomes `1`.

{{auto:image}}

## Example

Dispense a batch of 5 items, counting down to zero:

```fbd
block ctd Main.Counters.CTD at 10,1 name=BatchLeft { PV=5 LD=0 }
live ctd.Q=0
caption "Pulse LD=1 to load PV=5 into CV, then pulse CD to count down to 0."
```

{{auto:pins}}

{{auto:facts}}
