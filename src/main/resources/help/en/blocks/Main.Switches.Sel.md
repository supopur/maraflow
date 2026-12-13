---
title: Sel (Binary Selector)
tags: [switch, select, selector, choose, mux]
level: reference
see: [blocks/Main.Switches.Mux, blocks/Main.Switches.Demux]
---

`Main.Switches.Sel` chooses between two values with a boolean: `Y = X0` while `G = 0`, and `Y = X1` while `G = 1`. Typical uses are switching between automatic and manual setpoints or between two recipes, and substituting a fallback value when a sensor reports an error.

{{auto:image}}

## Details

- **Data Type** in Block Properties sets the type of `X0`, `X1` and `Y` (`BOOL`, `INT`, `LONG` or `FLOAT`). `G` is always `BOOL`.
- The choice is made in every scan; there is no ramp or delay when `G` changes. A smooth transfer needs a ramp after the block, such as [Control.Ramp](help:blocks/Control.Ramp).
- With `En = 0` the block does not run and `Y` keeps its last value.

More than two inputs need [Mux](help:blocks/Main.Switches.Mux).

## Example

A jog switch on `DI4` overrides the automatic speed of a conveyor drive. `AutoSpeed` stands for the speed computed elsewhere in the program; the selected speed goes to the frequency inverter over Modbus RTU.

```fbd
block sw   IO.IREF                   at 9,5  channel=DI4 name=JogSw
block auto Visual.Vars.IntVar        at 1,4  name=AutoSpeed
block sel  Main.Switches.Sel         at 17,2 name=SpeedSel { X1=300 }
block drv  Comm.ModbusRTU.MbRtuWrite at 31,1 name=DriveSpeed
wire sw.Y   -> sel.G
wire auto.Y -> sel.X0
wire sel.Y  -> drv.Val
live sw.Y=1 auto.Y=1450 sel.Y=300 drv.Ok=1 drv.Err=0
caption "Jog switch DI4 is on, so G=1 and the drive gets the jog speed X1 (300 rpm). With DI4 off it gets AutoSpeed (1450 rpm)."
```

{{auto:pins}}

{{auto:facts}}
