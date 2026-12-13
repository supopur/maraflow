---
title: Modbus RTU Write (MbRtuWrite)
tags: [modbus, rtu, rs485, communication, write]
level: intermediate
see: [getting-started/rs485-and-modbus, blocks/Comm.ModbusRTU.MbRtuRead]
---

# MbRtuWrite

Writes a single `MCO` (Modbus Coil, FC `05`) or `MHR` (Modbus Holding Register, FC `06`) to a Modbus RTU slave over RS-485 (`USART3`).

> **Prerequisite:** **RS-485 Mode** in **Unit Config** is set to **Modbus RTU Master**.

## Pins

| Pin | Direction | Type | Description |
| --- | --- | --- | --- |
| `En` | Input | `BOOL` | Triggers write when `1` (an `R_TRIG` in front writes once on an event) |
| `Val` | Input | `INT` | Value to write (`0`/`!=0` for Coils, 16-bit integer for Holding Registers) |
| `Ok` | Output | `BOOL` | `1` when the slave acknowledged the write |
| `Err` | Output | `INT` | `0` on OK; Modbus exception code (`1..4`) or `-1` timeout, `-2` wrong RS-485 mode, `-3` CRC error |

## Example

Switching a pump at the far end of the site through a Modbus relay module. The local switch on `DI2` is written to the module's coil once a second, so the relay follows the switch and is set again after a module restart. `DO3` shows that the module acknowledges the writes.

```fbd
block p   Main.Timers.PulseGen      at 5,1  name=WriteTimer { THi=200 TLo=800 }
block sw  IO.IREF                   at 16,4 channel=DI2 name=PumpSwitch
block wr  Comm.ModbusRTU.MbRtuWrite at 25,1 name=RemotePump
block ok  IO.OREF                   at 42,3 channel=DO3 name=LinkOk
wire p.Q   -> wr.En
wire sw.Y  -> wr.Val
wire wr.Ok -> ok.X
live p.Q=1 sw.Y=1 wr.Ok=1 wr.Err=0
caption "Slave ID = 3, Register Type = MCO, Register Address = 0. DI2 is on, so coil 0 is written as 1 and the slave acknowledges: Ok=1, Err=0."
```
