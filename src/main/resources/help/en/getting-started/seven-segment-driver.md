---
title: 7-Segment Display Driver with Mux and UnpackBits
tags: [7-segment, mux, unpackbits, bitmask, display, conversion]
level: beginner
see: [blocks/Main.Switches.Mux, blocks/Main.Conversion.UnpackBits, blocks/Visual.Segment]
---

# 7-Segment Display Driver with Mux and UnpackBits

A 7-segment display ([Visual.Segment](help:blocks/Visual.Segment)) has 7 individual LED segments (`A` through `G`) plus a decimal point (`DP`). Instead of separate comparators for every segment, each digit's pattern can be encoded as a single integer bitmask: [Main.Switches.Mux](help:blocks/Main.Switches.Mux) selects the active digit and [Main.Conversion.UnpackBits](help:blocks/Main.Conversion.UnpackBits) splits it into boolean pins.

## Segment Bitmask Table (Bits B0..B6 -> A..G)

Bit `0` (`1`) is assigned to `A`, bit `1` (`2`) to `B`, ..., bit `6` (`64`) to `G`:

| Digit | Segments Lit | Binary (`GFEDCBA`) | Decimal Bitmask |
|---|---|---|---|
| `0` | `A,B,C,D,E,F` | `0111111` | `63` |
| `1` | `B,C` | `0000110` | `6` |
| `2` | `A,B,D,E,G` | `1011011` | `91` |
| `3` | `A,B,C,D,G` | `1001111` | `79` |
| `4` | `B,C,F,G` | `1100110` | `102` |
| `5` | `A,C,D,F,G` | `1101101` | `109` |
| `6` | `A,C,D,E,F,G` | `1111101` | `125` |
| `7` | `A,B,C` | `0000111` | `7` |
| `8` | `A,B,C,D,E,F,G` | `1111111` | `127` |
| `9` | `A,B,C,D,F,G` | `1101111` | `111` |

## Wiring Mux -> UnpackBits -> Segment

1. A [Mux](help:blocks/Main.Switches.Mux) gets **Input Count** `10` in its block properties, so it has inputs `X0..X9`.
2. The bitmask of each digit from the table is typed into `X0..X9`.
3. The digit is wired to `Adr`: `Mux` passes the input with that number to `Y`.
4. `Y` is wired to [UnpackBits](help:blocks/Main.Conversion.UnpackBits), and its outputs `B0..B6` to the segments `A..G`.

```fbd
block digit Visual.Vars.IntVar         at 2,3  name=Digit
block mux   Main.Switches.Mux          at 13,2 name=Patterns { X0=63 X1=6 X2=91 X3=79 X4=102 X5=109 X6=125 X7=7 X8=127 X9=111 }
block unpk  Main.Conversion.UnpackBits at 27,1 name=ToSegments
block seg   Visual.Segment             at 40,1 name=Display
wire digit.Y -> mux.Adr
wire mux.Y   -> unpk.In
wire unpk.B0 -> seg.A
wire unpk.B1 -> seg.B
wire unpk.B2 -> seg.C
wire unpk.B3 -> seg.D
wire unpk.B4 -> seg.E
wire unpk.B5 -> seg.F
wire unpk.B6 -> seg.G
live digit.Y=2 mux.Y=91 unpk.B0=1 unpk.B1=1 unpk.B2=0 unpk.B3=1 unpk.B4=1 unpk.B5=0 unpk.B6=1 unpk.B7=0
caption "Digit = 2: Patterns picks X2 = 91, ToSegments splits it into bits, and the display shows 2."
```

In this example the digit comes from an `IntVar` that can be changed during simulation. In a real program it is, for example, the `CV` of a counter or one digit of a measured value. A physical display is driven by wiring `B0..B6` to outputs (`OREF`) instead of the `Segment` block, or by the [CH455G](help:blocks/IO.CH455G) display driver, which does the decoding itself.
