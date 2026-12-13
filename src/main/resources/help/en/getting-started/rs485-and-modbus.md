---
title: RS-485 & Modbus RTU
tags: [rs485, modbus, rtu, serial, wiring, slave, master, unit-config]
level: intermediate
see: [getting-started/unit-config, getting-started/upload, blocks/Comm.ModbusRTU.MbRtuRead, blocks/Comm.ModbusRTU.MbRtuWrite, editor/fbd-canvas]
---

# RS-485 & Modbus RTU

The **Duino - S** has one RS-485 port. RS-485 is a two-wire bus that connects several devices over long cables. The port has one job at a time, set by **RS-485 Mode** in [Unit Config](help:getting-started/unit-config):

| RS-485 Mode | What the port does |
| --- | --- |
| `MaraProt v1` (default) | MaraFlow connects over RS-485 to upload, watch and change Unit Config. Several PLCs can share the bus, each with its own **Station ID**. |
| `Modbus RTU Master` | The PLC reads and writes values in other devices, such as drives, meters or remote I/O. The blocks [MbRtuRead](help:blocks/Comm.ModbusRTU.MbRtuRead) and [MbRtuWrite](help:blocks/Comm.ModbusRTU.MbRtuWrite) do the transfers. |
| `Modbus RTU Slave` | Another device (a SCADA system, an HMI panel or another PLC) reads and writes values in the PLC. The values are chosen in the [Modbus Slave Map](#modbus-slave-map). |

USB and Ethernet keep working in every mode. When the port runs Modbus, MaraFlow connects over USB or Ethernet. MaraFlow and Modbus cannot share one bus, because their messages would collide.

**RS-485 Baud Rate** (`9600` to `921600`, default `115200`) must be the same on every device of the bus. The PLC always uses 8 data bits, no parity, 1 stop bit (8N1), so the other devices need 8N1 too.

## Wiring

```diagram
layout bus
node PLC "Duino - S" sub="Modbus RTU Master" color=blue
node VFD "Drive" sub="Slave ID 2" color=orange
node IO "Remote I/O" sub="Slave ID 3" color=orange
node MTR "Energy meter" sub="Slave ID 4" color=orange
caption "One Modbus RTU bus: the PLC is the master and every slave has its own ID. A 120 Ω resistor terminates each end of the cable."
```

- Every device is wired **A to A** and **B to B**. One cable runs from device to device, without a star or long branches.
- **GND** is connected between devices that do not share a power supply ground.
- A **120 Ω** resistor goes between A and B at the two ends of the cable, not on the devices in between.
- If no device answers, the A and B wires are the first suspect: some manufacturers label them the other way round.

The PLC switches the port between sending and receiving by itself.

## Connecting MaraFlow over RS-485

With **RS-485 Mode** `MaraProt v1`, a USB to RS-485 adapter connects the computer to the bus. The connection is set in **Communication > Communication Settings...**, tab **RS485 (Serial)**:

- **RS485 Port:** the port of the adapter.
- **Baud Rate:** the PLC's **RS-485 Baud Rate**.
- **Framing / Parity:** `None (8N1)`.
- **Station Address:** the PLC's **Station ID** (default `1`). With several PLCs on the bus, this selects the one MaraFlow talks to.

## Reading a value from a slave

1. In **Unit Config**, **RS-485 Mode** is set to `Modbus RTU Master` and sent with **Write to Unit**.
2. An **MbRtuRead** block is placed on the page. A double-click opens its properties with **Slave ID**, **Register Type** and **Register Address**. The address is counted from `0`: holding register `40101` from a device manual is entered as `100`.
3. A signal drives `En`. While `En` is `1`, the PLC reads the value again and again. `Val` holds the last value read, `Ok` is `1` when the last read succeeded, and `Err` gives the reason when it failed. While `En` is `0`, `Ok` is `0`.

```fbd
block poll Main.Timers.PulseGen     at 4,1  name=PollTimer { THi=500 TLo=500 }
block rd   Comm.ModbusRTU.MbRtuRead at 18,1 name=ReadSlave2
block lamp IO.OREF                  at 33,4 channel=DO2
wire poll.Q -> rd.En
wire rd.Ok  -> lamp.X
caption "PulseGen enables the read of slave 2 for 500 ms every second. DO2 follows Ok, so the lamp blinks while the slave answers and stays dark when it does not."
```

Writing a value works the same way with [MbRtuWrite](help:blocks/Comm.ModbusRTU.MbRtuWrite).

## Modbus Slave Map

With **RS-485 Mode** `Modbus RTU Slave`, the PLC answers a Modbus master at its **Station ID**. It supports the function codes `01`, `02`, `03`, `04`, `05`, `06`, `15` and `16`.

The values are chosen in **Unit Config > Modbus Slave Map**. **+ Add Mapping** adds one row per value, up to 64. Each row has:

- **Modbus Table:** one of the four tables below.
- **Address (0..65535):** the address the master asks for.
- **PLC Target:** an input or output (`DI3`, `DO5`, `AI0`, `AO1`), a marker `M0` to `M31`, a register `REG_0` to `REG_15`, a VM slot (`BOOL:N`, `INT:N`, `FLOAT:N`), or a block pin such as `Tmr1.ET`.
- **Read-Only:** when ticked, writes from the master are refused.

| Modbus Table | Holds | The master can |
| --- | --- | --- |
| `MCO - Modbus Coil` | one bit | read and write |
| `MDI - Modbus Discrete Input` | one bit | read |
| `MHR - Modbus Holding Register` | a 16-bit number | read and write |
| `MIR - Modbus Input Register` | a 16-bit number | read |

Registers hold whole numbers from `-32768` to `32767`. A `FLOAT` target loses its decimals: `23.7` is sent as `23`. To send one decimal place, the program multiplies the value by 10 and the result is mapped.

A master that asks for an address that is not in the map, or writes to a read-only one, gets the Modbus exception `02` (Illegal Data Address).

A writable entry (`MCO` or `MHR`) can drive a block input pin. That pin must then have no wire, and the canvas marks it with a flag showing the address. Details: [Visual Buttons and Pin Drivers](help:editor/fbd-canvas#visual-buttons-and-pin-drivers).

**Write to Unit** sends the map to the PLC. Block pins move to new memory places when the program changes, so MaraFlow also sends the map with every upload.

Maraview can import the MaraFlow project file and creates its Modbus tags from this map.
