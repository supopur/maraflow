---
title: SHT40 (I2C Temperature and Humidity Sensor)
tags: [sht40, sht4x, i2c, temperature, humidity, sensor, communication]
level: intermediate
see: [blocks/Comm.I2C.BME280, blocks/Comm.I2C.TMP75, editor/problems]
---

`Comm.I2C.SHT40` reads a Sensirion SHT40 temperature and humidity sensor on the PLC's I2C bus. `Tmp` is the temperature in °C, `Hum` the relative humidity in %RH, and `Ok` is `1` while the last measurement arrived with valid checksums. It suits room, greenhouse or cabinet climate where air pressure is not needed.

{{auto:image}}

## Block Properties

| Property | Meaning |
|---|---|
| **I2C Address** | `0x44` (SHT40-AD1B, default) or `0x45` (SHT40-BD1B). The address is fixed by the sensor variant; two sensors can share the bus only if they are of different variants. |

## How it reads

- Every 100 ms the PLC starts a high-precision measurement in the background, waits 12 ms and reads the result. Both values carry a checksum, which the PLC verifies. A new value therefore arrives about every 110 ms.
- The block only picks up the latest values, so it never slows down the scan.
- Background reading starts the first time the block runs with `En` = `1` and continues from then on. It pauses while a program is being uploaded and while the PLC accesses its configuration EEPROM, which sits on the same bus.
- Values are passed with `0.01` resolution. `Hum` is limited to `0..100` %RH.

## Outputs and failures

- Until the first measurement, `Tmp` and `Hum` are `0` and `Ok` is `0`.
- When the sensor does not answer or a checksum is wrong, `Ok` is `0` and `Tmp` and `Hum` keep the last good values.
- While `En` is `0`, `Ok` is `0` and the values keep their last state.

## Wiring

The sensor connects to the PLC's I2C bus (`I2C1`: `PB6` = SCL, `PB7` = SDA, 100 kHz), together with the onboard configuration EEPROM. Four wires are needed: SCL, SDA, GND and the sensor supply, and the wiring should be short. The sensor belongs where air moves freely, away from warm components.

One block per sensor is enough, with its outputs wired wherever they are needed; the editor warns about two blocks on one sensor (more in [Problems](help:editor/problems)).

## Example

Greenhouse misting valve with a sensor status lamp:

```fbd
block s   Comm.I2C.SHT40              at 1,1  name=GreenhouseAir
block okl IO.OREF                     at 13,5 channel=DO6 name=SensorOkLamp
block hy  Main.Comparators.Hysteresis at 22,1 name=DryAir neg=Y { Lo=55 Hi=65 }
block mis IO.OREF                     at 38,3 channel=DO5 name=MistValve
wire s.Hum -> hy.In
wire hy.Y  -> mis.X
wire s.Ok  -> okl.X
live s.Tmp=27.8 s.Hum=52.4 s.Ok=1 hy.Y=1
caption "I2C Address = 0x44. Y is negated: the valve on DO5 opens when humidity drops to 55 %RH and closes at 65 %RH; at 52.4 %RH it is open. DO6 is lit while the sensor answers."
```

{{auto:pins}}

{{auto:facts}}
