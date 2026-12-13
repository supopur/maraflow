---
title: StepperStepDir (Step/Direction Stepper Axis)
tags: [io, stepper, motion, step, direction, driver]
level: intermediate
see: [blocks/IO.StepperCoil, blocks/IO.Encoder]
---

`IO.StepperStepDir` drives an external stepper or servo driver (for example DM542, TB6600, A4988) through STEP and DIR signals. It counts the steps it sends in `Pos`, ramps the speed up at `Acc`, and reports `Bsy`, `Dn` and `Err`. The step pulses come from a 20 kHz motion interrupt, so they keep running between PLC scans.

{{auto:image}}

## Wiring

The outputs are set in Block Properties: **Step Pin**, **Direction Pin** and, optionally, **Enable Pin** (default `None`). The pins are 3.3 V logic outputs, connected to the driver's opto inputs as the driver manual describes.

- **Step Pin**: one pulse per step, high for `50` us.
- **Direction Pin**: high for steps in the positive direction (`Pos` counting up), low for negative. It is set together with each step pulse.
- **Enable Pin**: active while `En = 1`, inactive while `En = 0`. **Enable Active Low** (default on) drives it low when active.

## Control Mode

**Control Mode** is set in Block Properties:

| Control Mode | `Run` | `Tgt` | `Dir` |
|---|---|---|---|
| `Relative Steps` (default) | rising edge starts a move | number of steps to move | `1` = negative direction |
| `Absolute Position` | level: moves while `1` | target value of `Pos` | not used |
| `Velocity` | level: runs while `1` | not used | `1` = negative direction |

- **Relative Steps**: on each rising edge of `Run` the axis moves `|Tgt|` steps. The move goes in the negative direction when `Tgt` is negative or `Dir = 1`. The move always finishes; dropping `Run` does not stop it. A new rising edge during a move starts a new move of `|Tgt|` steps from the current position.
- **Absolute Position**: while `Run = 1` the axis moves until `Pos = Tgt`, and follows a changing `Tgt`. `Run = 0` stops it.
- **Velocity**: while `Run = 1` the axis runs continuously at `Spd`. `Dn` stays `0`.

## Speed and acceleration

`Spd` is the speed in steps per second, at most `10000`. A move does not start while `Spd` is `0` or less. `Acc` (steps/s^2) ramps the speed up from standstill and ramps it towards a changed `Spd`; with `Acc = 0` the axis jumps to `Spd` at once.

There is no deceleration ramp. The axis stops abruptly when it reaches the target, when `Run` drops (absolute and velocity modes) and when `En` drops. `Spd` must be low enough that the motor can stop from it without losing steps. In velocity mode, changing `Dir` while running reverses at the current speed. In relative mode `Dir` is only read at the rising edge of `Run`.

## Outputs

- `Pos`: steps sent so far, signed (`LONG`). `Rst = 1` sets it to `0` and clears `Dn`.
- `Bsy`: `1` while the axis is moving.
- `Dn`: `1` when a move has reached its target. In absolute mode it stays `1` until the next move starts. In relative mode it is cleared as soon as `Run` is `0`, so it only shows while `Run` is held; with a short pulse on `Run`, the falling edge of `Bsy` marks the end instead.
- `Err`: `1` when **Step Pin** or **Direction Pin** is not a valid output. The axis does not move while `Err = 1`.

## En and limits

`En = 0` stops the axis at once, sets **Enable Pin** inactive and clears `Bsy`. A relative move that was cut short is not resumed. `Pos` keeps its value. When the program stops, every axis stops and its enable output is switched off.

A program can use at most 4 stepper axes, counting `IO.StepperStepDir` and [IO.StepperCoil](help:blocks/IO.StepperCoil) together.

## Example

A move of 1600 steps (one revolution at 1/8 microstepping) on each press of a button, with a lamp that is on while the axis moves:

```fbd
block btn IO.IREF            at 1,4  channel=DI2 name=StartBtn
block ax  IO.StepperStepDir  at 11,1 name=Feed { Tgt=1600 Spd=1600 Acc=4000 }
block lmp IO.OREF            at 25,4 channel=DO5 name=MovingLamp
wire btn.Y  -> ax.Run
wire ax.Bsy -> lmp.X
caption "Control Mode = Relative Steps, Step Pin = DO3, Direction Pin = DO4. Each press of DI2 moves 1600 steps."
```

{{auto:pins}}

{{auto:facts}}
