---
title: ArrayWrite (Write Array Element)
tags: [array, table, index, recipe, logging, memory]
level: reference
see: [blocks/Main.Arrays.ArrayRead, reference/memory, concepts/execution-order]
---

`Main.Arrays.ArrayWrite` stores `Val` into element `Idx` of a named array. [ArrayRead](help:blocks/Main.Arrays.ArrayRead) reads the elements back anywhere in the program. Typical uses are filling a recipe table, recording a value per step or per product, and keeping a short history of measurements.

{{auto:image}}

## Arrays

- **Array Name** is set in Block Properties (default `ARR_0`). All ArrayRead and ArrayWrite blocks with the same name share one array, across pages and threads. Names are not case sensitive.
- Every array has `64` elements with a zero based index, `0..63`.
- A program can use at most `8` different array names. A ninth and every further name silently share the eighth array.
- Elements are stored as 32-bit floating point numbers. **Data Type** only sets the type of the `Val` pin. `INT` values are exact up to `16777216`; larger `INT` and `LONG` values lose their lowest digits.
- Arrays are not retentive. All elements are `0` after a download, after a power cycle and after the PLC is stopped from MaraFlow.

## Writing

The block writes in every scan while `En = 1`. A value is stored only once when `En` gets a one-scan pulse, for example from [R_TRIG](help:blocks/Bool.R_TRIG).

If `Idx` is below `0` or above `63`, nothing is written and `Oob` is `1`. A valid index gives `Oob = 0`.

With `En = 0` nothing is written and `Oob` keeps its last value.

Several blocks may write the same array. Within one scan the last write in execution order wins, and an ArrayRead placed before the writer sees the value from the previous scan.

## Example

A teach button stores the current temperature as the reference value in element `0` of `ARR_0`. The rising edge makes the block write once per press instead of in every scan.

```fbd
block tmp  Comm.I2C.TMP75         at 1,3  name=Temp
block btn  IO.IREF                at 16,4 channel=DI3 name=TeachBtn
block edge Bool.R_TRIG            at 23,1 name=TeachEdge
block aw   Main.Arrays.ArrayWrite at 37,1 type=FLOAT name=StoreRef { Idx=0 }
wire btn.Y   -> edge.Clk
wire edge.Q  -> aw.En
wire tmp.Tmp -> aw.Val
live tmp.Tmp=21.5 tmp.Ok=1 aw.Oob=0
caption "Each press of the button on DI3 writes the temperature (21.5) once into ARR_0 element 0."
```

{{auto:pins}}

{{auto:facts}}
