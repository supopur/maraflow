---
title: Hysteresis (Schmitt Trigger)
tags: [comparator, hysteresis, schmitt, thermostat, two-point]
level: reference
see: [blocks/Main.Comparators.InRange, blocks/Main.Comparators.GT, blocks/Control.Deadband]
---

`Main.Comparators.Hysteresis` is a comparator with two thresholds. `Y` switches to `1` when `In` rises to `Hi` and back to `0` only when `In` falls to `Lo`. Between the thresholds `Y` keeps its last state. Typical uses are two-point (on/off) control such as thermostats, level control with a pump, or any alarm that must not chatter when a noisy signal sits near one threshold.

{{auto:image}}

## Behaviour

```
In >= Hi        Y = 1
In <= Lo        Y = 0
Lo < In < Hi    Y holds its last value
```

- `Y` starts at `0` after a program upload or a PLC restart, so a value that is already between the thresholds reads `0` until it reaches `Hi`.
- If `Lo` is greater than or equal to `Hi`, there is no hysteresis: `Y = 1` whenever `In >= Hi`, otherwise `0`.
- `En = 0`: the block does not evaluate and `Y` keeps its last value.
- `Y` is `1` above the band. A heater that must run below the band takes `Y` negated (or the input of the output block negated).

## Data Type

The data type of `In`, `Lo` and `Hi` is configurable (Data Type in Block Properties, default `FLOAT`); `Y` is always `BOOL`. The comparison runs in `FLOAT`, so very large `LONG` values lose their last digits.

## Example

Room thermostat that heats between 20 and 22 degC, with a TMP75 sensor and the heater on `DO2`:

```fbd
block t   Comm.I2C.TMP75              at 1,2  name=Indoor
block hys Main.Comparators.Hysteresis at 16,1 name=Thermostat neg=Y { Lo=20 Hi=22 }
block out IO.OREF                     at 29,3 channel=DO2
wire t.Tmp -> hys.In
wire hys.Y -> out.X
live t.Tmp=20.8 t.Ok=1 out.X=1
caption "Y is negated: the heater on DO2 switches on when the room temperature drops to 20 degC and off when it reaches 22 degC. At 20.8 degC it is still heating."
```

{{auto:pins}}

{{auto:facts}}
