---
title: PWM (Pulse Width Modulation Output)
tags: [io, pwm, duty, frequency, timer, software pwm]
level: reference
see: [blocks/Control.PWM_SSR, blocks/IO.ServoPwm, blocks/IO.Encoder]
---

`IO.PWM` drives one digital output with a square wave of frequency `Frq` (Hz) and duty cycle `Dty` (`0..100` %). Typical uses are dimming LEDs, setting fan or pump speed through a driver, and feeding an analog filter. `Act` is `1` while the output is running with a duty above `0`.

**PWM Mode** in Block Properties selects the generator:

- `Hardware Timer`: a hardware timer generates the wave, with no jitter and no CPU load. **Channel** offers `PWM4..PWM7`, `PWM9..PWM12`, `PWM23` and `PWM24`.
- `Software`: a 1 ms interrupt switches the pin. **Channel** offers `SOFTPWM2..SOFTPWM27` (every digital output). It suits slow loads such as heaters, SSRs and valves.

{{auto:image}}

## Frequency and resolution

| PWM Mode | Hardware Timer | Software |
|---|---|---|
| Frequency | any `Frq` above `0` | `1..20` Hz (higher values are clamped to `20`) |
| Duty step | one timer tick | `1` ms |
| Example | `20000` Hz on `PWM4`: 3750 steps (about `0.03` %) | `10` Hz: 100 steps (`1` %) |

In hardware mode the period is counted in timer ticks of `75` MHz (`PWM4..PWM12`) or `150` MHz (`PWM23`, `PWM24`, and `PWM9..PWM12` when they move to the second timer). The higher the frequency, the coarser the duty. When a period would need more than 65535 ticks (below about `1100` Hz on a `75` MHz timer), a prescaler slows the timer and the period keeps `32768..65535` steps.

`Dty` is clamped to `0..100`. `0` holds the pin low, `100` holds it high.

## Shared timers

Hardware channels on one timer share one frequency:

| Channels | Timer |
|---|---|
| `PWM4..PWM7` | `TIM4` |
| `PWM9..PWM12` | `TIM3`, or `TIM8` as a second frequency |
| `PWM23`, `PWM24` | `TIM1` |

All blocks on one timer need the same `Frq`. If they differ, the timer is reprogrammed back and forth every scan and the outputs are wrong. `PWM9..PWM12` are the exception: a channel that asks for a different frequency moves to `TIM8`, so this group can run two frequencies. An [IO.ServoPwm](help:blocks/IO.ServoPwm) on the same timer also sets its frequency (typically `50` Hz).

A hardware [IO.Encoder](help:blocks/IO.Encoder) uses `TIM4` (inputs 4 and 5) or `TIM3` (inputs 9 and 10). Hardware PWM on that timer's channels does not work at the same time.

## En, Frq = 0 and stop

When `En` is `0` or `Frq` is `0` or less, the output goes low and `Act` is `0`. When the program stops or the PLC applies safe outputs, all PWM outputs go low.

## Example

Fan speed control at 20 kHz, switched on by `DI2`:

```fbd
block duty Visual.Vars.FloatVar at 1,3  name=FanDuty
block sw   IO.IREF              at 9,3  channel=DI2 name=FanOn
block pwm  IO.PWM               at 18,1 channel=PWM4 name=FanPwm { Frq=20000 }
wire sw.Y   -> pwm.En
wire duty.Y -> pwm.Dty
live sw.Y=1 duty.Y=40 pwm.Act=1
caption "PWM Mode = Hardware Timer, Channel = PWM4. The fan driver sees a 20 kHz wave at 40 % duty."
```

{{auto:pins}}

{{auto:facts}}
