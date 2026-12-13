---
title: FBD Canvas and Wiring
tags: [fbd, canvas, grid, wire, bus, hidden, constants]
level: reference
see: [concepts/data-types, editor/pages-and-macros, editor/shortcuts]
---

# FBD Canvas and Wiring

The FBD canvas uses a strict integer grid. Every block, pin, and orthogonal wire segment snaps to grid cells.

## Placing and Editing Blocks

- **Adding a block**: a leaf entry dragged from the left Library tree and dropped onto the canvas becomes a block.
- **Editing properties**: double-clicking a block opens its Name, Thread ID, Order, Header Color, Description, and hardware channels for editing.
- **Compile-time constant `(=x)`**: unconnected input pins show a white constant box. Double-clicking the input pin edits the constant inline.
- **Moving a selection**: wires between selected blocks keep their route and move with them.
- **Overlapping items**: a click picks what is drawn on top. An unfilled shape is picked on its outline only, so a click inside a frame reaches the blocks or starts a marquee. `Alt+Click` selects the next item below, and the right-click menu lists every item under the cursor in **Select Underlying**.

## Wires, Buses, and Hidden Flags

- **Creating a wire**: a drag from an output pin to an input pin creates a wire.
- **Editing a route**: waypoints are added from the wire's right-click menu, and orthogonal segments can be dragged directly.
- **Bus bundle**: multiple wires between the same pair of blocks can be bundled into a single thick navy bus with 45-degree taps.
- **Hiding a connection**: **Hide Connection** in the wire's right-click menu replaces the line with two small flags showing its net name.

## Visual Buttons and Pin Drivers

Every **block input pin** can be driven by at most one source (the **1-Driver Mutex** rule):
1. A **Wire** from another block
2. A **Visual Button** (shows a single-ended KiCad flag `< ButtonLabel |` on the pin)
3. A writable **Modbus Slave** address (`< MCO0 |` or `< MHR1 |`)

- **Way 1 (Direct Pin Control):** A Visual Button is bound directly to a free `BOOL` input pin. `Maraview` can also press that Visual Button remotely in sync with the canvas.
- **Way 2 (Shared `BoolVar` / `xVar`):** A Visual Button is bound to a `BoolVar` (`BoolVar1.Y`), and `BoolVar1` is wired into the logic. Both the Visual Button and `Maraview` share that variable without touching block input pins directly.
