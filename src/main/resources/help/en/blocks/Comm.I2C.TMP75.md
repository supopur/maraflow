---
title: TMP75 (I2C Temperature Sensor)
tags: [tmp75, i2c, temperature, sensor, communication]
level: intermediate
see: [blocks/Comm.I2C.SHT40, blocks/Comm.I2C.BME280, blocks/Comm.DS18B20.DS18B20Read, editor/problems]
---

`Comm.I2C.TMP75` reads a Texas Instruments TMP75 temperature sensor on the PLC's I2C bus. `Tmp` is the temperature in °C, `Ok` is `1` while the sensor answers. Up to eight TMP75 sensors can share the bus, each on its own address.

{{auto:image}}

## Block Properties

| Property | Meaning |
|---|---|
| **I2C Address** | `0x48..0x4F`, default `0x48`. Set by the sensor's `A2`, `A1`, `A0` pins: `0x48` with all three to GND, `0x4F` with all three to VDD. |

## How it reads

- The PLC reads the sensor in the background, every 50 ms. The block only picks up the latest value, so it never slows down the scan.
- Background reading starts the first time the block runs with `En` = `1` and continues from then on. On start-up the PLC writes the sensor's configuration register (continuous conversion). If the sensor does not answer, it retries once a second.
- Reading pauses while a program is being uploaded and while the PLC accesses its configuration EEPROM, which sits on the same bus.

## Outputs and failures

- Until the first reading, `Tmp` is `0` and `Ok` is `0`.
- When a reading fails (no acknowledge from the address), `Ok` is `0` and `Tmp` keeps the last good value.
- While `En` is `0`, `Ok` is `0` and `Tmp` keeps its value.

## Wiring

The sensor connects to the PLC's I2C bus (`I2C1`: `PB6` = SCL, `PB7` = SDA, 100 kHz), together with the onboard configuration EEPROM. Four wires are needed: SCL, SDA, GND and the sensor supply. I2C wiring should stay short: it is meant for sensors on the same board or in the same enclosure.

Each device on the bus needs its own address. The editor reports an error when two different sensor types share an address, and a warning when two blocks read the same sensor (more in [Problems](help:editor/problems)). One block per sensor is enough, with its outputs wired wherever they are needed.

## Example

Cabinet cooling fan with a sensor status lamp:

```fbd
block t   Comm.I2C.TMP75              at 1,2  name=CabinetTemp
block okl IO.OREF                     at 13,5 channel=DO2 name=SensorOkLamp
block hy  Main.Comparators.Hysteresis at 22,1 name=FanCtl { Lo=35 Hi=40 }
block fan IO.OREF                     at 38,3 channel=DO3 name=CabinetFan
wire t.Tmp -> hy.In
wire hy.Y  -> fan.X
wire t.Ok  -> okl.X
live t.Tmp=41.2 t.Ok=1 hy.Y=1
caption "I2C Address = 0x48. At 41.2 °C the fan on DO3 runs; it starts at 40 °C and stops at 35 °C. DO2 is lit while the sensor answers."
```

{{auto:pins}}

{{auto:facts}}
