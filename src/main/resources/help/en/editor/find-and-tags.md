---
title: Find, Cross Reference and Tags
tags: [find, replace, search, cross reference, usages, tags, rename]
level: reference
see: [editor/problems, editor/shortcuts, editor/batch-edit]
---

# Find, Cross Reference and Tags

## Find in Project

**Edit > Find in Project** searches every page at once: block names, descriptions, parameter values, constants on unconnected inputs, net names, texts on the canvas, ladder operands and comments, ST code, tag descriptions, scope channels and the Modbus map.

The checkboxes below the fields limit the search to names, operands, comments and text, or ST code. **Current Page** keeps it to the page you are on. With **Regex** the replacement can use groups such as `$1`.

**Replace** changes the selected rows, **Replace All** every row. Grey rows are read-only here: block and tag names change through rename, and parameters that rebuild a block's pins change in its properties. A replace is one undo step, even when it touches several pages.

Double-click a row or press `Enter` to jump to it.

## Cross Reference

**Project > Cross Reference** lists every tag, register, memory bit, board pin and block with the places that read, write or declare it. A ladder coil, an ST assignment, an output block and a WriteReg block write; contacts, ST expressions, input blocks and wires read. Scope channels show as Monitor, Modbus writes as External.

A board pin collects all its names, so `DO4` and `PWM4` meet under `DIO4`.

**Rename** changes a tag or a register in every operand and in ST code, leaving comments and strings alone.

Right-click a block and choose **Find Usages** to open the list on that block.

## Tags

**Project > Tags** edits the tag table: name, type and description, with the number of reads and writes. Renaming a tag in the table renames every use. Unused tags are grey.
