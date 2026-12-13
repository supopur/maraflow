---
title: UnpackBits (Byte to 8 Bits)
tags: [conversion, bits, unpack, byte, bitmask, status word]
level: reference
see: [blocks/Main.Conversion.PackBits, blocks/Math.Bitwise, blocks/Control.LookupTable]
---

`Main.Conversion.UnpackBits` splits the low byte of an integer into eight boolean outputs. Typical uses are reading the individual flags of a status word from a Modbus device, driving outputs from a bit pattern, and, with a [LookupTable](help:blocks/Control.LookupTable), driving the segments of a 7-segment display. [PackBits](help:blocks/Main.Conversion.PackBits) does the reverse.

{{auto:image}}

## Bit order

**Bit Order** in Block Properties sets which output carries the lowest bit:

- `LSB First` (default): `B0` is bit 0 (value `1`) and `B7` is bit 7 (value `128`).
- `MSB First`: `B0` is bit 7 and `B7` is bit 0.

Only bits `0..7` of `In` are used; higher bits are ignored, so `In = 257` gives the same outputs as `In = 1`. A negative `In` is taken in two's complement: `In = -1` sets all eight outputs to `1`.

Bits `8..15` of a 16-bit word are read after a shift with [Bitwise](help:blocks/Math.Bitwise) (`SHR` by `8`).

With `En = 0` the block does not run and all outputs keep their last values.

## Example

Two flags of a device status register shown on lamps: bit 0 (running) and bit 3 (fault).

```fbd
block rd  Comm.ModbusRTU.MbRtuRead   at 1,2  name=DevStatus
block up  Main.Conversion.UnpackBits at 15,1 name=StatusBits
block run IO.OREF                    at 27,3 channel=DO2 name=RunLamp
block flt IO.OREF                    at 27,6 channel=DO3 name=FaultLamp
wire rd.Val -> up.In
wire up.B0  -> run.X
wire up.B3  -> flt.X
live rd.Val=5 rd.Ok=1 up.B0=1 up.B3=0
caption "5 = 0b00000101: B0 is 1 and B3 is 0 (LSB First), so the run lamp on DO2 is on and the fault lamp on DO3 is off."
```

{{auto:pins}}

{{auto:facts}}
