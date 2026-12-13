---
title: DateTime (Real-Time Clock)
tags: [timer, rtc, clock, date, time, unix]
level: reference
see: [blocks/Main.Timers.DecodeDate, blocks/Main.Timers.EncodeDate, blocks/Main.Timers.WeeklySchedule, blocks/Main.System.SetInfo, getting-started/unit-config]
---

`Main.Timers.DateTime` reads the PLC's real-time clock (RTC) and outputs the current time as a Unix timestamp `Ts`: seconds since 1970-01-01 00:00:00 **UTC**. Typical uses are time-stamping events and comparing against a deadline built with [EncodeDate](help:blocks/Main.Timers.EncodeDate); fed into [DecodeDate](help:blocks/Main.Timers.DecodeDate), it gives the local year, month, day and time of day.

{{auto:image}}

## Behaviour

- `Ts` is always UTC. Time zones and daylight saving time are applied only by `DecodeDate` and `EncodeDate`.
- The resolution is 1 second. The clock is read on every scan while `En=1`; with `En=0`, `Ts` keeps its last value.
- The RTC covers the years `2000..2099`.

## Setting the Clock

The RTC only knows the time once something has set it:

- MaraFlow compares the PLC clock with the PC clock when it connects and offers to synchronise if they differ by more than 30 seconds.
- In Ethernet mode the PLC can set its clock from an NTP server. NTP is enabled in the unit configuration.
- The program can set it with [SetInfo](help:blocks/Main.System.SetInfo).

If the clock has never been set, it starts at 2000-01-01 00:00:00 UTC (`Ts = 946684800`). The RTC runs from the PLC's internal oscillator, which is calibrated at power-up but is less precise than a crystal, and it does not run while the PLC is unpowered. After a power cut the clock is behind, or back at the year 2000. NTP should stay enabled where possible, and logic that depends on the date should treat a `Ts` below `1767225600` (2026-01-01) as "clock not set".

## Example

Office ventilation runs from 07:00 to 18:59 local time. `DecodeDate` turns the UTC timestamp into the local hour, and `InRange` checks it against the working hours.

```fbd
block now  Main.Timers.DateTime     at 2,2  name=Now
block dec  Main.Timers.DecodeDate   at 18,1 name=LocalTime
block day  Main.Comparators.InRange at 35,3 name=WorkHours { Min=7 Max=18 }
block fan  IO.OREF                  at 47,5 channel=DO5 name=Ventilation
wire now.Ts -> dec.Ts
wire dec.Hr -> day.In
wire day.Y  -> fan.X
live now.Ts=1797172200 dec.Yr=2026 dec.Mon=12 dec.Day=13 dec.Hr=15 dec.Min=30 dec.Sec=0 day.Y=1
caption "Ts 1797172200 is 14:30 UTC. LocalTime (Time Zone Europe/Prague) shows 15:30, inside 7..18, so the fan on DO5 runs."
```

{{auto:pins}}

{{auto:facts}}
