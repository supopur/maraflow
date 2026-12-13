---
title: Editing Many Blocks
tags: [batch, edit, selection, thread, order, rename, pins, constants]
level: reference
see: [editor/fbd-canvas, concepts/execution-order, editor/scope, editor/shortcuts]
---

# Editing Many Blocks

## Canvas Menu

The context menu opens with a right-click on the canvas or a selected block. With more than one block selected, the menu acts on the whole selection.

**Edit Selected** contains:

- **Blocks...** and **Pins...** open the edit table.
- **Thread** moves the selection to another PLC thread. Each entry shows how many selected blocks already run in it.
- **Header Color** sets the header color.
- **Renumber Order...** assigns execution order with a start and step, sorted top to bottom, bottom to top, left to right, right to left, or by current order.
- **Add Outputs to Scope** and **Remove from Scope**.

## Edit Table

`Ctrl+E` opens the table for the current selection. **Show** switches between the selected blocks and all blocks on the page. The **Block types** list filters rows by type; **Filter** matches text in any column.

Changes are staged. Modified cells are bold on a yellow background, invalid names are red. **Apply** writes all changes as one undo step, **OK** applies and closes, **Revert** drops staged changes.

### Blocks

Name, Thread, Order, Color, Description, and one column for every parameter of the listed block types. Parameter cells offer every value that parameter already has in the project. Changing InputCount, OutputCount, DataType, Channel and similar parameters rebuilds the pins the same way as the properties dialog; wires to removed pins are deleted.

### Pins

Every pin of the listed blocks with its connection. Constants are editable on open inputs, Negated on BOOL pins, and Scope adds or removes the pin from the Scope. Rows can be filtered by direction and by connected or open pins.

## Editing Several Rows

- With several rows selected, editing one cell writes the value to the same column of every selected row.
- Editing the name of several rows renames them in table order. `#` in the name is replaced by 1, 2, 3; without `#` the number is appended. `Motor#_Run` gives `Motor1_Run`, `Motor2_Run`.
- The right-click menu on rows offers Thread, Color, **Renumber Order...** and **Rename with Pattern...**.
- `Ctrl+C` copies the selected cells as tab-separated text. `Ctrl+V` pastes it at the selected cell. One copied value fills the whole selection, one copied row fills every selected row. **Copy Table** copies the visible table with headers.
- `Delete` reverts the selected cells.
- **Select on Canvas** selects the blocks of the selected rows.
