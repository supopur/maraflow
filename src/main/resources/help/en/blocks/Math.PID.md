---
title: PID (Process Controller)
tags: [math, pid, control, loop, regulator, temperature, anti-windup]
level: intermediate
see: [blocks/Control.PWM_SSR, blocks/Control.SplitRange, blocks/Control.Ramp, blocks/Main.Filters.LowPass]
---

`Math.PID` is a closed-loop controller. It compares the measured process value `PV` with the setpoint `SP` and moves `Out` so that the difference goes to zero. Typical uses are temperature, pressure, level or speed control, typically with `Out` in `0..100` % driving a heater through `Control.PWM_SSR`, a valve, or a drive.

The block runs every scan and has no sample time setting. The firmware measures the real time since the previous call and uses it as `dt` in seconds (if the measured time is outside `0.5 ms..2 s`, the scan period is used). `Ki` is therefore per second and `Kd` is in seconds.

{{auto:image}}

## Algorithm

```
e   = SP - PV                          Control Action = Reverse, Heating
e   = PV - SP                          Control Action = Direct, Cooling
P   = Kp * e
I   = I + Ki * e * dt
D   = (Tf * D + Kd * de) / (Tf + dt)    Tf = Derivative Filter
Out = P + I + D + FF, limited to Output Min..Output Max
```

- **Parallel form** (default): `Kp`, `Ki`, `Kd` act independently. `Ki = 0` clears the integral.
- **ISA Standard form**: `Kp` multiplies all three terms. The `Ki` pin is the integral time `Ti` and the `Kd` pin is the derivative time `Td`, both in seconds. The integral gain becomes `Kp / Ti` and the derivative gain `Kp * Td`. `Ti = 0` turns the integral off.
- **Derivative**: `de` is the change of `-PV` (Reverse, Heating) or `+PV` (Direct, Cooling) since the previous scan (On Measurement, default, no kick when `SP` steps), or the change of `e` (On Error). With `Derivative Filter = 0` the derivative is unfiltered: `D = Kd * de / dt`.
- **Anti-windup**: while the output is at a limit and the error would push it further, the integral stops growing. The integral is also limited so that `P + I + FF` stays inside the output limits. Because the integral stores `Ki * e * dt` sums, changing `Ki` while running does not make the output jump.
- **Deadband**: an error within `+/- Deadband` counts as `0`. Outside the band the band is subtracted, so there is no step at its edge.

## Block Properties

| Property | Values (default first) | Effect |
|---|---|---|
| PID Mode | `Compact`, `Industrial` | `Industrial` adds the pins listed below. |
| Control Action | `Reverse, Heating`, `Direct, Cooling` | Sign of the error, described above. |
| Gain Form | `Parallel`, `ISA Standard` | Meaning of `Ki` and `Kd`. |
| Derivative On | `On Measurement`, `On Error` | Source of the derivative. |
| Output Min / Output Max | `0` / `100` | Output limits. In `Industrial` mode the `Min` and `Max` pins set the limits and start with these values. |
| Derivative Filter | `0.05` s | Time constant `Tf` of the derivative filter. `0` disables filtering. |
| Deadband | `0` | Error band treated as zero. |

`Industrial` mode adds the inputs `Man` (manual mode), `MIn` (manual output value), `Min`, `Max` (output limits) and `FF` (feedforward, added to the output), and the outputs `Err` (`FLOAT`, the error before the deadband) and `Lim` (`1` when the unlimited output is at or beyond a limit). In manual mode `Out = MIn` (limited), and the integral tracks it, so switching `Man` back to `0` continues smoothly. The pin tables below show the `Compact` pins.

## Behaviour Details

- `Rst = 1` clears the integral and derivative. `Out` becomes `FF` limited to the output range (in `Compact` mode `0`, or the nearer limit if `0` is outside the range).
- `En = 0` sets `Out`, `Err` and `Lim` to `0`. The integral is kept: when `En` returns to `1` it is limited to the output range and control resumes from it. A pulse on `Rst` gives a clean start.
- On the first scan and after re-enabling, the derivative starts from the current value, so there is no derivative kick.
- If `Output Min` is greater than `Output Max`, the two are swapped.
- If `PV` or `SP` is not a valid number (NaN or infinite), `Out` holds the integral part, limited to the output range. An invalid `Kp`, `Ki`, `Kd` or `FF` counts as `0`.
- Controller state is not retentive. It starts from zero after a program upload or a PLC restart.
- A project can contain at most 16 PID blocks.

## Example

Tank temperature control with a DS18B20 sensor and a heater on a solid state relay:

```fbd
block temp Comm.DS18B20.DS18B20Read at 1,3  name=TankTemp
block pid  Math.PID                 at 14,2 name=TempPID { SP=60 Kp=8 Ki=0.1 }
block ssr  Control.PWM_SSR          at 28,1 name=HeaterSSR { Prd=2000 }
block out  IO.OREF                  at 40,3 channel=DO5 name=Heater
wire temp.Tmp -> pid.PV
wire pid.Out  -> ssr.In
wire ssr.Q    -> out.X
caption "TempPID holds the tank at 60 degC and drives Out in 0..100 %. HeaterSSR turns it into a 2 s on/off cycle on DO5."
```

{{auto:pins}}

{{auto:facts}}

## Tips

- Tuning usually starts with `Ki = 0` and `Kd = 0`; `Kp` is raised until the loop responds well, then `Ki` removes the remaining offset.
- In both `Reverse, Heating` and `Direct, Cooling`, `On Measurement` applies the action sign to the `PV` change, so `D` acts against sudden `PV` changes without kicking when `SP` steps.
- A noisy `PV` needs smoothing with `Main.Filters.LowPass` before `Kd` is used, or a higher Derivative Filter.
