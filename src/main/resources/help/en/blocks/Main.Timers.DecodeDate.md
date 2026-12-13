---
title: DecodeDate (Timestamp to Local Date and Time)
tags: [timer, rtc, date, time, timezone, dst, decode]
level: reference
see: [blocks/Main.Timers.DateTime, blocks/Main.Timers.EncodeDate, blocks/Main.Timers.WeeklySchedule]
---

`Main.Timers.DecodeDate` splits a Unix timestamp `Ts` (seconds since 1970-01-01 00:00:00 UTC) into the local calendar date and time of day: `Yr` (four digits, for example `2026`), `Mon` (`1..12`), `Day` (`1..31`), `Hr` (`0..23`), `Min` and `Sec` (`0..59`). Fed from [DateTime](help:blocks/Main.Timers.DateTime), it builds clock-based logic, such as night set-back by hour or a monthly reset by day.

{{auto:image}}

## Time Zone

`Ts` is UTC. The block converts it to local time using the **Time Zone** chosen in Block Properties. The default is `UTC` (no offset). The presets, such as `Europe/Prague`, `Europe/London` or `America/New_York`, include their daylight saving time (DST) rules, so the outputs switch between winter and summer time automatically. The conversion runs inside the PLC; the PC's time zone plays no role.

`Custom` takes a user-defined rule:

| Property | Meaning |
|---|---|
| Standard Offset | Offset of standard (winter) time from UTC, in minutes, `-720..840`. |
| DST Delta | Extra offset during DST, in minutes. `0` turns DST off. |
| DST Start Month / DST End Month | Month of the change, `1..12`. `0` turns DST off. |
| DST Start Week / DST End Week | `1..4` = first to fourth given weekday of the month, `-1` = last one, `0` = fixed day of the month. |
| DST Start Day / DST End Day | Weekday `0..6` (`0` = Sunday), or the day of the month when Week is `0`. |
| DST Start Hour / DST End Hour | Local clock hour of the change. |

A start month after the end month describes a southern hemisphere rule (DST over the new year).

Every UTC instant decodes to exactly one local time, including the repeated hour in autumn. `Hr` simply jumps by one hour at each DST change.

## Behaviour

- The outputs are updated on every scan while `En=1`. With `En=0` they keep their last values.
- Negative timestamps decode to dates before 1970.
- There is no day-of-week output. Weekday-based switching is done by [WeeklySchedule](help:blocks/Main.Timers.WeeklySchedule).

## Example

Summer mode of a heating system: from May to September the boiler gets a summer signal and heats only hot water. Only the month output is needed.

```fbd
block now Main.Timers.DateTime     at 2,2  name=Now
block dec Main.Timers.DecodeDate   at 18,1 name=LocalDate
block sum Main.Comparators.InRange at 35,1 name=Summer { Min=5 Max=9 }
block out IO.OREF                  at 47,3 channel=DO6 name=SummerMode
wire now.Ts  -> dec.Ts
wire dec.Mon -> sum.In
wire sum.Y   -> out.X
live now.Ts=1784017200 dec.Yr=2026 dec.Mon=7 dec.Day=14 dec.Hr=10 dec.Min=20 dec.Sec=0 sum.Y=1
caption "With Time Zone Europe/Prague, Ts 1784017200 is 14 July 2026, 10:20. Month 7 lies in 5..9, so DO6 tells the boiler to run in summer mode."
```

{{auto:pins}}

{{auto:facts}}
