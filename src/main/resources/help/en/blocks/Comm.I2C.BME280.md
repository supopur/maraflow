---
title: BME280 (I2C Temperature, Humidity and Pressure Sensor)
tags: [bme280, bmp280, i2c, temperature, humidity, pressure, sensor, communication]
level: intermediate
see: [blocks/Comm.I2C.SHT40, blocks/Comm.I2C.TMP75, editor/problems]
---

`Comm.I2C.BME280` reads a Bosch BME280 environmental sensor on the PLC's I2C bus. It delivers temperature `Tmp` in °C, relative humidity `Hum` in %RH and air pressure `Prs` in hPa. `Ok` is `1` while the sensor answers. Typical uses are room and cabinet climate, ventilation and weather data.

The block also accepts a BMP280, which has no humidity sensor: `Hum` then stays `0`.

{{auto:image}}

## Block Properties

| Property | Meaning |
|---|---|
| **I2C Address** | `0x76` (SDO to GND, default) or `0x77` (SDO to VDD). Two sensors can share the bus, one on each address. |

## How it reads

- On start-up the PLC checks the chip ID, loads the factory calibration and starts the sensor in normal mode (continuous measurement, oversampling x1 for all three values, IIR filter off). If the sensor does not answer, it retries once a second.
- The PLC reads the result registers in the background every 100 ms and applies the Bosch compensation formulas. The block only picks up the latest values, so it never slows down the scan.
- Background reading starts the first time the block runs with `En` = `1` and continues from then on. It pauses while a program is being uploaded and while the PLC accesses its configuration EEPROM, which sits on the same bus.
- Values are passed with `0.01` resolution: `Tmp` in `0.01` °C, `Hum` in `0.01` %RH (limited to `0..100`), `Prs` in `0.01` hPa. `Prs` is the pressure at the sensor, not reduced to sea level.

## Outputs and failures

- Until the first reading, all values are `0` and `Ok` is `0`.
- When a reading fails, `Ok` is `0` and `Tmp`, `Hum` and `Prs` keep the last good values.
- While `En` is `0`, `Ok` is `0` and the values keep their last state.

## Wiring

The sensor connects to the PLC's I2C bus (`I2C1`: `PB6` = SCL, `PB7` = SDA, 100 kHz), together with the onboard configuration EEPROM. Four wires are needed: SCL, SDA, GND and the sensor supply; on breakout boards, `SDO` selects the address. The wiring should be short and the sensor away from heat sources, which skew `Tmp` and `Hum`.

Each device on the bus needs its own address. One block per sensor is enough, with its outputs wired wherever they are needed; the editor warns about two blocks on one sensor (more in [Problems](help:editor/problems)).

## Example

Bathroom extractor fan driven by humidity:

```fbd
block b   Comm.I2C.BME280             at 1,1  name=RoomClimate
block hy  Main.Comparators.Hysteresis at 22,1 name=FanCtl { Lo=60 Hi=70 }
block fan IO.OREF                     at 38,3 channel=DO2 name=ExtractFan
wire b.Hum -> hy.In
wire hy.Y  -> fan.X
live b.Tmp=23.4 b.Hum=72.5 b.Prs=978.6 b.Ok=1 hy.Y=1
caption "I2C Address = 0x76. At 72.5 %RH the fan on DO2 runs; it starts at 70 %RH and stops at 60 %RH."
```

{{auto:pins}}

{{auto:facts}}
