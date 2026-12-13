---
title: Bitwise (Bit and Shift Operations)
tags: [math, bitwise, bits, mask, shift, rotate, status-word]
level: reference
see: [blocks/Main.Conversion.UnpackBits, blocks/Main.Conversion.PackBits, blocks/Main.Conversion.WordSwap, concepts/data-types]
---

`Math.Bitwise` works on the individual bits of a 32-bit integer. Typical uses are testing or changing single bits in a status or control word (for example a Modbus register of a drive), applying masks, and shifting values. **Bit Operation** in Block Properties selects the operation (default `BAND`).

`A` and `B` are read as 32-bit `INT` values. A `FLOAT` input is truncated toward zero, a `LONG` input keeps only its lower 32 bits. `Y` is a signed `INT`, so a result with bit 31 set shows as a negative number.

{{auto:image}}

## Operations

| Bit Operation | `Y` | `A` | `B` |
|---|---|---|---|
| `BAND` | `A AND B` | value | mask |
| `BOR` | `A OR B` | value | mask |
| `BXOR` | `A XOR B` | value | mask |
| `BNOT` | `NOT A` (all 32 bits inverted) | value | ignored |
| `SHL` | `A` shifted left by `n`, zeros enter from the right | value | shift count `n` |
| `SHR` | `A` shifted right by `n`, zeros enter from the left | value | shift count `n` |
| `ROL` | `A` rotated left by `n` (bit 31 wraps to bit 0) | value | shift count `n` |
| `ROR` | `A` rotated right by `n` (bit 0 wraps to bit 31) | value | shift count `n` |
| `BSET` | `A` with bit `n` set to `1` | value | bit index `n` |
| `BCLR` | `A` with bit `n` cleared to `0` | value | bit index `n` |
| `BTST` | bit `n` of `A`, as `0` or `1` | value | bit index `n` |

For shifts, rotations and the bit operations only the lowest 5 bits of `B` are used, so `n` is always `0..31` (`B = 33` acts like `1`). `SHR` is a logical shift: a negative `A` does not keep its sign (`-16 SHR 1 = 2147483640`).

## Worked Example

With `A = 12` (`0b1100`) and `B = 10` (`0b1010`):

| Operation | `Y` | Binary |
|---|---|---|
| `BAND` | `8` | `0b1000` |
| `BOR` | `14` | `0b1110` |
| `BXOR` | `6` | `0b0110` |
| `BNOT` | `-13` | all bits of `12` inverted |

With `A = 12` and `B = 2`: `SHL` gives `48`, `SHR` gives `3`, `BSET` gives `12` (bit 2 is already set), `BCLR` gives `8`, `BTST` gives `1`. With `A = 1`, `ROR` by `B = 1` gives `-2147483648` (only bit 31 set).

When `En = 0` the block does not calculate and `Y` keeps its last value.

## Example

The status word of a drive read over Modbus, with its fault bit picked out:

```fbd
block rd  Comm.ModbusRTU.MbRtuRead at 1,2  name=DriveStatus
block bit Math.Bitwise             at 14,1 name=FaultBit { B=3 }
block out IO.OREF                  at 26,3 channel=DO6 name=FaultLamp
wire rd.Val -> bit.A
wire bit.Y  -> out.X
live rd.Val=575 rd.Ok=1 rd.Err=0 bit.Y=1
caption "Bit Operation = BTST. The status word 575 (0x023F) has bit 3 set, so Y is 1 and the fault lamp on DO6 lights."
```

{{auto:pins}}

{{auto:facts}}

## Tips

- For splitting a word into 8 separate `BOOL` outputs at once, `Main.Conversion.UnpackBits` is simpler than eight `BTST` blocks.
- One bit of a control word is changed by chaining `BSET` or `BCLR` and writing the result back.
