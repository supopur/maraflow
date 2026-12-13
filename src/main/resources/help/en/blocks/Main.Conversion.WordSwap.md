---
title: WordSwap (16-bit Word Pack, Unpack and Byte Swap)
tags: [conversion, word, modbus, 32-bit, byte swap, endian]
level: reference
see: [getting-started/rs485-and-modbus, blocks/Comm.ModbusRTU.MbRtuRead, blocks/Main.Conversion.PackBits]
---

`Main.Conversion.WordSwap` converts between one 32-bit integer and two 16-bit words, or swaps the two bytes of a 16-bit word. It is made for Modbus, where a 32-bit counter or energy value is spread over two 16-bit registers, and where devices differ in word and byte order.

{{auto:image}}

## Word Operation

**Word Operation** in Block Properties selects the operation. All values are integers; nothing is converted to or from floating point.

- `Pack Words` (default): `Y = W1 * 65536 + W0`, built from the low 16 bits of each input. `W0` is the low word and `W1` the high word. `Y` is a signed 32-bit `INT`, so a high word of `32768` or more gives a negative `Y`. A negative input word such as `-1` (as a signed 16-bit register value) is taken as `65535`. `Hi` is not written.
- `Unpack Words`: splits `W0` into its low word on `Y` and its high word on `Hi`, both `0..65535`. `W1` is ignored.
- `Swap Bytes`: exchanges the high and low byte of the low 16 bits of `W0`: `0x1234` becomes `0x3412`. `Y` is `0..65535`; the upper 16 bits of `W0` are dropped. `W1` is ignored and `Hi` is not written.

For a device that sends the high word first, wiring its first register to `W1` and the second to `W0` swaps the word order.

With `En = 0` the block does not run and `Y` and `Hi` keep their last values.

## Example

A meter stores a 32-bit counter in two holding registers, low word first. Two Modbus reads fetch the words and WordSwap joins them.

```fbd
block lo Comm.ModbusRTU.MbRtuRead at 1,2  name=CntLow
block hi Comm.ModbusRTU.MbRtuRead at 1,8  name=CntHigh
block ws Main.Conversion.WordSwap at 18,1 name=Counter32
wire lo.Val -> ws.W0
wire hi.Val -> ws.W1
live lo.Val=4660 lo.Ok=1 hi.Val=1 hi.Ok=1 ws.Y=70196
caption "Pack Words: 1 * 65536 + 4660 = 70196 (0x00011234)."
```

{{auto:pins}}

{{auto:facts}}
