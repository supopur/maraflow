---
title: TONR (Retentive On-Delay Timer)
tags: [timer, tonr, retentive]
level: reference
see: [blocks/Main.Timers.Timer]
---

`Main.Timers.TONR` is a **retentive on-delay timer**. Unlike `TON`, when `In` drops to `0`, `ET` is **held** instead of cleared. When `In` returns to `1`, `ET` resumes accumulating from where it stopped. Only asserting `R=1` clears `ET` back to `0` and resets `Q`.

{{auto:image}}

## Example

A batch mixer must mix for a total of 20 s. If the mixer stops in between (for example because the guard door was opened), the mixing time is kept and continues when the mixer runs again. The start button of the next batch resets the timer.

```fbd
block run  IO.IREF          at 2,4  channel=DI2 name=MixerRuns
block next IO.IREF          at 2,6  channel=DI3 name=NewBatch
block tonr Main.Timers.TONR at 14,1 name=MixTime { PT=20000 }
block done IO.OREF          at 27,3 channel=DO4 name=MixDone
wire run.Y   -> tonr.In
wire next.Y  -> tonr.R
wire tonr.Q  -> done.X
live run.Y=0 next.Y=0 tonr.Q=0 tonr.ET=12000
caption "The mixer stopped after 12 s: ET holds 12000. When DI2 is on again, ET continues from 12 s and DO4 reports the batch mixed at 20 s. DI3 clears ET for the next batch."
```

{{auto:pins}}

{{auto:facts}}
