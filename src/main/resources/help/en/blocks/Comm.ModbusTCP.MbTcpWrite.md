---
title: MbTcpWrite (Modbus TCP Write, not available yet)
tags: [modbus, tcp, ethernet, communication, write, planned]
level: reference
see: [blocks/Comm.ModbusTCP.MbTcpRead, blocks/Comm.ModbusRTU.MbRtuWrite, getting-started/rs485-and-modbus]
---

`Comm.ModbusTCP.MbTcpWrite` is planned to write one coil or holding register on a Modbus TCP server over Ethernet, the network counterpart of [MbRtuWrite](help:blocks/Comm.ModbusRTU.MbRtuWrite).

**This block is not available yet.** The PLC firmware has no Modbus TCP client. The library shows the block greyed out with the tooltip "Not implemented yet", and it cannot be dragged onto a page. If an older project contains it, the compiler skips it: the PLC does not run it and nothing is written.

{{auto:image}}

## Alternatives

- Modbus devices on RS-485 are written by [MbRtuWrite](help:blocks/Comm.ModbusRTU.MbRtuWrite) with **RS-485 Mode** set to **Modbus RTU Master** (more in [RS-485 & Modbus RTU](help:getting-started/rs485-and-modbus)).
- For devices with an HTTP/JSON interface, [RestPost](help:blocks/Comm.REST.RestPost) sends a number over Ethernet.

{{auto:pins}}

{{auto:facts}}
