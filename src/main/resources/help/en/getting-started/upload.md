---
title: Compiling and Uploading to the PLC
tags: [compile, upload, watch, threads, usb, ethernet, rs485, password]
level: beginner
see: [getting-started/simulate, getting-started/unit-config, getting-started/rs485-and-modbus, reference/memory, reference/errors, editor/shortcuts]
---

# Compiling and Uploading to the PLC

MaraFlow translates the FBD, LD and ST pages of a project into a compact program and sends it to the PLC. The PLC keeps the program in its memory, so it is still there after a power cycle.

## Compile

The toolbar button **Compile**, **Project > Compile Program** or `F7` (`Cmd+B` works too) opens the **Compilation Results** window:

- **Program RAM Usage**, **Program Bytecode (Flash)** and **EEPROM Usage (32KiB)** show how much memory the program uses out of the maximum. Details: [Memory](help:reference/memory).
- **Thread 1 (1s)** to **Thread 4 (5ms) Exec Time** show the estimated time each thread needs per run, and **Total CPU Usage (Est.)** the estimated load.
- **Log:** lists warnings and errors. **Error Reference** opens the [list of error messages](help:reference/errors).

**Close and Upload** sends the program to the PLC. **Close, Upload, Watch** also starts Watch mode.

Compiling before an upload is not necessary: Upload compiles the program by itself.

## Threads

Every block, rung and ST page runs in one of five threads. The **Thread:** box on the toolbar sets the thread for new blocks (default `2 (100ms)`). A double-click on a block opens its properties, where the thread is changed.

| Thread | Runs |
| --- | --- |
| `1 (1s)` | every 1000 ms |
| `2 (100ms)` | every 100 ms |
| `3 (20ms)` | every 20 ms |
| `4 (5ms)` | every 5 ms |
| `5 (When Idle)` | every 5 ms, after the other threads |

Logic that must react quickly belongs in thread 4 or 3, slow tasks (temperatures, displays) in thread 1 or 2. A timer or pulse block can only change its output when its thread runs.

If the project has an E-Stop page and **Reaction Mode** in **Unit Config > E-Stop** is `2. Execute Dedicated E-Stop Page`, the PLC runs only that page while the E-Stop is active.

## Upload

1. The toolbar button **Upload Compiled Bytecode to PLC**, **Communication > Upload to PLC...** or `Cmd+U` starts the upload.
2. The first time, the **Communication Settings** window opens. The fields are filled in on the tab of the connection and confirmed with **OK**. The connection type and the values to enter (port, IP address, password) are described in the manual of the PLC. MaraFlow uses the tab that was open when **OK** was clicked and remembers it for the next uploads. **Communication > Communication Settings...** changes it later.
3. The **Uploading Program to PLC** window shows the progress. When it closes, the PLC runs the new program.

If MaraFlow cannot reach the PLC, it shows the error and asks **Open Communication Settings?** The usual causes are the mode of the PLC (USB or Ethernet), the port or IP address and the password.

When it connects, MaraFlow may also offer to set the PLC clock to the time of the computer, or to update the PLC firmware.

## Watch mode

Watch mode shows the live values of the PLC on the project pages, the same way as the [simulation](help:getting-started/simulate) does: thick wires for `1`, and the value next to each output pin.

- **Communication > Upload and Watch...** (`Cmd+Shift+U`) uploads the program and then starts Watch mode.
- The glasses button on the toolbar (**Watch PLC Live Variables & Block Outputs**), **Communication > Watch PLC** or `Cmd+T` starts Watch mode without an upload; the same command again leaves Watch mode.

Watch matches the values to the project that is open. If the PLC runs a different version of the program, an upload has to come first, or the values will be wrong.

In Watch mode, clicking a Visual Button or a Vars block such as `BoolVar` writes the new value into the PLC. Editing an FBD page leaves Watch mode.
