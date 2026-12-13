---
title: Mod (Remainder)
tags: [math, mod, modulo, remainder]
level: reference
see: [blocks/Math.Div, concepts/data-types]
---

`Math.Mod` outputs the remainder of the division `A / B` on `Y`. It suits repeating patterns: every Nth item, odd or even counts, alternating two pumps, or wrapping a counter around a fixed range. `Err` reports a division by zero.

{{auto:image}}

## Behaviour

The remainder has the same sign as `A` (the division is truncated toward zero):

| `A` | `B` | `Y` |
|---|---|---|
| `7` | `3` | `1` |
| `-7` | `3` | `-1` |
| `7` | `-3` | `1` |
| `7.5` | `2` | `1.5` (`FLOAT`) |

- **Division by zero**: when `B = 0` (with `FLOAT`, when `B` is closer to zero than `1e-12`), `Y = 0` and `Err = 1`. The next scan with a valid `B` clears `Err` again.
- `En = 0`: the block does not calculate and `Y` and `Err` keep their last values.

## Data Type

The data type is configurable (Data Type in Block Properties, default `INT`) and applies to `A`, `B` and `Y`; `Err` stays `BOOL`. With `FLOAT` the remainder keeps its decimals, as in the last row of the table.

When the quotient is needed too, `Math.Div` with **Modulo Output** set to `Yes` gives both from one block.

## Example

Two pumps alternating on every start. `Starts` stands for a start counter elsewhere in the program:

```fbd
block n   Visual.Vars.IntVar at 1,3  name=Starts
block mod Math.Mod           at 13,2 name=OddEven { B=2 }
block out IO.OREF            at 25,4 channel=DO6 name=PumpSel
wire n.Y   -> mod.A
wire mod.Y -> out.X
live n.Y=7 mod.Y=1 mod.Err=0
caption "Y is 1 for odd start counts and 0 for even ones, so DO6 selects the second pump on every other start."
```

{{auto:pins}}

{{auto:facts}}
