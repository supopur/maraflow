---
title: ServoPwm (RC Servo Output)
tags: [io, servo, pwm, position, rc]
level: reference
see: [blocks/IO.PWM, blocks/Control.Ramp]
---

`IO.ServoPwm` positions a hobby (RC) servo, or any actuator that takes a pulse-width command, from a hardware PWM output. The position `Pos` is given in any units (degrees by default), the block converts it to a pulse width, and `Spd` can limit how fast the commanded position moves. `Cur` is the position currently commanded, not a measured one: the servo has no feedback to the PLC.

{{auto:image}}

## Pulse mapping

The mapping is set in Block Properties:

| Property | Default | Range |
|---|---|---|
| **Channel** | `PWM4` | `PWM4..PWM7`, `PWM9..PWM12`, `PWM23`, `PWM24` |
| **PWM Frequency** | `50` Hz | `20..400` Hz |
| **Min Pulse Width** / **Max Pulse Width** | `500` / `2500` us | `200..3000` us |
| **Min Input** / **Max Input** | `0` / `180` | any |

**Min Input** maps to **Min Pulse Width** and **Max Input** to **Max Pulse Width**, linearly in between:

$$pulse = MinUs + \frac{Cur - MinVal}{MaxVal - MinVal} \times (MaxUs - MinUs)$$

`Pos` is clamped to the range between **Min Input** and **Max Input**; `NaN` or infinity goes to the lower end. Swapping the two pulse widths (or the two inputs) reverses the direction. The servo's data sheet gives its range: many servos only accept about `1000..2000` us, and driving past their end stops can damage the gears. The pulse resolution at `50` Hz is about `0.3` us.

## Spd (speed limit)

`Spd` is in input units per second (degrees per second with the default mapping).

- `Spd = 0` (default): `Cur` follows `Pos` at once and the servo moves at its own full speed.
- `Spd > 0`: `Cur` moves towards `Pos` by at most `Spd` per second, updated every scan. This gives smooth, slow motion.

The first time the block runs with `En = 1` after the program starts, `Cur` jumps straight to `Pos`, whatever `Spd` says.

## Shared timers

The servo uses the same timers as [IO.PWM](help:blocks/IO.PWM) and sets the frequency of its timer: `PWM4..PWM7` share `TIM4`, `PWM9..PWM12` share `TIM3` (with `TIM8` as a second frequency), `PWM23` and `PWM24` share `TIM1`. Several servos with the same **PWM Frequency** can share a timer. An `IO.PWM` with a different frequency must not share the timer, and the timer of a hardware [IO.Encoder](help:blocks/IO.Encoder) is not available.

## En

With `En = 0` the output stays low and sends no pulses; most servos then stop holding their position. `Act` is `0` and `Cur` keeps its last value. When `En` returns to `1` with `Spd > 0`, `Cur` continues from that last value. `Act` is `1` while pulses are being sent.

## Example

A ventilation flap opens to 90 degrees while `DI2` is on and closes to 0 degrees when it is off, moving at 60 degrees per second. A `Main.Switches.Sel` picks the angle:

```fbd
block on  IO.IREF           at 1,5  channel=DI2 name=OpenCmd
block sel Main.Switches.Sel at 11,2 name=FlapAngle { X0=0 X1=90 }
block sv  IO.ServoPwm       at 25,1 name=Flap { Spd=60 }
wire on.Y  -> sel.G
wire sel.Y -> sv.Pos
live on.Y=1 sel.Y=90 sv.Cur=45 sv.Act=1
caption "Channel = PWM4, 50 Hz, 500..2500 us for 0..180. DI2 switched on 0.75 s ago: Cur is at 45 on its way to 90, which it reaches after 1.5 s."
```

{{auto:pins}}

{{auto:facts}}
