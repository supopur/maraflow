---
title: Demux (Demultiplexer)
tags: [switch, demux, demultiplexer, route, select]
level: reference
see: [blocks/Main.Switches.Mux, blocks/Main.Switches.Sel]
---

`Main.Switches.Demux` routes one input to one of several outputs. The output whose number equals `Adr` gets the value of `In`; all other outputs are `0`. Typical uses are sending a command or value to one of several stations, and turning on exactly one of several outputs selected by a number.

{{auto:image}}

## Details

- **Output Count** in Block Properties sets the number of outputs, `2..16` (`Y0..Y15`).
- **Data Type** sets the type of `In` and the outputs. `Adr` is always `INT`.
- If `Adr` is below `0` or not smaller than the number of outputs, all outputs are `0`.
- With `En = 0` the address is frozen: the output selected in the last scan with `En = 1` keeps following `In`, and the other outputs stay `0`.

## Example

A station number in `REG_0`, written by the operator panel, opens one of two valves (Data Type `BOOL`, `In` fixed at `1`).

```fbd
block rd  Main.Execution.ReadReg at 1,2  name=StationNo
block dm  Main.Switches.Demux    at 14,1 type=BOOL name=ValveSel { In=1 }
block v0  IO.OREF                at 26,3 channel=DO2 name=Valve0
block v1  IO.OREF                at 26,4 channel=DO3 name=Valve1
wire rd.Out -> dm.Adr
wire dm.Y0  -> v0.X
wire dm.Y1  -> v1.X
live rd.Out=1 dm.Y0=0 dm.Y1=1
caption "Adr=1 sets Y1 to In, so only DO3 is on. Adr=2 would turn both off."
```

{{auto:pins}}

{{auto:facts}}
