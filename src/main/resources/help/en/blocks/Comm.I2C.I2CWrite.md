---
title: I2CWrite (Raw I2C Write, not available yet)
tags: [i2c, raw, register, communication, write, planned]
level: reference
see: [blocks/Comm.I2C.I2CRead, blocks/Comm.I2C.TMP75, blocks/Comm.I2C.BME280, blocks/Comm.I2C.SHT40]
---

`Comm.I2C.I2CWrite` is planned to write a value to a register of any device on the PLC's I2C bus, selected by **I2C Address** and **I2C Register**, for chips that have no dedicated block.

**This block is not available yet.** The PLC firmware has no generic I2C write. The library shows the block greyed out with the tooltip "Not implemented yet", and it cannot be dragged onto a page. If an older project contains it, the compiler skips it: the PLC does not run it and nothing is written.

{{auto:image}}

## Alternatives

The I2C devices the PLC supports have dedicated blocks: [TMP75](help:blocks/Comm.I2C.TMP75), [BME280](help:blocks/Comm.I2C.BME280) and [SHT40](help:blocks/Comm.I2C.SHT40). The PLC configures them itself, so no register writes are needed.

{{auto:pins}}

{{auto:facts}}
