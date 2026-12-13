---
title: Problems
tags: [problems, errors, warnings, diagnostics, pins, i2c, conflict]
level: reference
see: [editor/fbd-canvas, editor/batch-edit, editor/shortcuts]
---

# Problems

MaraFlow checks the project during editing. The toolbar shows the error and warning counts on the right; clicking them, or **Window > Problems**, opens the list.

Double-clicking a row or pressing `Enter` jumps to the block, ladder element or ST line. A row that names several blocks lists each of them in its right-click menu. Blocks with a problem carry a badge on their top right corner; hovering over it shows the message.

Compiling with `F7` adds the same findings to the compile log.

## What Is Checked

| Category | Severity | Finding |
|---|---|---|
| Parameters | Error | A value is out of range or not one of the allowed options |
| Pins | Error | Two blocks or a ladder coil claim one board pin and at least one of them drives it |
| Names | Error | Two blocks on a page share a name |
| Wiring | Error | A wire ends on a pin the block no longer has |
| Structured Text | Error | A syntax or type error in an ST page |
| Hardware | Error | More PID controllers, stepper axes, encoders or moving averages than the PLC runs |
| Hardware | Warning | A second CH455G display driver or a second E-Stop block |
| Hardware | Warning | An encoder set to hardware counting on inputs other than 4 and 5 or 9 and 10 |
| I2C | Error | Different sensors at the same I2C address |
| I2C | Warning | The same sensor read by two blocks, or raw I2C access to a sensor's address |
| 1-Wire | Warning | Two blocks read the same DS18B20 |
| Interrupts | Error | Two inputs that share one interrupt line on the chip, or one input captured with different settings |
| Interrupts | Warning | Two interrupt blocks capture one input and share its latch |
| Registers | Warning | Several blocks write the same register |
| Modbus | Warning | Several blocks write the same register of the same slave |
| Ladder | Warning | Several normal coils write the same operand |

Several DS18B20 sensors may share one 1-Wire pin; that is a bus, not a conflict.
