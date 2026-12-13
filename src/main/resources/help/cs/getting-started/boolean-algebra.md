---
title: Booleova algebra a logická hradla
tags: [boolean, logic, and, or, not, xor, nand, nor, xnor, beginner]
level: beginner
see: [getting-started/first-latch, getting-started/binary-adder, blocks/Bool.And]
---

# Booleova algebra a logická hradla

Logika v automatizaci pracuje se dvěma stavy: `1` (`TRUE`, pod napětím) a `0` (`FALSE`, bez napětí). Každý kombinační obvod lze sestavit ze tří základních operací (`AND`, `OR`, `NOT`) a z hradel, která se z nich odvozují (`NAND`, `NOR`, `XOR`, `XNOR`).

## Pravdivostní tabulka základních hradel

| `A` | `B` | `AND` | `OR` | `XOR` | `NAND` | `NOR` | `XNOR` |
|---|---|---|---|---|---|---|---|
| `0` | `0` | `0` | `0` | `0` | `1` | `1` | `1` |
| `0` | `1` | `0` | `1` | `1` | `1` | `0` | `0` |
| `1` | `0` | `0` | `1` | `1` | `1` | `0` | `0` |
| `1` | `1` | `1` | `1` | `0` | `0` | `0` | `1` |

- [Bool.And](help:blocks/Bool.And): výstup `Y = 1` jen tehdy, když jsou **všechny** vstupy `1`.
- [Bool.Or](help:blocks/Bool.Or): výstup `Y = 1`, když je **alespoň jeden** vstup `1`.
- [Bool.Not](help:blocks/Bool.Not): obrací jeden signál (`Y = 1`, když `X = 0`).
- [Bool.Xor](help:blocks/Bool.Xor): výstup `Y = 1`, když se vstupy **liší** (základ binárního sčítání a kontroly parity).

## Příklad: čerpadlo v automatickém nebo ručním režimu

Čerpadlo plní nádrž. Má běžet:

- v **automatickém** režimu (`DI2`), když je hladina **nízká** (`DI3`), nebo
- kdykoli obsluha drží tlačítko **ručního** režimu (`DI4`),
- ale **nikdy**, když je sepnuté čidlo **přetečení** (`DI5`).

V Booleově algebře: `Pump = ((Auto AND Low) OR Manual) AND NOT Overflow`

```fbd
block auto   IO.IREF  at 2,7  channel=DI2
block low    IO.IREF  at 2,8  channel=DI3
block manual IO.IREF  at 22,7 channel=DI4
block high   IO.IREF  at 38,6 channel=DI5
block and1   Bool.And at 12,4 name=AutoAndLow
block or1    Bool.Or  at 29,3 name=AutoOrManual
block and2   Bool.And at 45,2 name=NotOverflow neg=X2
block pump   IO.OREF  at 58,4 channel=DO10
wire auto.Y   -> and1.X1
wire low.Y    -> and1.X2
wire and1.Y   -> or1.X1
wire manual.Y -> or1.X2
wire or1.Y    -> and2.X1
wire high.Y   -> and2.X2
wire and2.Y   -> pump.X
live auto.Y=1 low.Y=1 manual.Y=0 high.Y=0 and1.Y=1 or1.Y=1 and2.Y=1
caption "Automatický režim a nízká hladina: čerpadlo (DO10) běží. Pruh nad X2 bloku NotOverflow znamená, že vstup je negovaný (NOT)."
```

Operace `NOT` nepotřebuje vlastní blok: vstupní pin se neguje příkazem **Negate Pin** (negovat pin) z nabídky, která se otevře kliknutím pravým tlačítkem na pin. Negovaný pin má nad svým názvem pruh.

## De Morganovy zákony

De Morganovy zákony pomáhají zjednodušit negované podmínky:

- `NOT (A AND B) = (NOT A) OR (NOT B)` (totéž jako `Bool.Nand`)
- `NOT (A OR B) = (NOT A) AND (NOT B)` (totéž jako `Bool.Nor`)

## Totéž ve Structured Text

Čerpadlo z příkladu:

```st
DO10 := ((DI2 AND DI3) OR DI4) AND NOT DI5;
```

Další klasika: **hlasování 2 ze 3**. Bezpečnostní výstup sepne jen tehdy, když se shodnou alespoň dvě ze tří redundantních čidel, takže jedno vadné čidlo ho nemůže ani vybavit, ani zablokovat:

```st
DO11 := (DI6 AND DI7) OR (DI7 AND DI9) OR (DI6 AND DI9);
```
