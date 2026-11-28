---
title: ScanInfo (PLC Diagnostics)
tags: [system, scan, diagnostics, uptime]
level: reference
see: [blocks/Main.System.SetInfo]
---

`Main.System.ScanInfo` exposes live PLC runtime diagnostics:
- `Scn`: Total scan cycles executed since start.
- `1st`: `1` on the very first scan cycle, `0` thereafter (useful for one-time initialization).
- `Tck`: Last scan delta time (`ms`).
- `Eth`: `1` when Ethernet mode is active.
- `Stn`: Active protocol/RS-485 Station ID.
- `Est`: `1` when hardware E-Stop is active.
- `Up`: PLC uptime in seconds.

{{auto:image}}

{{auto:pins}}

{{auto:facts}}
