---
title: SystemCmd (System Lifecycle Command)
tags: [system, fault, stop, estop, reboot, dfu]
level: reference
see: [blocks/Main.System.ScanInfo, blocks/Main.System.SetInfo]
---

`Main.System.SystemCmd` executes a system lifecycle command on a **rising edge (`0 -> 1`)** of `Trg`. The command is selected in Block Properties (`Cmd` displays the selected command on the block):

- `FAULT`: Transitions the VM to `FAULT` (with optional `Arg` fault code); forces safe outputs when **Force Outputs to Safe State on STOP / Fault** is enabled in Unit Config.
- `STOP` / `PAUSE`: Stops or pauses the VM cleanly (forces safe outputs if **Force Outputs to Safe State on STOP / Fault** is enabled).
- `ESTOP`: Triggers a software E-Stop (latches only when E-Stop supervision and **Require Manual Reset** are enabled; otherwise supervision clears it on the next 5 ms check).
- `CLEAR_RETENTIVE` / `FLUSH_RETENTIVE`: Clears or immediately commits retentive EEPROM slots.
- `REBOOT`: Applies safe outputs and resets the MCU.
- `ENTER_DFU`: Applies safe outputs and jumps to the USB DFU bootloader.

{{auto:image}}

{{auto:pins}}

{{auto:facts}}
