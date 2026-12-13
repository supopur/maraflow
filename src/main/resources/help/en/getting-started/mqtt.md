---
title: MQTT Publisher
tags: [mqtt, broker, telemetry, iot, ethernet, unit-config]
level: intermediate
see: [getting-started/unit-config, getting-started/rs485-and-modbus, getting-started/upload]
---

# MQTT Publisher

The **Duino - S** can publish PLC values to an MQTT broker, such as Mosquitto, EMQX or the Home Assistant add-on. Node-RED, Grafana or a SCADA system can then read them from the broker. The program does not change: the values are chosen in **Unit Config > MQTT Publisher**.

- MQTT works only in **Ethernet** mode.
- The PLC only publishes. It does not take commands over MQTT.
- It uses MQTT 3.1.1 over plain TCP with QoS 0, without encryption, so it belongs on a trusted network. A cloud broker with TLS is reached by bridging through a local broker.

## Setting it up

1. **Communication > Unit Config...** opens the settings; MQTT has its own tab, **MQTT Publisher**.
2. **Enable MQTT Publisher** is ticked and at least **Broker Host** is filled in.
3. The values to publish go into the **Publish Map** (described below).
4. **Write to Unit** sends the settings to the PLC.

## Connection settings

| Field | Meaning |
| --- | --- |
| **Broker Host:** / **Port:** | Host name or IPv4 address of the broker. Default port `1883`. |
| **Username:** / **Password:** | Empty for brokers without authentication. The PLC stores the password; MaraFlow never reads it back and does not save it in the project file. A blank **Password** keeps the stored one, and **Clear stored password** removes it. |
| **Client ID:** | When empty, the PLC uses `<unit name>-<last 3 MAC bytes>`, which keeps two units with the same name apart. |
| **Base Topic:** | First part of every topic, default `plc`. |
| **Keep-Alive (s):** | Seconds between MQTT pings while nothing is sent, default `60`. |

## When values are sent

**Publish Trigger:** selects one of:

- `Interval`: every value in the map, every **Interval (ms):** (default `5000`).
- `On change`: a value is sent when it changes by at least its **Deadband** (`0`, shown as `any change`, sends every change). **Min. Gap (ms):** (default `200`) is the shortest time between two messages of one row, so a flickering input cannot flood the broker.
- `Interval + on change` (default): both of the above.

After every connect and after every change to the map, the PLC sends all values once. With **Retain** ticked on a row, a dashboard that subscribes later still gets the last value straight away.

## Publish map

**+ Add Value** adds one row per value, up to 32. The columns are:

- **PLC Target:** the same references as in the [Modbus Slave Map](help:getting-started/rs485-and-modbus#modbus-slave-map): `DI3`, `DO5`, `AI0`, `AO1`, VM slots `BOOL:N` / `INT:N` / `FLOAT:N`, markers, registers, and block pins such as `Tmr1.ET`.
- **Topic Name:** the last part of the topic, up to 22 characters.
- **Retain:** the broker keeps the last value.
- **Deadband:** described above.
- **Decimals:** number of decimal places for `FLOAT` values (`0` to `6`).
- **Full Topic:** the topic exactly as the PLC builds it.

Block pins are turned into VM slots of the current program, so MaraFlow sends the map again with every upload.

## Topics and payloads

Each value goes to its own topic:

`<base topic>/<unit name>/<topic name>`

For example, base topic `plc`, unit name `boiler` and topic name `temp` give `plc/boiler/temp`. A row without a topic name uses the kind and number of its target, such as `di3` or `f12`. Block pins should have a topic name: their slot number can change when the program changes.

Payloads are plain text:

- booleans (`DI`, `DO`, `BOOL` slots): `0` or `1`
- integers (`AI` raw counts, `AO`, `INT` slots): decimal, such as `2048`
- floats (`FLOAT` slots): with the decimals of the row, such as `23.46`

The PLC also keeps a retained topic `<base topic>/<unit name>/status`. It reads `online` while the PLC is connected. If the PLC disappears, the broker sets it to `offline` (the Last Will).

Analog inputs have a little noise. If the deadband of an `AI` row is smaller than the noise, the PLC sends the value all the time. A larger deadband, such as `30`, prevents that.

## Checking the connection

While MaraFlow is connected to the unit, the **MQTT Publisher** tab of **Unit Config** shows the **Unit status:** (for example connected, or retrying with the reason) and the number of messages sent since boot. **Refresh** updates it.

On a computer with the Mosquitto tools, the messages are shown by:

```
mosquitto_sub -h <broker> -t 'plc/#' -v
```
