---
title: MbTcpRead (Modbus TCP Read, not available yet)
tags: [modbus, tcp, ethernet, communication, read, planned]
level: reference
see: [blocks/Comm.ModbusTCP.MbTcpWrite, blocks/Comm.ModbusRTU.MbRtuRead, getting-started/rs485-and-modbus]
---

`Comm.ModbusTCP.MbTcpRead` is planned to read one coil, discrete input, holding register or input register from a Modbus TCP server over Ethernet, the network counterpart of [MbRtuRead](help:blocks/Comm.ModbusRTU.MbRtuRead).

**This block is not available yet.** The PLC firmware has no Modbus TCP client. The library shows the block greyed out with the tooltip "Not implemented yet", and it cannot be dragged onto a page. If an older project contains it, the compiler skips it: the PLC does not run it and its outputs are never updated.

{{auto:image}}

## Alternatives

- Modbus devices on RS-485 are read by [MbRtuRead](help:blocks/Comm.ModbusRTU.MbRtuRead) with **RS-485 Mode** set to **Modbus RTU Master** (more in [RS-485 & Modbus RTU](help:getting-started/rs485-and-modbus)).
- For devices with an HTTP/JSON interface, [RestGet](help:blocks/Comm.REST.RestGet) reads a number over Ethernet.
- A Modbus master (SCADA, HMI) reads values from the PLC through the Modbus RTU Slave map in Unit Config.

{{auto:pins}}

{{auto:facts}}
