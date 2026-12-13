---
title: Modbus RTU Read (MbRtuRead)
tags: [modbus, rtu, rs485, communication, read]
level: intermediate
see: [getting-started/rs485-and-modbus, blocks/Comm.ModbusRTU.MbRtuWrite]
---

# MbRtuRead

Reads a single `MCO` (Modbus Coil), `MDI` (Discrete Input), `MHR` (Holding Register), or `MIR` (Input Register) from a Modbus RTU slave over RS-485 (`USART3`).

> **Prerequisite:** **RS-485 Mode** in **Unit Config** is set to **Modbus RTU Master**.

## Pins

| Pin | Direction | Type | Description |
| --- | --- | --- | --- |
| `En` | Input | `BOOL` | Executes transaction while `1` (an `R_TRIG` or `PulseGen` in front gives periodic polling) |
| `Val` | Output | `INT` | Register value (signed 16-bit for `3x`/`4x`, or `0`/`1` for `0x`/`1x`) |
| `Ok` | Output | `BOOL` | `1` when the last transaction succeeded |
| `Err` | Output | `INT` | `0` on OK; Modbus exception code (`1..4`) or `-1` timeout, `-2` wrong RS-485 mode, `-3` CRC error |

## Example

Filling a remote tank from the level reading of a Modbus level transmitter. PollTimer reads the level once a second; the pump on `DO2` starts below 120 cm and stops at 180 cm.

```fbd
block p   Main.Timers.PulseGen        at 5,1  name=PollTimer { THi=200 TLo=800 }
block rd  Comm.ModbusRTU.MbRtuRead    at 17,1 name=TankLevel
block hy  Main.Comparators.Hysteresis at 34,0 name=FillPump neg=Y { Lo=120 Hi=180 }
block pmp IO.OREF                     at 50,2 channel=DO2 name=Pump
wire p.Q   -> rd.En
wire rd.Val -> hy.In
wire hy.Y  -> pmp.X
live p.Q=1 rd.Val=112 rd.Ok=1 rd.Err=0 hy.Y=1
caption "Slave ID = 2, Register Type = MHR, Register Address = 100 (level in cm). The level is 112 cm, below 120 cm, so the pump runs until it reaches 180 cm."
```
