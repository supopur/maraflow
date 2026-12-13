---
title: Binární sčítačky v FBD
tags: [binary, adder, half-adder, full-adder, xor, and, fbd]
level: beginner
see: [getting-started/boolean-algebra, blocks/Bool.Xor, blocks/Bool.And, blocks/Bool.Or]
---

# Binární sčítačky v FBD

Tato stránka ukazuje, jak obyčejná logická hradla umí počítat. Každá sčítačka uvnitř procesoru je složená z **polovičních sčítaček** a **úplných sčítaček**. Je to také dobré cvičení na makra: malý obvod se postaví jednou a pak se používá jako blok.

## Poloviční sčítačka (2 vstupy: A, B)

Poloviční sčítačka sečte dvě jednobitová čísla `A` a `B` a vytvoří:

- `Sum = A XOR B` (součet)
- `Carry = A AND B` (přenos)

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
caption "Poloviční sčítačka: Sum = A XOR B, přenos C = A AND B."
```

## Úplná sčítačka (3 vstupy: A, B, Cin)

Aby bylo možné řetězit více bitů, musí každý bit přijímat také přenos `Cin` z předchozího stupně. Poloviční sčítačka výše se proto uloží jako [makro](help:editor/pages-and-macros) s názvem `HalfAdder`: blok `MacroIn` určuje vstupy makra (`A`, `B`) a blok `MacroOut` jeho výstupy (`C`, `Sum`). Úplná sčítačka ho pak použije dvakrát a oba přenosy spojí blokem `Bool.Or`:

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
caption "Úplná sčítačka: dvě poloviční sčítačky a OR pro přenos. Vstupy A, B a přenos z předchozího bitu (Cin)."
```

Pro sečtení dvou 4bitových čísel se jako makro uloží i úplná sčítačka a zřetězí se čtyři kusy: `Cout` každého bitu vede do `Cin` následujícího. Jde o cvičení: ve skutečném programu stačí blok [Math.Add](help:blocks/Math.Add).
