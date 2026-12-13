---
title: Clamp (Limit to Range)
tags: [math, clamp, limit, saturate, range]
level: reference
see: [blocks/Main.Comparators.InRange, blocks/Math.Scale, blocks/Math.Min, blocks/Math.Max]
---

`Math.Clamp` limits a value to a range. `Y` equals `In` while `In` is between `Min` and `Max`; below the range `Y = Min`, above it `Y = Max`. It keeps an operator setpoint, a scaled sensor value or a calculated output inside safe limits before it reaches a controller or an output.

{{auto:image}}

## Behaviour

```
Y = Min   if In < Min
Y = In    if Min <= In <= Max
Y = Max   if In > Max
```

- If `Min` is greater than `Max`, the two limits are swapped, so the block always limits to the range between them.
- `Min = Max` makes `Y` constant.
- `En = 0`: the block does not calculate and `Y` keeps its last value.

## Data Type

The data type is configurable (Data Type in Block Properties, default `INT`) and applies to `In`, `Min`, `Max` and `Y`. `INT` and `LONG` compare exact whole numbers; values with decimals need `FLOAT`.

## Example

Manual heater power from the operator panel: whatever the operator enters, the heater of a small vessel never gets more than 60 %.

```fbd
block sp  Visual.Vars.FloatVar at 1,3  name=PowerSP
block clp Math.Clamp           at 13,2 name=PowerLimit type=FLOAT { Min=0 Max=60 }
block ssr Control.PWM_SSR      at 26,1 name=HeaterSSR { Prd=2000 }
block out IO.OREF              at 38,3 channel=DO4 name=Heater
wire sp.Y  -> clp.In
wire clp.Y -> ssr.In
wire ssr.Q -> out.X
live sp.Y=85 clp.Y=60 ssr.Q=1
caption "The operator entered 85 %, but PowerLimit passes only 60 %. HeaterSSR keeps DO4 on for 1.2 s of every 2 s cycle."
```

{{auto:pins}}

{{auto:facts}}

## Tips

- Whether limiting is active shows when `Main.Comparators.InRange` compares `In` with the limits.
