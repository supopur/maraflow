---
title: Unit Config
tags: [unit-config, station-id, ethernet, dhcp, static-ip, dns, timezone, dst, rs485, password, pin, boot, estop]
level: beginner
see: [getting-started/upload, getting-started/rs485-and-modbus, getting-started/mqtt, blocks/Main.Safety.EStop]
---

# Unit Config

**Unit Config** holds the settings that live in the PLC itself: its name, network address, RS-485 port, status outputs, start-up behaviour and password. The PLC keeps them after a power cycle.

## Opening, changing, writing

1. **Communication > Unit Config...** or the gear button on the toolbar (**Unit Config**) opens the window.
2. MaraFlow connects to the PLC with the Communication Settings (described in [Compiling and Uploading](help:getting-started/upload)) and reads its current settings. The window opens only when the connection works, and its title is **Unit Config (Connected)**.
3. After the changes, **Write to Unit** sends them, and the PLC saves the settings at once. **Cancel** closes the window without changes.

MaraFlow also stores the settings in the project file, except the passwords.

A change of the IP address, the port, the baud rate or the station ID used for the connection has to be made in **Communication > Communication Settings...** as well, or the next connection fails.

## Tabs

| Tab | Content |
| --- | --- |
| **Unit Config** | The settings described below. |
| **Modbus Slave Map** | Values the PLC offers as a Modbus RTU slave. Details: [Modbus Slave Map](help:getting-started/rs485-and-modbus#modbus-slave-map). |
| **MQTT Publisher** | Values the PLC sends to an MQTT broker. Details: [MQTT Publisher](help:getting-started/mqtt). |
| **E-Stop** | E-Stop inputs and reaction. Shown when a project is open. These settings are part of the program, so they take effect after the next upload. |
| **Diagnostics & Actions** | Model, firmware version, program state, scan count, last fault and PLC clock, with the buttons **Refresh**, **Stop VM**, **Clear Fault**, **Reset E-Stop** and **Sync RTC Now**. |

## Hardware & Identity

- **Unit Name:** up to 15 characters. A new PLC is called `duinos`. Every PLC on one network needs its own name. The PLC also uses the name on the network: in lower case, with spaces and `_` changed to `-` and other characters (such as accented letters) left out. The name `Linka 2` gives `linka-2.local`. The name is also part of the MQTT topics.
- **Station ID:** `1` to `247`, default `1`. The address of the PLC on the RS-485 bus: MaraFlow uses it in `MaraProt v1` mode, a Modbus master in `Modbus RTU Slave` mode. Over USB and Ethernet it does not matter.

## Network / IP Configuration

These settings are used in Ethernet mode.

- **IP Mode:** `Static IP` or `DHCP`. A new PLC uses `Static IP` with **Static IPv4** `192.168.1.77`, **Subnet Mask** `255.255.255.0` and **Gateway** `192.168.1.1`. With `DHCP` the network assigns the address, and the PLC is reached by its name, such as `duinos.local`.
- **DNS Server:** optional IPv4 address for name resolution (such as MQTT broker host names or NTP servers). Leaving the field empty sets automatic DNS (`0.0.0.0`), which uses DHCP-supplied servers in `DHCP` mode or the gateway and `1.1.1.1` in `Static IP` mode. Available on firmware with extended unit configuration support.
- **MaraProt TCP Port:** the port MaraFlow connects to, default `5020`.
- **Enable NTP Clock Sync** and **NTP Server:** the PLC sets its clock from a time server. Off by default. The default server `pool.ntp.org` is on the internet, so the PLC needs a correct gateway, DNS and internet access.
- **Time Zone (UTC)** and **Daylight Saving:** standard time offset from UTC (`-12:00` to `+14:00` in 15-minute steps, default `+01:00`) and daylight saving rule (`None` or `EU`). These settings affect the [WeeklySchedule](help:blocks/Main.Timers.WeeklySchedule) block; the hardware RTC itself always stays in UTC. Available on firmware with extended unit configuration support.

## RS-485 / Serial Bus Configuration

- **RS-485 Mode:** `MaraProt v1` (default, MaraFlow connects over RS-485), `Modbus RTU Master` or `Modbus RTU Slave`. Details: [RS-485 & Modbus RTU](help:getting-started/rs485-and-modbus).
- **RS-485 Baud Rate:** `9600` to `921600`, default `115200`. The format is always 8 data bits, no parity, 1 stop bit (8N1).

## Status Outputs, Boot & Security

- **RUN Output**, **FAULT Output**, **E-STOP Output:** a digital output that the PLC switches on while the program runs, after a fault, or while the E-Stop is active. Default `None`.
- **Power-On Boot Mode:** `Auto-Run` (default) starts the program after power-on. `Boot to STOP` keeps it stopped until the next upload.
- **Access Password:** the admin password of the PLC, up to 32 UTF-8 bytes on current firmware (up to 10 UTF-8 bytes on older firmware). A new PLC has the password `admin`. Leaving the field blank keeps the current password; **Clear password** removes it (allowed only over USB).
- **Web HMI Operator PIN:** optional credential up to 16 UTF-8 bytes used by the Web HMI to authorize slot writes (`X-Hmi-Pin`) without granting admin rights. Leaving the field blank keeps the current PIN; **Clear PIN** removes it. When no operator PIN is set, the Web HMI accepts the admin password for slot writes. Available on firmware with extended unit configuration support.
- **Force Outputs to Safe State on STOP / Fault:** on by default. When the program stops, the PLC switches off the digital outputs and sets the analog outputs to `0`. The RUN, FAULT and E-STOP outputs keep working.

> **Password handling.** MaraFlow cannot read the password or operator PIN back from the PLC. Leaving **Access Password** blank preserves the stored password during **Write to Unit**. When the password is changed or cleared, the PLC logs out other sessions while keeping the active configuration session open, and MaraFlow updates its stored password for the active connection profile automatically.
