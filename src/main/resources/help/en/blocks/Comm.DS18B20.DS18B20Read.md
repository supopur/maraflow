---
title: DS18B20 (1-Wire Temperature Sensor)
tags: [ds18b20, 1-wire, onewire, temperature, sensor, communication]
level: intermediate
see: [blocks/Comm.I2C.TMP75, editor/problems, concepts/execution-order]
---

`Comm.DS18B20.DS18B20Read` reads the temperature of one DS18B20 digital sensor on a 1-Wire bus. `Tmp` is the temperature in °C, `Ok` is `1` while the last reading arrived with a valid checksum. Several sensors can share one data wire, so one pin can serve a whole set of measuring points (boiler, tank, flow, return).

{{auto:image}}

## Block Properties

| Property | Meaning |
|---|---|
| **1-Wire Pin** | Digital pin the data line is wired to, default `DIO13`. |
| **Sensor ROM** | Which sensor on the bus: `First Found`..`Fourth Found` (order of the bus scan), or the 64-bit ROM code of one sensor. **Scan** reads the codes from the connected PLC. |
| **Resolution** | `9..12` bits. The current firmware does not send this setting to the sensor: it measures with the resolution stored in the sensor (12 bits from the factory). |

A ROM code is safer than `First Found` as soon as there is more than one sensor. The scan order depends on the codes, not on the wiring, so after a restart or upload an added sensor can shift the `... Found` positions.

## How it reads

- The PLC scans the bus the first time the block runs after start-up or after a program upload. It scans again while a `... Found` position has no sensor, or while the sensor at that position has stopped answering: first after 5 s, then at growing intervals up to once a minute. A scan holds up the program for about 15 ms per sensor on the bus.
- Once found, a sensor keeps its `... Found` position. If it stops answering, the other positions do not shift, and it is read again as soon as it answers. A new sensor found by a later scan takes the position of a sensor that has stopped answering (a replaced sensor), otherwise the next free position.
- A sensor given by its ROM code is read even if the scan missed it, and again as soon as it answers.
- All sensors on the bus convert at the same time. The PLC waits 760 ms for the conversion, then reads each sensor in turn.
- The bus moves one step each time a DS18B20 block runs with `En` = `1`. In thread `T:2` (100 ms) a new value arrives about once a second; in `T:1` (1 s) it takes several seconds.
- Several blocks may read the same pin. They share one bus cycle and the same readings.

## Outputs and failures

- Until the first reading, `Tmp` is `0` and `Ok` is `0`.
- After a failed reading (no answer, checksum error), `Ok` is `0` and `Tmp` keeps the last good value.
- A data line shorted to GND counts as a failed reading, not as 0 °C.
- A sensor reports 85 °C right after it gets power, before its first measurement. A reading of exactly 85 °C counts only when two readings in a row give it.
- If the chosen `... Found` position has no sensor (for example `Second Found` with one sensor on the bus), `Tmp` is `0` and `Ok` is `0`.
- While `En` is `0`, `Ok` is `0` and `Tmp` keeps its value.

Logic that acts on `Tmp` should check `Ok` first, so a broken cable cannot freeze a heater on.

## Wiring

- Data (DQ) to the chosen pin, GND to GND, VDD to the sensor supply. The connection is three-wire: parasite power (VDD tied to GND) is not supported.
- The PLC switches on only the weak internal pull-up of the pin. An external pull-up resistor from DQ to the sensor supply (4.7 kΩ is the usual value) is needed, especially with long cables or several sensors.
- DS18B20 blocks can use up to four different 1-Wire pins. Each pin is its own bus with its own scan and readings.

## Example

Overheat lamp for a hot water tank, with a second lamp that shows the sensor is answering:

```fbd
block ds  Comm.DS18B20.DS18B20Read    at 1,2  name=TankTemp
block okl IO.OREF                     at 13,5 channel=DO4 name=SensorOkLamp
block hy  Main.Comparators.Hysteresis at 22,1 name=Overheat { Lo=80 Hi=90 }
block alm IO.OREF                     at 38,3 channel=DO3 name=OverheatLamp
wire ds.Tmp -> hy.In
wire hy.Y   -> alm.X
wire ds.Ok  -> okl.X
live ds.Tmp=91.5 ds.Ok=1 hy.Y=1
caption "Sensor ROM = the tank sensor's code. At 91.5 °C the overheat lamp DO3 is lit; it lights above 90 °C and clears below 80 °C. DO4 is lit while readings arrive."
```

{{auto:pins}}

{{auto:facts}}
