---
title: WeeklySchedule (RTC Time-Window Scheduler)
tags: [timer, schedule, rtc, weekly, timezone, dst]
level: reference
see: [blocks/Main.Timers.DateTime, blocks/Main.Timers.DecodeDate, getting-started/unit-config]
---

`Main.Timers.WeeklySchedule` sets `Q=1` when the current day-of-week is enabled in **Days** (`Mon..Sun`) and the current time falls within `[On Time, Off Time)` (`HH:MM`). Overnight windows (e.g. `22:00` to `06:00`) are supported automatically.

> **Time zone note:** On PLC hardware (firmware 1.2 and later), `WeeklySchedule` runs on local time using the PLC's time zone setting (UTC offset plus optional EU daylight saving time, configured in [Unit Config](help:getting-started/unit-config)). With firmware before 1.2 it ran on UTC. In the IDE simulator it uses the PC's local time.

{{auto:image}}

{{auto:pins}}

{{auto:facts}}
