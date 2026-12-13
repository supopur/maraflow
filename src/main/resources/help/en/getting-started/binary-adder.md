---
title: Binary Adders in FBD
tags: [binary, adder, half-adder, full-adder, xor, and, fbd]
level: beginner
see: [getting-started/boolean-algebra, blocks/Bool.Xor, blocks/Bool.And, blocks/Bool.Or]
---

# Binary Adders in FBD

This page shows how plain logic gates can do arithmetic. Every adder inside a processor is built from **half adders** and **full adders**. It is also a good exercise in macros: a small circuit is built once and reused as a block.

## Half Adder (2 Inputs: A, B)

A Half Adder adds two 1-bit numbers `A` and `B` and produces:

- `Sum = A XOR B`
- `Carry = A AND B`

| `A` | `B` | `Sum` | `Carry` |
|---|---|---|---|
| `0` | `0` | `0` | `0` |
| `0` | `1` | `1` | `0` |
| `1` | `0` | `1` | `0` |
| `1` | `1` | `0` | `1` |

```fbd
block in  Macro.MacroIn  at 2,6  name=Inputs out=A:BOOL,B:BOOL
block and Bool.And       at 20,5 name=Carry
block xor Bool.Xor       at 20,11 name=Sum
block out Macro.MacroOut at 34,5 name=Outputs in=C:BOOL,Sum:BOOL
wire in.A -> and.X1
wire in.B -> and.X2
wire in.A -> xor.X1 via 9,8.5 15,8.5 15,14.5 20,14.5
wire in.B -> xor.X2 via 9,9.5 12,9.5 12,15.5 20,15.5
wire and.Y -> out.C
wire xor.Y -> out.Sum via 27,13.5 30,13.5 30,8.5 34,8.5
caption "Half adder: Sum = A XOR B, carry C = A AND B."
```

## Full Adder (3 Inputs: A, B, Cin)

To chain multiple bits together, each bit position must also accept a carry-in `Cin` from the previous stage. The half adder above is saved as a [Macro](help:editor/pages-and-macros) named `HalfAdder`: its `MacroIn` block gives the macro its inputs (`A`, `B`) and its `MacroOut` block its outputs (`C`, `Sum`). A full adder then uses it twice and combines the two carries with `Bool.Or`:

- `Sum = (A XOR B) XOR Cin`
- `Cout = (A AND B) OR ((A XOR B) AND Cin)`

```fbd
block in  Macro.MacroIn        at 2,2  name=Inputs out=A:BOOL,B:BOOL,Cin:BOOL
block ha1 Macro.User.HalfAdder at 12,2 name=HalfAdder1 in=A:BOOL,B:BOOL out=C:BOOL,Sum:BOOL
block ha2 Macro.User.HalfAdder at 26,5 name=HalfAdder2 in=A:BOOL,B:BOOL out=C:BOOL,Sum:BOOL
block or  Bool.Or              at 40,1 name=CarryOr
block out Macro.MacroOut       at 52,1 name=Outputs in=Cout:BOOL,Sum:BOOL
wire in.A    -> ha1.A
wire in.B    -> ha1.B
wire in.Cin  -> ha2.B via 9,6.5 21,6.5 21,8.5 26,8.5
wire ha1.Sum -> ha2.A via 20,5.5 23,5.5 23,7.5 26,7.5
wire ha1.C   -> or.X1
wire ha2.C   -> or.X2 via 34,7.5 37,7.5 37,5.5 40,5.5
wire or.Y    -> out.Cout
wire ha2.Sum -> out.Sum via 34,8.5 49,8.5 49,4.5 52,4.5
caption "Full adder: two half adders and an OR for the carry. Inputs A, B and the carry from the previous bit (Cin)."
```

To add two 4-bit numbers, the full adder is saved as a macro too and four of them are chained: the `Cout` of each bit goes to the `Cin` of the next one. This is a learning exercise: a real program simply uses [Math.Add](help:blocks/Math.Add).
