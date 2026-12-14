---
title: ScanInfo (PLC Diagnostics)
tags: [system, scan, diagnostics, uptime]
level: reference
see: [blocks/Main.System.SetInfo]
---

`Main.System.ScanInfo` exposes live PLC runtime diagnostics:
- `Scn`: Total thread executions across all threads since start (in the simulator, this block's own scan count).
- `1st`: On the PLC, `1` while the global thread execution counter is `<= 1` (first 2 thread executions in single-thread mode; may be `0` in slower threads when faster threads run first). In the simulator, `1` on the block's first scan.
- `Tck`: Nominal thread period in `ms` (`5`, `20`, `100`, or `1000`).
- `Eth`: `1` when Ethernet mode is active.
- `Stn`: Active protocol/RS-485 Station ID.
- `Est`: `1` when hardware E-Stop is active.
- `Up`: PLC uptime in seconds.

{{auto:image}}

{{auto:pins}}

{{auto:facts}}
