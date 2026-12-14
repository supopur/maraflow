---
title: SetInfo (Runtime RTC & Station ID Setter)
tags: [system, rtc, station]
level: reference
see: [blocks/Main.System.ScanInfo]
---

`Main.System.SetInfo` updates the PLC's RTC (`Rtc` Unix timestamp in seconds, valid range 2000-01-01 to 2099-12-31; `0` leaves RTC unchanged) and `Station ID` (`Stn`, `1..247`, persisted to EEPROM; set `Stn = 0` to leave the station ID unchanged) on a **rising edge (`0 -> 1`)** of `Trg`. `Dn` pulses `1` on success; `Err` is `1` if an RTC update fails.

{{auto:image}}

{{auto:pins}}

{{auto:facts}}
