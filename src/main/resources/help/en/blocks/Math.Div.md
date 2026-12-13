---
title: Div (Division)
tags: [math, div, division, quotient, modulo]
level: reference
see: [blocks/Math.Mod, blocks/Math.Mul, concepts/data-types]
---

`Math.Div` divides `A` by `B` and outputs the quotient on `Y`. `Err` reports a division by zero, so the rest of the program can react instead of using a wrong value. Typical uses are averages, unit conversions and ratios.

{{auto:image}}

## Behaviour

- **Integer division** (`INT`, `LONG`): the result is truncated toward zero. `7 / 2 = 3`, `-7 / 2 = -3`.
- **`FLOAT`**: normal division with decimals, `7 / 2 = 3.5`.
- **Division by zero**: when `B = 0` (with `FLOAT`, when `B` is closer to zero than `1e-12`), `Y = 0` and `Err = 1`. The next scan with a valid `B` clears `Err` again.
- `En = 0`: the block does not calculate and `Y` and `Err` keep their last values.

## Block Properties

- **Data Type** (default `INT`): applies to `A`, `B`, `Y` and `Mod`. `Err` stays `BOOL`.
- **Modulo Output** (default `No`): `Yes` adds a `Mod` output with the remainder of the same division, calculated exactly like `Math.Mod`. When `B = 0`, `Mod = 0`.

## Example

A flow meter gives 100 pulses per litre. `Pulses` stands for the pulse count from a counter elsewhere in the program; `Div` turns it into whole litres for a 4-digit LED display.

```fbd
block cnt Visual.Vars.IntVar at 1,3  name=Pulses
block div Math.Div           at 13,2 name=ToLitres { B=100 }
block led IO.CH455G          at 26,1 name=Display { Dec=0 }
wire cnt.Y -> div.A
wire div.Y -> led.Val
live cnt.Y=2350 div.Y=23 div.Err=0 led.Act=1
caption "2350 / 100 = 23 litres (integer division drops the remainder). The display shows 23."
```

{{auto:pins}}

{{auto:facts}}

## Tips

- If `B` comes from a value that can be `0` (a counter, an operator entry), `Err` can select a safe value through `Main.Switches.Sel`.
- Averages need `FLOAT`, otherwise the fractional part is lost.
