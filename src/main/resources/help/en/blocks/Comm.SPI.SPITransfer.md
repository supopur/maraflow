---
title: SPITransfer (SPI Transfer, not available yet)
tags: [spi, communication, transfer, planned]
level: reference
see: [blocks/Comm.I2C.I2CRead, blocks/Comm.DS18B20.DS18B20Read]
---

`Comm.SPI.SPITransfer` is planned to exchange one word with an SPI device: send `Tx` and return the word clocked in at the same time on `Rx`, with the device selected by **Chip Select Pin** and the word length set by **Word Size** (`8`, `16` or `32` bits).

**This block is not available yet.** The PLC firmware has no SPI transfer for programs. The library shows the block greyed out with the tooltip "Not implemented yet", and it cannot be dragged onto a page. If an older project contains it, the compiler skips it: the PLC does not run it and its outputs are never updated.

{{auto:image}}

## Alternatives

For temperature measurement, the PLC supports DS18B20 sensors on 1-Wire ([DS18B20](help:blocks/Comm.DS18B20.DS18B20Read)) and TMP75, BME280 and SHT40 sensors on I2C ([TMP75](help:blocks/Comm.I2C.TMP75)).

{{auto:pins}}

{{auto:facts}}
