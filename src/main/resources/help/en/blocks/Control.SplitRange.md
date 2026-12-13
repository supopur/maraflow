---
title: SplitRange (Split-Range Output)
tags: [control, split-range, heating, cooling, pid]
level: reference
see: [blocks/Math.PID, blocks/Control.PWM_SSR, blocks/Math.Scale]
---

`Control.SplitRange` splits one `0..100` % controller output into two outputs that work in opposite directions around a split point `Mid`. Below `Mid`, `Y1` opens (cooling, or the low-range device); above `Mid`, `Y2` opens (heating, or the high-range device). At `Mid` both are `0`. It fits where one `Math.PID` must drive both a heater and a cooler, or two valves that share one range.

{{auto:image}}

## Formula

```
In < Mid:   Y1 = (Mid - In) / Mid * 100           Y2 = 0
In > Mid:   Y1 = 0                                Y2 = (In - Mid) / (100 - Mid) * 100
In = Mid:   Y1 = 0                                Y2 = 0
```

With the default `Mid = 50`:

| `In` | `Y1` | `Y2` |
|---|---|---|
| `0` | `100` | `0` |
| `25` | `50` | `0` |
| `50` | `0` | `0` |
| `75` | `0` | `50` |
| `100` | `0` | `100` |

- `Mid` is limited to `0..100`. With `Mid = 0` only `Y2` is used, with `Mid = 100` only `Y1`.
- Both outputs are limited to `100`, so an `In` outside `0..100` does not drive them further.
- `En = 0` sets both `Y1` and `Y2` to `0`.

The block has no overlap or gap setting. Overlapping ranges need two `Math.Scale` blocks with `Math.Clamp` instead.

## Example

One PID drives a heater (`Y2`) and a cooling valve (`Y1`), each switched time-proportionally by a `Control.PWM_SSR`:

```fbd
block t     Visual.Vars.FloatVar at 1,8  name=RoomT
block pid   Math.PID             at 13,7 name=RoomPID { SP=21 Kp=10 Ki=0.05 }
block split Control.SplitRange   at 28,6 name=HeatCool { Mid=50 }
block cool  Control.PWM_SSR      at 44,0 name=CoolValve { Prd=10000 }
block heat  Control.PWM_SSR      at 44,6 name=HeaterSSR { Prd=2000 }
wire t.Y       -> pid.PV
wire pid.Out   -> split.In
wire split.Y1  -> cool.In via 35,8.5 38,8.5 38,3.5 44,3.5
wire split.Y2  -> heat.In
live t.Y=19.2 pid.Out=80 split.Y1=0 split.Y2=60 cool.Q=0 heat.Q=1
caption "PID Out = 80 % gives Y2 = 60 %: the heater is on for 60 % of every 2 s period and the cooling valve stays shut. Below 50 % the heater stays off and Y1 opens the valve."
```

{{auto:pins}}

{{auto:facts}}
