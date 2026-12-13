---
title: EncodeDate (Local Date and Time to Timestamp)
tags: [timer, rtc, date, time, timezone, dst, encode]
level: reference
see: [blocks/Main.Timers.DateTime, blocks/Main.Timers.DecodeDate]
---

`Main.Timers.EncodeDate` builds a Unix timestamp `Ts` (seconds since 1970-01-01 00:00:00 UTC) from a local calendar date and time: `Yr`, `Mon`, `Day`, `Hr`, `Min`, `Sec`. Typical uses are defining a deadline or a start time to compare with [DateTime](help:blocks/Main.Timers.DateTime), and date arithmetic together with [DecodeDate](help:blocks/Main.Timers.DecodeDate).

{{auto:image}}

## Time Zone

The inputs are read as local time in the **Time Zone** chosen in Block Properties (default `UTC`), and `Ts` is the matching UTC instant. The presets include their daylight saving time (DST) rules. `Custom` takes the same settings as on [DecodeDate](help:blocks/Main.Timers.DecodeDate). With the same Time Zone on both blocks, a decoded value encodes back to the same `Ts`.

At the DST changes local time is not unique:

- A time inside the hour skipped in spring (for example 02:30 in `Europe/Prague`) is taken as summer time. It does not exist on the clock, so decoding the result gives one hour earlier.
- A time inside the hour repeated in autumn is taken as summer time, that is the first of the two occurrences.

## Input Ranges

- `Yr` is the full year, for example `2026`. `26` means the year 26, not 2026.
- `Mon` is limited to `1..12` and `Day` to `1..31`. Values outside are clamped.
- A day beyond the end of the month rolls over into the next month: 31 April gives 1 May, 30 February gives 2 March (1 March in a leap year).
- `Hr`, `Min` and `Sec` are not limited. They are added as plain amounts of time, so `Hr=24` gives 00:00 of the next day and `Min=-30` gives half an hour earlier. This is handy for adding an offset to a date.

`Ts` is calculated on every scan while `En=1`. With `En=0` it keeps its last value.

## Example

A service reminder: the date of the next service is entered on the pins of `ServiceDue`, and the lamp on `DO7` lights once the clock reaches it.

```fbd
block due Main.Timers.EncodeDate at 4,4  name=ServiceDue { Yr=2027 Mon=4 Day=1 }
block now Main.Timers.DateTime   at 13,1 name=Now
block cmp Main.Comparators.GE    at 30,2 name=ServiceNow type=LONG
block lmp IO.OREF                at 42,4 channel=DO7 name=ServiceLamp
wire now.Ts -> cmp.X1 via 20,3.5 26,3.5 26,5.5 30,5.5
wire due.Ts -> cmp.X2
wire cmp.Y  -> lmp.X
live due.Ts=1806530400 now.Ts=1806646500 cmp.Y=1
caption "With Time Zone Europe/Prague, ServiceDue is 1 April 2027 00:00 local time (Ts 1806530400). On 2 April at 08:15 Now is past it, so the lamp is on."
```

{{auto:pins}}

{{auto:facts}}
