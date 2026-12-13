---
title: How a PLC Program Runs
tags: [scan-cycle, threads, execution, order, beginner]
level: beginner
see: [getting-started/first-latch, concepts/execution-order, concepts/fbd-ld-st]
---

# How a PLC Program Runs

A desktop program starts, does its job and ends. A PLC program never ends: the PLC runs it again and again, many times per second. One pass through the program is called a **scan**.

```diagram
layout lr
node IN "1. Read inputs" sub="IREF blocks read DI / AI" color=teal
node RUN "2. Run the logic" sub="blocks in order O:1, O:2, ..." color=blue
node OUT "3. Write outputs" sub="OREF blocks set DO / AO" color=orange
edge IN -> RUN
edge RUN -> OUT
edge OUT -> IN "next scan, e.g. 100 ms later"
caption "One scan of a thread. MaraFlow repeats it for every thread at that thread's period."
```

## What happens in one scan

The blocks of a thread run one after another, in their execution order (`O:` on each block). Each block does its work at the moment it runs:

- An input block ([IREF](help:blocks/IO.IREF)) reads the physical input when it runs.
- A logic block computes its outputs from the values on its input pins.
- An output block ([OREF](help:blocks/IO.OREF)) switches the physical output as soon as it runs.

When the order follows the drawing from left to right (inputs on the left, outputs on the right), every scan reads the inputs first, then computes, then writes the outputs, as in the picture above. **Project > Sort Execution Order** numbers the blocks this way automatically.

## Threads (`T:`)

Not everything needs to run equally often. Every block belongs to a **thread**, shown as `T:` on the block. Each thread repeats its scan at its own period:

| Thread | Runs every | Typical use |
|---|---|---|
| `T:4` | 5 ms | fast inputs, short pulses |
| `T:3` | 20 ms | control loops, debouncing |
| `T:2` | 100 ms | normal logic (the default for new blocks) |
| `T:1` | 1 s | slow tasks: temperatures, statistics |
| `T:5` | every 5 ms, after all other threads | work that may wait for the rest |

A block belongs in the slowest thread that is still fast enough. The **Compile** report (`F7`) shows how much time each thread uses.

## Why the order (`O:`) matters

If block `B` uses an output of block `A`, then `A` must run first (lower `O:` than `B`). Otherwise `B` still sees the value `A` computed in the **previous** scan, one scan late. Within one thread, **Sort Execution Order** takes care of this. Between two threads, a value is passed on the next time the reading thread runs.

Details: [Execution Order](help:concepts/execution-order).
