---
title: Data Types and Wire Colors
tags: [types, bool, int, long, float, real, dint, colors]
level: reference
see: [concepts/fbd-ld-st, editor/fbd-canvas]
---

# Data Types and Wire Colors

Pins and wires in Maraflow are color-coded by data type so signal widths and conversions are immediately visible.

| Type | Width | Range | Wire color |
|---|---|---|---|
| `BOOL` | 1 bit | `0` or `1` (`FALSE` / `TRUE`) | green, thick when `1` during simulation |
| `INT` | 32-bit signed | `-2147483648` .. `2147483647` | black |
| `LONG` | 64-bit signed | for Unix timestamps and very large counts | purple |
| `FLOAT` | 32-bit floating point | about 7 significant digits | blue |

Times are plain `INT` values in milliseconds (`PT = 3000` is 3 s). Analog inputs `AI0..AI3` and outputs `AO0`, `AO1` are `INT` raw values.

Structured Text also accepts the IEC type names: `DINT` and `LINT` mean `LONG`, `REAL` and `LREAL` mean `FLOAT`, and other integer names mean `INT`.

## Implicit Conversions

When two compatible numeric or boolean pins of different types are wired together, the wire splits color at its midpoint and the bytecode compiler inserts an implicit conversion opcode (reported in the compilation log).
