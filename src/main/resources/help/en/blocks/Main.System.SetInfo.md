---
title: SetInfo (Runtime RTC & Station ID Setter)
tags: [system, rtc, station]
level: reference
see: [blocks/Main.System.ScanInfo]
---

`Main.System.SetInfo` updates the PLC's RTC (`Rtc` Unix timestamp in seconds, if `> 0`) and `Station ID` (`Stn`, `1..247`) on a **rising edge (`0 -> 1`)** of `Trg`. `Dn` pulses `1` on success; `Err` is `1` if an update fails.

{{auto:image}}

{{auto:pins}}

{{auto:facts}}
