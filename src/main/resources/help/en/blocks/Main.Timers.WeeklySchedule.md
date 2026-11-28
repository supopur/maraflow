---
title: WeeklySchedule (RTC Time-Window Scheduler)
tags: [timer, schedule, rtc, weekly]
level: reference
see: [blocks/Main.Timers.DateTime]
---

`Main.Timers.WeeklySchedule` sets `Q=1` when the PLC's RTC day-of-week is enabled in `DaysMask` (7-bit `Mon..Sun`, e.g. `1111100` for Mon-Fri) and the current time falls within `[OnTime, OffTime)` (`HH:MM`). Overnight windows (e.g. `22:00` to `06:00`) are supported automatically.

{{auto:image}}

{{auto:pins}}

{{auto:facts}}
