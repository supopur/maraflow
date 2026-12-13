---
title: Keyboard Shortcuts and Navigation
tags: [shortcuts, keys, keymap, f1, f7, trackpad, pinch, zoom, pan, selection, settings]
level: reference
see: [editor/fbd-canvas, ld/basics]
---

# Keyboard Shortcuts and Navigation

Every shortcut below is a default. **Settings > Keymap** lists all commands. There a shortcut can be changed or removed, a command can get more than one, a command can be found by pressing its key, and the whole keymap can be imported or exported. A key in an editor's own list wins over the same key in the global list while that editor has focus.

On macOS `Cmd` stands for `⌘` and `Option` for `⌥`. On Windows and Linux `Cmd` means `Ctrl` and `Option` means `Alt`.

## Files and Editing

| Shortcut | Action |
|---|---|
| `Cmd+N` | New project |
| `Cmd+O` | Open project |
| `Cmd+S` | Save |
| `Cmd+Shift+S` | Save As |
| `Cmd+Z` | Undo |
| `Cmd+Shift+Z`, `Cmd+Y` | Redo |
| `Cmd+X`, `Cmd+C`, `Cmd+V` | Cut, copy, paste |
| `Cmd+D` | Duplicate |
| `Backspace`, `Delete` | Delete the selection |
| `Cmd+A` | Select all |
| `Cmd+E` | Edit the selected blocks in a table |
| `Cmd+F` | Find in the active editor |
| `Cmd+Option+F` | Find in project |
| `Cmd+Option+R` | Replace in project |

The number of undo steps is set in **Settings > General**.

## View, Project and Simulation

| Shortcut | Action |
|---|---|
| `Cmd+=`, `Cmd+-` | Zoom in, zoom out |
| `Cmd+0` | Actual size |
| `Cmd+1` | Fit to window |
| `Cmd+'` | Show or hide the grid |
| `F7`, `Cmd+B` | Compile |
| `Cmd+Shift+X` | Cross reference |
| `Cmd+Shift+T` | Tags |
| `F5`, `Cmd+R` | Start the simulation |
| `F6` | Pause the simulation |
| `Shift+F5`, `Cmd+.` | Stop the simulation |
| `Cmd+U` | Upload to the PLC |
| `Cmd+Shift+U` | Upload and watch |
| `Cmd+T` | Watch the PLC |
| `Cmd+,` | Settings |
| `F1` | Help for the selected block, tree item or ST keyword |

## Mouse and Trackpad

| Gesture | Action |
|---|---|
| Two-finger scroll, mouse wheel | Scroll the diagram, sideways with `Shift` |
| Pinch | Zoom |
| `Cmd` with scroll | Zoom |
| `Space` and drag | Pan |
| Middle button drag | Pan |
| Click | Select one item |
| `Shift`-click | Add to the selection |
| `Cmd`-click | Add or remove one item |
| Drag on empty space | Select with a rectangle; with `Shift` or `Cmd` it adds to the selection |
| `Option` while dropping | Copy instead of move |
| `Option`-click | Select the next item below where items overlap |
| Right-click, `Control`-click on macOS | Context menu |

Zoom follows the pointer. **Settings > Mouse and Trackpad** sets whether the wheel scrolls or zooms, the zoom and scroll speed, and which pan gestures are on.

## FBD Editor

| Shortcut | Action |
|---|---|
| Arrow keys | Move the selection one grid step |
| `Esc` | Clear the selection |

## Ladder Editor

| Shortcut | Action |
|---|---|
| `1` | Normally open contact |
| `2` | Normally closed contact |
| `3` | Coil |
| `4` | Timer or counter box |
| `5` | Open a branch around the selection |
| `Cmd+Enter` | Insert a network below |
| `Enter`, `F2` | Edit the operand |
| `Left`, `Right` | Previous or next element |
| `Up`, `Down` | Previous or next network |
| `Option+Up`, `Option+Down` | Move the network up or down |
| `Esc` | Clear the selection |

## ST Editor

| Shortcut | Action |
|---|---|
| `Option+Space`, `Control+Space` | Show suggestions |
| `Cmd+Option+F` on macOS, `Ctrl+H` elsewhere | Replace |
| `Cmd+Shift+F` | Format the code |
| `Cmd+/` | Comment or uncomment the selected lines |
| `Tab`, `Shift+Tab` | Indent or outdent the selected lines |
| `F12` | Go to the declaration |

Font size and indent width are set in **Settings > ST Editor**.
