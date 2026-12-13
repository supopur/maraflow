---
title: Toggle (T Flip-Flop)
tags: [bool, toggle, flip-flop, push-button, latch]
level: reference
see: [blocks/Bool.SR, blocks/Bool.RS, blocks/Bool.R_TRIG]
---

`Bool.Toggle` flips its output `Q` on every rising edge (`0 -> 1`) of `Clk`. `S=1` forces `Q` to `1` and `R=1` forces it to `0`. A typical use is a single push button that switches a light or a pump on with one press and off with the next, with `R` as a central "all off" input.

{{auto:image}}

## Truth Table

| `R` | `S` | `Clk` | `Q` (next) |
|---|---|---|---|
| `1` | any | any | `0` (Reset wins) |
| `0` | `1` | any | `1` |
| `0` | `0` | rising edge | `not Q` |
| `0` | `0` | no edge | Hold `Q` |

`nQ` is always the inverse of `Q`.

- `R` and `S` act on the level: while one of them is `1`, `Q` is held. A `Clk` edge that arrives during that time is ignored, not stored for later.
- `Clk` is sampled once per scan. Each press must be seen as `0` for at least one scan before it counts again. In a fast thread a bouncing contact can toggle more than once; a [Debounce](help:blocks/Main.Filters.Debounce) in front filters it.
- First scan: `Q` starts at `0` after power-up, a program upload or a PLC Stop. If `Clk` is already `1` on the first scan, that counts as an edge and `Q` becomes `1`.
- With `En=0`, `Q` and `nQ` keep their values and `S`, `R` and `Clk` are ignored. The block forgets the previous `Clk` value, so if `Clk` is `1` when `En` returns to `1`, `Q` toggles once.

## Example

Stairwell light with one push button and a central off switch:

```fbd
block btn  IO.IREF     at 2,4  channel=DI2 name=Button
block off  IO.IREF     at 2,6  channel=DI3 name=AllOff
block tgl  Bool.Toggle at 13,1 name=LightToggle
block lamp IO.OREF     at 30,3 channel=DO4 name=Light
wire btn.Y -> tgl.Clk
wire off.Y -> tgl.R
wire tgl.Q -> lamp.X
live btn.Y=0 off.Y=0 tgl.Q=1 tgl.nQ=0
caption "Each press of DI2 switches the light on DO4 on or off; here it is on. DI3 switches it off from the central panel."
```

{{auto:pins}}

{{auto:facts}}
