---
title: RestGet (HTTP GET Client)
tags: [rest, http, get, json, ethernet, communication]
level: intermediate
see: [blocks/Comm.REST.RestPost, getting-started/unit-config, concepts/execution-order]
---

`Comm.REST.RestGet` sends an HTTP `GET` request to a web server and reads one number from the JSON answer. It pulls a value from another device or service on the network: a weather station, an energy meter with a web API, Home Assistant, or a small script on a PC.

The request runs in the background over several scans, so the program never waits for the network. `Out` holds the last number read, `Sts` the HTTP status code, and `Rdy` is `1` for one scan each time an answer (or a timeout) arrives.

> **Prerequisite:** the unit must run in **Ethernet** mode with a working IP configuration (more in [Unit Config](help:getting-started/unit-config)). Otherwise `Sts` is `-2` and `Out` is `0`.

{{auto:image}}

## Block Properties

| Property | Meaning |
|---|---|
| **Endpoint URL** | `http://host[:port]/path`, e.g. `http://192.168.1.50:8080/api/temp`. Port `80` when not given. At most 128 characters. |
| **JSON Key** | Name of the value to read, e.g. `temp`. Empty: the body itself is a plain number. At most 32 characters. |
| **Timeout** | `100..10000` ms, default `1000`. |

Only plain HTTP is supported. An `https://` URL is sent unencrypted to port `80` (or the port in the URL), so it does not reach a TLS server. Host names are resolved by DNS, and the PLC learns its DNS server only from DHCP. With a static IP address, the URL needs the server's IP address.

## How the number is read

- The PLC looks for the first `"<JSON Key>"` anywhere in the body, at any depth, and parses the number after the following `:`. `{"main":{"temp":21.5}}` with key `temp` gives `21.5`. A dotted path such as `main.temp` is not supported.
- A number in quotes (`"temp":"21.5"`) is accepted. `true`, `false` and `null` are not numbers.
- When the key is missing or its value is not a number, `Out` keeps its previous value. `Sts` shows whether the server answered.
- Only the first 383 bytes of the response are kept, status line and headers included. The answer should be short, or the key should appear early in the body.

## Timing, En and status codes

- While `En` is `1`, the block starts a request, waits for the answer, reports it with `Rdy` = `1` for one scan, and starts the next request on the following scan. The request rate therefore follows the block's thread: in `T:1` (1 s) one request every two seconds, in `T:2` (100 ms) at most five per second.
- A request that has started runs to its end even if `En` drops to `0`. Its result is reported on the next scan with `En` = `1`.
- While `En` is `0`, `Rdy` is `0` and `Out` and `Sts` keep their values.
- While a request is pending, `Out` and `Sts` show the previous result. Before the first answer, `Sts` is `0`.

| `Sts` | Meaning |
|---|---|
| `200..599` | HTTP status from the server, e.g. `200` OK, `404` not found. |
| `-1` | Timeout, connection refused, host name not resolved, or the answer was not HTTP. Also on a fifth REST block (described below). |
| `-2` | Ethernet not active, link down, or empty URL. `Out` is set to `0`. |
| `0` | No request has finished yet. |

## Example

Reading the outdoor temperature from a weather station on the LAN and running a fan when it gets warm. A weather value changes slowly, so the block sits in thread `T:1`: one request every 2 s is plenty.

```fbd
block get Comm.REST.RestGet           at 1,1  name=OutdoorTemp
block hy  Main.Comparators.Hysteresis at 22,0 name=FanCtl { Lo=24 Hi=26 }
block fan IO.OREF                     at 38,2 channel=DO2 name=Fan
wire get.Out -> hy.In
wire hy.Y    -> fan.X
live get.Out=26.4 get.Sts=200 get.Rdy=0 hy.Y=1
caption "Endpoint URL = http://192.168.1.60/data.json, JSON Key = temp. The station answered 200 with 26.4 °C, so the fan on DO2 runs; it starts at 26 °C and stops at 24 °C."
```

## Notes

- A program can use at most 4 `RestGet` and `RestPost` blocks together. A fifth block always reports `Sts` = `-1` and never sets `Rdy`.
- The request is `GET <path> HTTP/1.1` with `Host`, `Accept: application/json` and `Connection: close` headers. There is no authentication header.

{{auto:pins}}

{{auto:facts}}
