---
title: Ladder Diagram (LD) Basics
tags: [ld, ladder, network, rung, contact, coil, branch, timer, counter, box]
level: beginner
see: [concepts/fbd-ld-st, getting-started/scan-cycle, editor/find-and-tags]
---

# Ladder Diagram (LD) Basics

A Ladder Diagram page is a list of **networks** evaluated top to bottom on each scan. Power flows from the left rail through contacts, coils and boxes. Every network has its own thread and order, shown in its header.

## Elements

| Element | Symbol | Behavior |
|---|---|---|
| Normally Open contact | `-\| \|-` | Passes power when the operand is `1` |
| Normally Closed contact | `-\|/\|-` | Passes power when the operand is `0` |
| Rising or Falling Edge contact | `-\|P\|-` `-\|N\|-` | Passes power for one scan on a `0 -> 1` or `1 -> 0` change |
| Coil | `-( )-` | Writes the power state to the operand |
| Set and Reset coils | `-(S)-` `-(R)-` | Latch the operand to `1` or `0` while powered |
| Move | `MOVE` box | Copies `IN` to `OUT` while powered |
| Timer and counter boxes | `TON` `TOF` `TP` `TONR` `CTU` `CTD` `CTUD` | The power drives `IN`, `CU` or `CD`; `Q` passes the power on |

A coil passes the power on unchanged, so a coil can sit in the middle of a network with more elements after it.

## Editing a Network

- Click a wire to select an insertion spot, or click an element to insert after it.
- Insert from the favorites bar above the editor, with the number keys, or drag an element from the favorites bar or the library onto a wire. A blue marker shows where it lands.

| Key | Inserts |
|---|---|
| `1` | Normally Open contact |
| `2` | Normally Closed contact |
| `3` | Coil |
| `4` | TON timer box |
| `5` | Opens a branch |

Right-click a favorites button for its variants, such as edge contacts, set and reset coils, or the other timers and counters.

- A new contact or coil opens its operand field right away. Type the name and press `Enter`. The list below the field offers tags, board pins, memory bits, registers and box outputs that fit the element. `Tab` takes the first entry. A name the project does not know yet is created as a tag with the type the element needs.
- Double-click an operand or press `Enter` on a selected element to change it. Double-click a box name to rename the box; operands that read its outputs follow the new name.
- Drag an element to another wire to move it. Hold `Alt` while dropping to copy it.
- `Left` and `Right` step through elements and wires, `Up` and `Down` step through networks, `Delete` removes the selection.
- Double-click a network header to write its comment. Right-click a header for inserting, moving, duplicating and deleting networks and for the thread and order.

## Branches

Series elements implement **AND**, parallel branches implement **OR**. Select one element, or a run of elements with `Shift`-click, and press `5` to open a branch around them. The new empty branch below is selected, so the next element goes straight into it. Branches nest to any depth. An emptied branch disappears, and so does the group around a single remaining branch.

A classic motor seal-in latches `DO0` around the momentary start button `DI0` while the stop button `DI1` stays closed:

```ld
rung "Start and stop with seal-in"
  (no DI0 | no DO0) -> nc DI1 -> coil DO0
live DI0=1 DI1=0 DO0=1
caption "Power flows through DI0 or the holding contact DO0, then through DI1, to DO0."
```

Several outputs on parallel branches at the end of a network share the same power:

```ld
rung "Pump with indicator"
  no DI2 -> nc DI3 -> (coil DO1 | set M0)
caption "DO1 follows the network, M0 latches."
```

## Timers and Counters

Boxes get an instance name such as `T1` or `C1`, unique in the project. Their outputs are readable anywhere as `T1.Q`, `T1.ET` or `C1.CV`. Unused input pins show `...` and read `0`.

```ld
rung "Fan runs on 2 s after the motor"
  no DO0 -> box TON T1 PT=2000 -> coil DO2
rung "Count parts"
  pos DI4 -> box CTU C1 PV=10 -> coil M2
caption "PT is in milliseconds. C1.Q switches M2 after ten parts."
```

## Online View

While the simulation or a PLC watch runs, energized wires turn green and box pins show their values. Click a contact or a boolean operand to toggle it; click a numeric operand to type a new value.
