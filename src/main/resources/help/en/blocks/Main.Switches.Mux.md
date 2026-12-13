---
title: Mux (Multiplexer)
tags: [switch, mux, multiplexer, select, recipe]
level: reference
see: [blocks/Main.Switches.Sel, blocks/Main.Switches.Demux, blocks/Control.LookupTable]
---

`Main.Switches.Mux` passes one of several inputs to `Y`. `Adr` is the number of the input: `Adr = 0` selects `X0`, `Adr = 1` selects `X1`, and so on. Typical uses are choosing a recipe value, an operating mode setpoint, or one of several measurements by number.

{{auto:image}}

## Details

- **Input Count** in Block Properties sets the number of data inputs, `2..16` (`X0..X15`).
- **Data Type** sets the type of the `X` inputs and of `Y`. `Adr` is always `INT`.
- An out-of-range address is clamped: `Adr` below `0` selects `X0`, and `Adr` above the last input selects the last input. There is no error output; where a wrong address must be detected, [InRange](help:blocks/Main.Comparators.InRange) checks the range.
- With `En = 0` the address is frozen: `Y` keeps following the input that was selected in the last scan with `En = 1`, and changes on `Adr` are ignored.

For two inputs and a boolean selector, [Sel](help:blocks/Main.Switches.Sel) is simpler.

## Example

A recipe number in `REG_0` (written by the operator panel) picks the fill volume in ml from four fixed values, and the volume is sent to the dosing controller of a filling machine over Modbus RTU.

```fbd
block rd  Main.Execution.ReadReg    at 1,3  name=RecipeNo
block mux Main.Switches.Mux         at 14,2 inputs=4 name=FillVolume { X0=250 X1=500 X2=750 X3=1000 }
block wr  Comm.ModbusRTU.MbRtuWrite at 28,1 name=DoserSP
wire rd.Out -> mux.Adr
wire mux.Y  -> wr.Val
live rd.Out=2 mux.Y=750 wr.Ok=1 wr.Err=0
caption "Recipe 2 selects X2, so the doser gets 750 ml. Recipe 7 would be clamped to X3 (1000 ml)."
```

{{auto:pins}}

{{auto:facts}}
