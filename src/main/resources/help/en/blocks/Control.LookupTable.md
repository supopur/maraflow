---
title: LookupTable (LUT)
tags: [control, lut, lookup, 7-segment, interpolation]
level: reference
see: [blocks/Main.Conversion.UnpackBits]
---

`Control.LookupTable` maps an input `X` to `Y` using `TableData` (`x=y` pairs separated by commas). Two modes are supported via `LutMode`:
- **Table (Exact Index)**: Matches `X` to an integer key and outputs `Y` (sets `Err=1` if not found).
- **Interpolate (Linear)**: Piecewise linear interpolation between sorted `(x, y)` breakpoints, clamping outside the endpoints.

{{auto:image}}

## Example: 7-Segment Digit Decoder (`LUT` + `UnpackBits`)

A digit `0..9` (here from the variable `Digit`) is decoded into individual `A..G` segment outputs by a `LUT` (in `Table (Exact Index)` mode) wired into `Main.Conversion.UnpackBits`:

- `TableData`: `0=63, 1=6, 2=91, 3=79, 4=102, 5=109, 6=125, 7=7, 8=127, 9=111` (standard `gfedcba` bitmask, where `B0=A`, `B1=B`, ..., `B6=G`).

```fbd
block dig  Visual.Vars.IntVar         at 1,3  name=Digit
block lut  Control.LookupTable        at 13,2 name=Seg7Lut
block unpk Main.Conversion.UnpackBits at 27,1 name=SegBits
wire dig.Y -> lut.X
wire lut.Y -> unpk.In
live dig.Y=2 lut.Y=91 lut.Err=0 unpk.B0=1 unpk.B1=1 unpk.B2=0 unpk.B3=1 unpk.B4=1 unpk.B5=0 unpk.B6=1 unpk.B7=0
caption "LutMode = Table (Exact Index). For Digit = 2 the LUT outputs 91 (0b1011011), so B0..B6 light segments A, B, D, E and G. B0..B6 go to the segment outputs."
```

{{auto:pins}}

{{auto:facts}}
