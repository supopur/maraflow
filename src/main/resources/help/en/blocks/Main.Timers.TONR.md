---
title: TONR (Retentive On-Delay Timer)
tags: [timer, tonr, retentive]
level: reference
see: [blocks/Main.Timers.Timer]
---

`Main.Timers.TONR` is a **retentive on-delay timer**. Unlike `TON`, when `In` drops to `0`, `ET` is **held** instead of cleared. When `In` returns to `1`, `ET` resumes accumulating from where it stopped. Only asserting `R=1` clears `ET` back to `0` and resets `Q`.

{{auto:image}}

## Example

Accumulate total motor run-time to `10000 ms` across multiple start/stop cycles, then reset with a maintenance button:

```fbd
block runCmd Bool.And at 3,1 name=RunCmd { X1=1 X2=1 }
block tonr Main.Timers.TONR at 16,1 name=MaintTimer { PT=10000 R=0 }
wire runCmd.Y -> tonr.In
live runCmd.Y=1 tonr.Q=0
caption "ET pauses when In=0 and resumes when In=1. Set R=1 to clear ET and Q."
```

{{auto:pins}}

{{auto:facts}}
