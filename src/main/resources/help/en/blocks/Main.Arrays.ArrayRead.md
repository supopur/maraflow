---
title: ArrayRead (Read Array Element)
tags: [array, table, index, recipe, memory]
level: reference
see: [blocks/Main.Arrays.ArrayWrite, blocks/Control.LookupTable, reference/memory]
---

`Main.Arrays.ArrayRead` reads one element of a named array. `Idx` selects the element and `Val` returns its value. Arrays serve recipe tables, step parameters of a sequence, or a short history of measurements that one part of the program fills with [ArrayWrite](help:blocks/Main.Arrays.ArrayWrite) and another part reads.

{{auto:image}}

## Arrays

- An array exists as soon as a block names it. **Array Name** is set in Block Properties (default `ARR_0`). Every ArrayRead and ArrayWrite block with the same name, on any page and in any thread, uses the same array. Names are not case sensitive.
- Every array has a fixed size of `64` elements. The index is zero based: `Idx` runs from `0` to `63`.
- A program can use at most `8` different array names. A ninth and every further name silently share the eighth array, so eight is the practical limit.
- Elements are stored as 32-bit floating point numbers, whatever the block's **Data Type**. `Val` is converted to the type of the output pin: a stored `2.7` reads as `2` on an `INT` output (the fraction is cut off). Whole numbers are exact up to `16777216`.
- Arrays live in RAM and are not retentive. They start at `0` after a download, after a power cycle and after the PLC is stopped from MaraFlow. Pause and resume keep them.

## Out of range and En

If `Idx` is below `0` or above `63`, `Oob` is `1` and `Val` is `0`. Otherwise `Oob` is `0`.

With `En = 0` the block does nothing: `Val` and `Oob` keep their last values.

A read sees what ArrayWrite blocks stored earlier in the same scan, or in an earlier scan if the writer runs later in the execution order (more in [Threads and Execution Order](help:concepts/execution-order)).

## Example

A machine runs several products at different motor speeds. `ARR_0` holds one speed per product (element `0` for product `0`, element `1` for product `1`, and so on); another part of the program fills it with ArrayWrite. ArrayRead picks the speed of the selected product and MbRtuWrite sends it to the frequency inverter.

```fbd
block rcp Visual.Vars.IntVar        at 1,3  name=Product
block rd  Main.Arrays.ArrayRead     at 16,2 name=SpeedTable
block vfd Comm.ModbusRTU.MbRtuWrite at 32,1 name=VfdSpeed
wire rcp.Y  -> rd.Idx
wire rd.Val -> vfd.Val
live rcp.Y=2 rd.Val=1200 rd.Oob=0 vfd.Ok=1
caption "Product 2 is selected: element 2 of ARR_0 holds 1200 rpm, which is written to the inverter."
```

{{auto:pins}}

{{auto:facts}}
