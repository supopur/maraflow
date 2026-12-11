---
title: MQTT Publisher
tags: [mqtt, broker, telemetry, iot, ethernet, unit-config]
level: intermediate
see: [getting-started/unit-config, getting-started/rs485-and-modbus, getting-started/upload]
---

# MQTT Publisher

The **Duino - S** can publish PLC values to an MQTT broker, such as Mosquitto, EMQX or the Home Assistant add-on. Node-RED, Grafana or a SCADA system can then read them from the broker. Nothing has to change in the program: you choose the values in **Unit Config -> MQTT Publisher**.

The unit must be in **Ethernet** mode. The publisher uses MQTT 3.1.1 over plain TCP (port `1883`) with QoS 0, so use it on a trusted network. To reach a cloud broker over TLS, bridge through a local broker.

## Topics and payloads

Each value goes to its own topic:

`<base topic>/<unit name>/<topic name>`

For example, base topic `plc`, unit name `boiler` and topic name `temp` give `plc/boiler/temp`. When a row has no topic name, the PLC uses the target kind and index, e.g. `di3`, `f12`.

Payloads are plain text:

- booleans (DI, DO, BOOL slots): `0` or `1`
- integers (AI raw counts, AO, INT slots): decimal, e.g. `2048`
- floats (FLOAT slots): fixed decimals chosen per row, e.g. `23.46`

The PLC also keeps a retained `<base topic>/<unit name>/status` topic. It reads `online` while the PLC is connected. The broker sets it to `offline` (the Last Will) if the PLC disappears.

## Connection settings

| Field | Meaning |
| --- | --- |
| Broker Host / Port | Host name or IPv4 address of the broker, default port `1883`. |
| Username / Password | Leave empty for brokers without authentication. The password is stored only in the unit, never in the project file, and is never read back. Leave the field blank to keep the stored password. |
| Client ID | Leave empty to use `<unit name>-<last 3 MAC bytes>`, which keeps two units with the same name apart. |
| Base Topic | First part of every topic, default `plc`. |
| Keep-Alive | Seconds between MQTT pings while idle, default `60`. |

## When values are sent

**Publish Trigger** selects one of:

- **Interval:** every mapped value, every **Interval (ms)**.
- **On change:** a value is sent when it changes by at least its **Deadband** (`0` = any change). Booleans are sent on every change. **Min. Gap (ms)** limits how often a single row can be sent, so a flickering input cannot flood the broker.
- **Interval + on change:** both of the above.

After every (re)connect and after every change to the map, all values are sent once. Tick **Retain** on a row so a dashboard that subscribes later still gets the last value straight away.

## Publish map

Add up to 32 rows. **PLC Target** accepts the same references as the Modbus Slave Map: `DI3`, `DO5`, `AI0`, `AO1`, VM slots `BOOL:N` / `INT:N` / `FLOAT:N`, registers, and block pins such as `Tmr1.ET`. Block pins are resolved to VM slots of the current program, so the map is sent again with every program upload.

The **Full Topic** column shows the topic exactly as the PLC will build it.

## Checking the connection

Open **Unit Config** while connected to the unit. The MQTT Publisher tab shows the live status (connected, retrying with the reason, messages sent). Use **Refresh** to update it. To see the messages from a PC:

```
mosquitto_sub -h <broker> -t 'plc/#' -v
```
