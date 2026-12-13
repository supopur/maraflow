---
title: Glossary
tags: [glossary, terms, beginner]
level: beginner
see: [getting-started/scan-cycle, concepts/fbd-ld-st]
---

# Glossary

| Term | Meaning |
|---|---|
| **Scan Cycle** | One pass through all blocks of a thread, in their `O:` order. An `IREF` reads its input when it runs and an `OREF` sets its output at once. More in [How a PLC Program Runs](help:getting-started/scan-cycle). |
| **Thread (`T:`)** | How often a block runs: `T:4` every 5 ms, `T:3` 20 ms, `T:2` 100 ms (the default), `T:1` 1 s, `T:5` every 5 ms after all the other threads. |
| **Order (`O:`)** | The position of a block in its thread: `O:1` runs first. **Project > Sort Execution Order** sets it from the wiring. |
| **IREF / OREF** | Input and output reference blocks: they connect the program to a physical input (`DI2`, `AI0`, ...) or output (`DO3`, `AO0`, ...). The channel is shown on the block. |
| **Constant Box `(=x)`** | The fixed value of an input that has no wire. A double-click on the pin changes it. |
| **Live Value `(x)`** | The current value of an output, shown next to the pin during simulation or watch. |
| **Bus** | Several signals drawn as one thick line, with angled taps where single wires join it. |
| **Hidden Wire** | A wire drawn as two small flags with its net name instead of a long line. Created with **Hide Connection** in the context menu of a wire. |
| **Network** | One unit of a Ladder Diagram (LD): contacts, coils and boxes wired from the left power rail, with parallel branches. Also called a rung. |
| **Macro Page** | A page with `MacroIn` and `MacroOut` blocks that can be placed as one block on other pages. More in [Binary Adders](help:getting-started/binary-adder). |
