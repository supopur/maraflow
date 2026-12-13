---
title: I2CRead (Raw I2C Read, not available yet)
tags: [i2c, raw, register, communication, read, planned]
level: reference
see: [blocks/Comm.I2C.I2CWrite, blocks/Comm.I2C.TMP75, blocks/Comm.I2C.BME280, blocks/Comm.I2C.SHT40]
---

`Comm.I2C.I2CRead` is planned to read a register of any device on the PLC's I2C bus, selected by **I2C Address** and **I2C Register**, for chips that have no dedicated block.

**This block is not available yet.** The PLC firmware has no generic I2C read. The library shows the block greyed out with the tooltip "Not implemented yet", and it cannot be dragged onto a page. If an older project contains it, the compiler skips it: the PLC does not run it and its outputs are never updated.

{{auto:image}}

## Alternatives

The PLC reads these I2C sensors with dedicated blocks, which handle configuration, conversion and checksums:

- [TMP75](help:blocks/Comm.I2C.TMP75): temperature, addresses `0x48..0x4F`
- [BME280](help:blocks/Comm.I2C.BME280): temperature, humidity and pressure, addresses `0x76`, `0x77`
- [SHT40](help:blocks/Comm.I2C.SHT40): temperature and humidity, addresses `0x44`, `0x45`

{{auto:pins}}

{{auto:facts}}
