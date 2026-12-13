---
title: PWM_SSR (Time-Proportional Output)
tags: [control, pwm, ssr, heater, time-proportional, relay]
level: reference
see: [blocks/Math.PID, blocks/Control.SplitRange, blocks/IO.PWM]
---

`Control.PWM_SSR` turns a duty value `In` (`0..100` %) into a slow on/off signal: within every period of `Prd` milliseconds, `Q` is on for `In` % of the time. It drives a heater through a solid state relay (SSR) or a contactor from a `Math.PID` output. Unlike `IO.PWM`, which uses hardware timers at hundreds of hertz, this block works in software with periods of seconds.

{{auto:image}}

## Behaviour

```
on time = In / 100 * Prd       (rounded to whole ms)
Q = 1 for the first "on time" of each period, then 0
```

- `In` is limited to `0..100`. `Prd` below `100` ms is treated as `100` ms.
- A change of `In` takes effect immediately in the running period.
- The period position advances by the scan time, so the on and off edges fall on scan boundaries. `Prd` should be much longer than the scan time.
- `En = 0` sets `Q = 0` and restarts the period when `En` returns to `1`.

## Block Properties

| Property | Default | Range | Effect |
|---|---|---|---|
| Min On Time | `50` ms | `0..60000` ms | An on pulse shorter than this is skipped and `Q` stays off for the whole period. |
| Min Off Time | `50` ms | `0..60000` ms | An off gap shorter than this is skipped and `Q` stays on for the whole period. |

These guards stop very short pulses that a relay or contactor cannot follow. With `Prd = 1000` and the defaults, `In` below `5` % gives no pulse at all and `In` above `95` % keeps `Q` on continuously.

## Example

PID temperature control with a heater on an SSR:

```fbd
block t   Visual.Vars.FloatVar at 1,3  name=OvenT
block pid Math.PID             at 13,2 name=OvenPID { SP=180 Kp=5 Ki=0.02 }
block ssr Control.PWM_SSR      at 29,1 name=HeaterSSR { Prd=2000 }
block out IO.OREF              at 41,3 channel=DO2
wire t.Y     -> pid.PV
wire pid.Out -> ssr.In
wire ssr.Q   -> out.X
live t.Y=176 pid.Out=25 ssr.Q=1
caption "PID Out = 25 % switches DO2 on for 500 ms of every 2000 ms period."
```

{{auto:pins}}

{{auto:facts}}

## Tips

- For heaters, a period of `1..10` s is typical. A mechanical contactor needs a longer period and larger Min On Time / Min Off Time than an SSR, to limit wear.
