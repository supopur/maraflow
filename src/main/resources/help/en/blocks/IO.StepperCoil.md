---
title: StepperCoil (Direct Coil Stepper Axis)
tags: [io, stepper, motion, coil, unipolar, half-step]
level: intermediate
see: [blocks/IO.StepperStepDir]
---

`IO.StepperCoil` drives a small stepper motor by switching its coils directly from 3, 4 or 5 digital outputs, through a transistor driver such as a ULN2003 board (for example with a 28BYJ-48 motor). The PLC generates the coil sequence itself in a 20 kHz motion interrupt. Position, speed, acceleration and the `Run`, `Tgt`, `Dir`, `Rst`, `Bsy`, `Dn` logic work exactly as in [IO.StepperStepDir](help:blocks/IO.StepperStepDir); this page lists what is different.

The outputs are 3.3 V logic pins and cannot drive a motor coil themselves. A driver is always needed.

{{auto:image}}

## Coils and step mode

Block Properties set **Coil Count** (`3`, `4` or `5`, default `4`) and the outputs **Coil A** to **Coil E** (defaults `DO2`, `DO3`, `DO13`, `DO16`; **Coil E** only with 5 coils). **Step Mode** selects the sequence:

| Step Mode | Coils on | 4-coil sequence | Steps per cycle (3 / 4 / 5 coils) |
|---|---|---|---|
| `Full-Step 2-Phase` (default) | two adjacent | `AB`, `BC`, `CD`, `DA` | 3 / 4 / 5 |
| `Wave 1-Phase` | one | `A`, `B`, `C`, `D` | 3 / 4 / 5 |
| `Half-Step` | one and two alternately | `A`, `AB`, `B`, `BC`, `C`, `CD`, `D`, `DA` | 6 / 8 / 10 |

Full step gives the most torque, wave step the least current. Half step doubles the resolution: each count of `Pos` and `Tgt` is then a half step. Steps in the positive direction run the sequence forwards (`A` to `D`); if the motor turns the wrong way, swapping two coil outputs or setting `Dir` fixes it.

## Control Mode, speed and acceleration

**Control Mode** (`Relative Steps`, `Absolute Position`, `Velocity`), `Spd` (at most `10000` steps/s), `Acc` and the missing deceleration ramp behave as described in [IO.StepperStepDir](help:blocks/IO.StepperStepDir). Small geared motors such as the 28BYJ-48 only manage a few hundred steps per second, so a low `Spd` is the safe start, raised step by step.

## Hld (hold torque)

`Hld` decides what the coils do while the axis stands still:

- `Hld = 1`: the last coil pattern stays energized, so the motor holds its position.
- `Hld = 0`: all coils are switched off after the move. The motor and driver stay cool, but the shaft can be turned by the load.

## Err, En and limits

`Err` is `1` when one of the coils in use is not a valid output, for example **Coil Count** `5` with **Coil E** set to `None`. The axis does not move while `Err = 1`.

`En = 0` stops the axis at once and switches all coils off, whatever `Hld` says. All coils also switch off when the program stops.

A program can use at most 4 stepper axes, counting `IO.StepperCoil` and `IO.StepperStepDir` together.

## Example

A 28BYJ-48 dial positioned to an absolute target with holding torque:

```fbd
block tgt Visual.Vars.LongVar at 1,3  name=Target
block ax  IO.StepperCoil      at 13,1 name=Dial { Run=1 Spd=300 Acc=600 Hld=1 }
wire tgt.Y -> ax.Tgt
live tgt.Y=2048 ax.Pos=2048 ax.Dn=1
caption "Control Mode = Absolute Position, Step Mode = Half-Step. The dial moves whenever Target changes and holds its position."
```

{{auto:pins}}

{{auto:facts}}
