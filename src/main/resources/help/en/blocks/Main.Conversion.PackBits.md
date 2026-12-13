---
title: PackBits (8 Bits to Byte)
tags: [conversion, bits, pack, byte, bitmask, status word]
level: reference
see: [blocks/Main.Conversion.UnpackBits, blocks/Math.Bitwise, blocks/Main.Conversion.WordSwap]
---

`Main.Conversion.PackBits` combines eight boolean inputs into one integer. Typical uses are building a status byte for Modbus or a register, turning a set of switches into a number, and sending a group of flags over one wire. [UnpackBits](help:blocks/Main.Conversion.UnpackBits) does the reverse.

{{auto:image}}

## Bit order

**Bit Order** in Block Properties sets which input is the lowest bit:

- `LSB First` (default): `B0` is bit 0 (value `1`) and `B7` is bit 7 (value `128`). `Y = B0*1 + B1*2 + B2*4 + ... + B7*128`.
- `MSB First`: `B0` is bit 7 (value `128`) and `B7` is bit 0 (value `1`).

`Y` is always in the range `0..255`; it is never negative. Unwired inputs count as `0` unless set to `1` as a constant.

With `En = 0` the block does not run and `Y` keeps its last value.

## Example

Two door switches and the pump running signal packed into a status byte and sent to an operator panel with one Modbus write.

```fbd
block d1  IO.IREF                   at 1,5  channel=DI2 name=Door1
block d2  IO.IREF                   at 1,6  channel=DI3 name=Door2
block pmp IO.IREF                   at 1,7  channel=DI4 name=PumpRun
block pk  Main.Conversion.PackBits  at 11,2 name=Status
block wr  Comm.ModbusRTU.MbRtuWrite at 26,1 name=SendStatus
wire d1.Y  -> pk.B0
wire d2.Y  -> pk.B1
wire pmp.Y -> pk.B2
wire pk.Y  -> wr.Val
live d1.Y=1 d2.Y=0 pmp.Y=1 pk.Y=5 wr.Ok=1
caption "LSB First: B0 + B2 = 1 + 4 = 5. Door 1 is closed, door 2 is open, the pump runs."
```

{{auto:pins}}

{{auto:facts}}
