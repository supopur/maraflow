---
title: Ovládání 7segmentového displeje pomocí Mux a UnpackBits
tags: [7-segment, mux, unpackbits, bitmask, display, conversion]
level: beginner
see: [blocks/Main.Switches.Mux, blocks/Main.Conversion.UnpackBits, blocks/Visual.Segment]
---

# Ovládání 7segmentového displeje pomocí Mux a UnpackBits

Sedmisegmentový displej ([Visual.Segment](help:blocks/Visual.Segment)) má 7 samostatných LED segmentů (`A` až `G`) a desetinnou tečku (`DP`). Místo samostatných komparátorů pro každý segment se dá vzor každé číslice zapsat jako jedno celé číslo (bitovou masku), aktivní číslice vybrat blokem [Main.Switches.Mux](help:blocks/Main.Switches.Mux) a rozdělit ji na logické piny blokem [Main.Conversion.UnpackBits](help:blocks/Main.Conversion.UnpackBits).

## Tabulka bitových masek segmentů (bity B0..B6 -> A..G)

Bit `0` (hodnota `1`) patří segmentu `A`, bit `1` (`2`) segmentu `B`, ..., bit `6` (`64`) segmentu `G`:

| Číslice | Svítící segmenty | Binárně (`GFEDCBA`) | Bitová maska (desítkově) |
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

## Zapojení Mux -> UnpackBits -> Segment

1. Na stránku se vloží blok [Mux](help:blocks/Main.Switches.Mux) a ve vlastnostech bloku se **Input Count** (počet vstupů) nastaví na `10`, aby měl vstupy `X0..X9`.
2. Do vstupů `X0..X9` se zapíše bitová maska každé číslice z tabulky.
3. Číslice se připojí na vstup `Adr`: `Mux` pošle na výstup `Y` vstup s tímto číslem.
4. Výstup `Y` vede na [UnpackBits](help:blocks/Main.Conversion.UnpackBits) a jeho výstupy `B0..B6` na segmenty `A..G`.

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
caption "Digit = 2: Patterns vybere X2 = 91, ToSegments ho rozdělí na bity a displej ukáže 2."
```

V tomto příkladu číslice pochází z bloku `IntVar`, jehož hodnota se dá během simulace měnit. Ve skutečném programu to bude například `CV` čítače nebo jedna číslice naměřené hodnoty. Fyzický displej se ovládá tak, že se `B0..B6` místo na blok `Segment` připojí na výstupy (`OREF`). Druhou možností je budič displeje [CH455G](help:blocks/IO.CH455G), který dekódování udělá sám.
