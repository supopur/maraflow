---
title: Ramp (Rate Limiter)
tags: [control, ramp, rate-limit, slew, soft-start]
level: reference
see: [blocks/Math.PID, blocks/Control.Deadband, blocks/IO.PWM]
---

`Control.Ramp` lets `Out` follow the target `In`, but no faster than a set rate. Typical uses are soft start and soft stop of motors and fans, setpoint ramps in front of a `Math.PID`, and keeping a sudden jump of a value from shocking a mechanism.

{{auto:image}}

## Behaviour

- `Up` is the largest rise per second, `Dn` the largest fall per second, both in the units of `In` (for a value in `%`, `Up = 5` means `5 %/s`).
- Each scan `Out` moves toward `In` by at most `rate * scan time` and stops exactly at `In`, without overshoot.
- Negative rates are used as positive. A rate of `0` means no limit in that direction: `Out` jumps straight to `In`.
- **First scan**: `Out` starts at the current `In` value, so the PLC does not ramp up from `0` after a program upload or restart.
- **`Rst = 1`**: `Out` is set to `In` immediately. This works even while `En = 0`.
- **`En = 0`**: `Out` holds its value. When `En` returns to `1`, ramping continues from there.
- The ramp state is not retentive: after a program upload or a PLC restart it starts again from the first-scan rule above.

## Example

Soft start of a fan driven by PWM:

```fbd
block sp   Visual.Vars.FloatVar at 1,4  name=FanSpeed
block ramp Control.Ramp         at 13,3 name=FanRamp { Up=5 Dn=20 }
block pwm  IO.PWM               at 27,1 name=FanPWM { Frq=1000 }
wire sp.Y     -> ramp.In
wire ramp.Out -> pwm.Dty
live sp.Y=100 ramp.Out=35 pwm.Act=1
caption "FanSpeed jumped from 0 to 100 % 7 s ago: the duty rises at 5 %/s, is at 35 % now and reaches 100 % after 20 s. Stopping falls at 20 %/s."
```

{{auto:pins}}

{{auto:facts}}
