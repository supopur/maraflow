---
title: CH455G (4-Digit 7-Segment Display Driver)
tags: [io, display, 7-segment, ch455g, led]
level: reference
see: [getting-started/seven-segment-driver, blocks/Visual.Segment]
---

`IO.CH455G` drives a 4-digit 7-segment LED display through a WCH CH455G controller on two digital pins. It shows a number (`Val` with `Dec` decimal places) or, in raw mode, any pattern per digit. `Brt` sets the brightness from `1` (dimmest) to `8` (full).

{{auto:image}}

## Wiring

The module's `SCL` and `SDA` connect to any two digital pins, set as **SCL Pin** and **SDA Pin** in Block Properties (defaults `DIO2` and `DIO3`). Both pins are driven open-drain with the internal pull-ups enabled. The PLC sends the data in the background at about 80 kHz, and only digits that changed are sent again.

A PLC takes one `IO.CH455G` block. Two blocks share one driver, fight over it, and the digits ghost; the project check warns about it.

`Act` is `1` while `En = 1` and both pins are valid. The CH455G does not confirm the data, so `Act` stays `1` even when no display is connected.

## Active Digits

**Active Digits** selects which of the positions `D0..D3` are used. Digits fill the active positions from `D0` (most significant) to `D3` (least significant). Unused positions stay dark, and a number is right-aligned within the active positions.

## Number mode

With **Display Mode** set to `Number`:

- `Val` is rounded to `Dec` decimal places (`0..3`, and at most one less than the number of active digits). The decimal point lights on the digit before the fraction.
- Leading zeros are blank, except the single zero before the decimal point (`0.05`).
- A negative number gets a `-` in front of its first digit, which costs one position: four digits show `-999..9999` with `Dec = 0`, or `-99.9..999.9` with `Dec = 1`.
- A value that does not fit, `NaN` or infinity shows `-` on every active digit.

## Raw mode

With **Display Mode** set to `Raw Segments`, the block gets one `INT` input `D0..D3` for each active digit, plus `DpMask`:

| Digit value | Shows |
|---|---|
| `0..15` | `0..9`, `A`, `b`, `C`, `d`, `E`, `F` |
| `-2` | `-` |
| `256 + s` (`s` = `0..255`) | raw segments `s`: bit 0 = `A` ... bit 6 = `G`, bit 7 = `DP` |
| anything else (for example `-1`) | blank |

`DpMask` bit `i` lights the decimal point of digit `Di`. The segment bit layout is the one in [7-Segment Display Driver](help:getting-started/seven-segment-driver).

## En

With `En = 0` the display is switched off and blanked, and `Act` is `0`. It lights again with the current value when `En` returns to `1`.

## Example

A temperature with one decimal place at half brightness:

```fbd
block t   Visual.Vars.FloatVar at 1,2  name=TempC
block dsp IO.CH455G            at 12,1 name=Display { Dec=1 Brt=4 }
wire t.Y -> dsp.Val
live t.Y=23.46 dsp.Act=1
caption "Display Mode = Number, Active Digits = D0..D3. The display shows ' 23.5'."
```

{{auto:pins}}

{{auto:facts}}
