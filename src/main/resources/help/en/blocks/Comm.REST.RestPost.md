---
title: RestPost (HTTP POST Client)
tags: [rest, http, post, json, ethernet, communication]
level: intermediate
see: [blocks/Comm.REST.RestGet, blocks/Bool.SR, getting-started/unit-config]
---

`Comm.REST.RestPost` sends the value on `Val` to a web server as a small JSON document in an HTTP `POST` request. It reports a measurement or an event to a logging service, a webhook, Node-RED or Home Assistant.

The request runs in the background over several scans. `Sts` holds the HTTP status code of the last answer, and `Rdy` is `1` for one scan each time an answer (or a timeout) arrives. The body of the answer is ignored.

> **Prerequisite:** the unit must run in **Ethernet** mode with a working IP configuration (more in [Unit Config](help:getting-started/unit-config)). Otherwise `Sts` is `-2`.

{{auto:image}}

## Block Properties

| Property | Meaning |
|---|---|
| **Endpoint URL** | `http://host[:port]/path`. Port `80` when not given. At most 128 characters. |
| **JSON Key** | Name of the value in the body. At most 32 characters. |
| **Timeout** | `100..10000` ms, default `1000`. |

The same URL rules apply as for [RestGet](help:blocks/Comm.REST.RestGet): plain HTTP only (no TLS), and host names work only when the PLC got a DNS server from DHCP.

## Request body

`Val` is read when the request starts and written with four decimals:

- **JSON Key** `level`, `Val` = `12.5`: body `{"level":12.5000}`
- **JSON Key** empty: body `12.5000`
- `Val` not a finite number: `null` in place of the number

The request carries `Content-Type: application/json`, `Content-Length` and `Connection: close` headers. There is no authentication header.

## Timing, En and status codes

- While `En` is `1`, the block posts, waits for the answer, reports it with `Rdy` = `1` for one scan, and posts again on the following scan. Holding `En` at `1` therefore sends a stream of requests.
- Sending once per event needs `En` held at `1` until `Rdy` comes back: a latch set by the event and reset by `Rdy` does this (as in the example). A one-scan pulse on `En` is not enough: the request starts, but its result is reported only on the next scan with `En` = `1`, and that scan does not start a new request.
- A request that has started runs to its end even if `En` drops to `0`.
- While `En` is `0`, `Rdy` is `0` and `Sts` keeps its value. Before the first answer, `Sts` is `0`.

| `Sts` | Meaning |
|---|---|
| `200..599` | HTTP status from the server, e.g. `200` OK, `201` created, `400` bad request. |
| `-1` | Timeout, connection refused, host name not resolved, or the answer was not HTTP. Also on a fifth REST block. |
| `-2` | Ethernet not active, link down, or empty URL. |
| `0` | No request has finished yet. |

## Example

An alarm posted once on every rising edge of `DI2`:

```fbd
block di   IO.IREF            at 2,5  channel=DI2 name=AlarmIn
block trg  Bool.R_TRIG        at 12,2 name=AlarmEdge
block sr   Bool.SR            at 27,1 name=SendLatch
block post Comm.REST.RestPost at 42,1 name=PostAlarm { Val=1 }
wire di.Y     -> trg.Clk
wire trg.Q    -> sr.S
wire sr.Q     -> post.En
wire post.Rdy -> sr.R via 50,4.5 52,4.5 52,7 24,7 24,5.5 27,5.5
caption "The edge sets SendLatch, which holds En until Rdy resets it. With JSON Key = alarm, each post sends alarm = 1."
```

## Notes

- A program can use at most 4 `RestGet` and `RestPost` blocks together. A fifth block always reports `Sts` = `-1` and never sets `Rdy`.
- `Sts` is valid after `Rdy`: a `2xx` code means the server accepted the value.

{{auto:pins}}

{{auto:facts}}
