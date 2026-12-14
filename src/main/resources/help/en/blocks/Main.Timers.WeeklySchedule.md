---
title: WeeklySchedule (RTC Time-Window Scheduler)
tags: [timer, schedule, rtc, weekly]
level: reference
see: [blocks/Main.Timers.DateTime]
---

`Main.Timers.WeeklySchedule` sets `Q=1` when the current day-of-week is enabled in **Days** (`Mon..Sun`) and the current time falls within `[On Time, Off Time)` (`HH:MM`). Overnight windows (e.g. `22:00` to `06:00`) are supported automatically.

> **Time zone note:** On PLC hardware, `WeeklySchedule` compares against the RTC in **UTC** (no time-zone or DST offset is applied). In the IDE simulator it uses the PC's local time. For local-time switching with DST rules, use [`DecodeDate`](help:blocks/Main.Timers.DecodeDate).

{{auto:image}}

{{auto:pins}}

{{auto:facts}}
