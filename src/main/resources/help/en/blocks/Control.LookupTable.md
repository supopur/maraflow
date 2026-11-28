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

Decode a digit `0..9` into individual `A..G` segment outputs using `LUT` (in `Table (Exact Index)` mode) wired into `Main.Conversion.UnpackBits`:

- `TableData`: `0=63, 1=6, 2=91, 3=79, 4=102, 5=109, 6=125, 7=7, 8=127, 9=111` (standard `gfedcba` bitmask, where `B0=A`, `B1=B`, ..., `B6=G`).

```fbd
block lut Control.LookupTable at 4,1 name=Seg7Lut { X=2 }
block unpk Main.Conversion.UnpackBits at 17,1 name=SegBits
wire lut.Y -> unpk.In
caption "For X=2, LUT outputs 91 (0b1011011), so UnpackBits sets A=1, B=1, C=0, D=1, E=1, F=0, G=1."
```

{{auto:pins}}

{{auto:facts}}
