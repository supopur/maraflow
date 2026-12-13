---
title: Boolean Algebra and Logic Gates
tags: [boolean, logic, and, or, not, xor, nand, nor, xnor, beginner]
level: beginner
see: [getting-started/first-latch, getting-started/binary-adder, blocks/Bool.And]
---

# Boolean Algebra and Logic Gates

Automation logic works with two states: `1` (`TRUE`, energized) and `0` (`FALSE`, de-energized). Every combinational circuit can be built from three fundamental operations (`AND`, `OR`, `NOT`) and their derived gates (`NAND`, `NOR`, `XOR`, `XNOR`).

## Basic Gates Truth Table

| `A` | `B` | `AND` | `OR` | `XOR` | `NAND` | `NOR` | `XNOR` |
|---|---|---|---|---|---|---|---|
| `0` | `0` | `0` | `0` | `0` | `1` | `1` | `1` |
| `0` | `1` | `0` | `1` | `1` | `1` | `0` | `0` |
| `1` | `0` | `0` | `1` | `1` | `1` | `0` | `0` |
| `1` | `1` | `1` | `1` | `0` | `0` | `0` | `1` |

- [Bool.And](help:blocks/Bool.And): Output `Y = 1` only when **all** inputs are `1`.
- [Bool.Or](help:blocks/Bool.Or): Output `Y = 1` when **at least one** input is `1`.
- [Bool.Not](help:blocks/Bool.Not): Inverts a single signal (`Y = 1` when `X = 0`).
- [Bool.Xor](help:blocks/Bool.Xor): Output `Y = 1` when inputs **differ** (essential for binary addition and parity).

## Example: Pump in Automatic or Manual Mode

A pump fills a tank. It should run:

- in **automatic** mode (`DI2`) when the level is **low** (`DI3`), or
- whenever the operator holds the **manual** button (`DI4`),
- but **never** when the **overflow** sensor (`DI5`) is on.

In boolean algebra: `Pump = ((Auto AND Low) OR Manual) AND NOT Overflow`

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
caption "Automatic mode and low level: the pump (DO10) runs. The bar over X2 of NotOverflow means the input is negated (NOT)."
```

The `NOT` does not need its own block: **Negate Pin** in the context menu of an input pin inverts it. A bar over the pin name shows the negation.

## De Morgan's Laws

De Morgan's laws simplify inverted conditions:

- `NOT (A AND B) = (NOT A) OR (NOT B)` (same as `Bool.Nand`)
- `NOT (A OR B) = (NOT A) AND (NOT B)` (same as `Bool.Nor`)

## The same in Structured Text

The pump from the example:

```st
DO10 := ((DI2 AND DI3) OR DI4) AND NOT DI5;
```

Another classic: **2-out-of-3 voting**. A safety output switches only when at least two of three redundant sensors agree, so one faulty sensor can neither trip nor block it:

```st
DO11 := (DI6 AND DI7) OR (DI7 AND DI9) OR (DI6 AND DI9);
```
