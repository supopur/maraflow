---
title: EStop (E-Stop Status and Reset)
tags: [safety, estop, emergency, reset, latch]
level: intermediate
see: [getting-started/unit-config, blocks/Main.System.SystemCmd]
---

`Main.Safety.EStop` shows the state of the PLC's E-Stop supervision and lets the program reset a latched E-Stop. `Safe` is `1` while no E-Stop is active, `Trip` is `1` while one is active, and `Src` tells which input caused it. A rising edge on `Rst` clears the latch. The block does not define any E-Stop inputs itself; those are set up in **Unit Config**, tab **E-Stop**.

{{auto:image}}

## How the E-Stop works

With **Enable E-Stop Supervision** on, the PLC checks up to four rows of **E-Stop Input Channels** every `5` ms, before the program threads run. Each row is a `DI` input with a polarity: active low (NC contact, trips on `0`) or active high (NO contact, trips on `1`). When any row trips, the E-Stop becomes active and the normal pages stop running. **Reaction Mode** decides what happens next:

- `1. Disable All Outputs & Put PLC into STOP`: all outputs are forced off and no program code runs.
- `2. Execute Dedicated E-Stop Page`: only the E-Stop page (default name `!EStop`) runs, every `5` ms, for as long as the E-Stop is active. It can drive outputs into a safe state and reset the E-Stop.

With **Require Manual Reset** off, the E-Stop clears by itself as soon as all inputs are healthy again (an E-Stop tripped by a remote command still waits for a reset). With it on, the E-Stop stays latched until it is reset: by this block, or with **Reset E-Stop** in **Unit Config**, tab **Diagnostics & Actions**, while MaraFlow is connected.

## Outputs and Rst

- `Src` is a bit mask: bits `0..3` (values `1`, `2`, `4`, `8`) are rows `1..4` of the E-Stop input table, bit `15` (`32768`) an E-Stop tripped by a remote command (in the simulator, the E-Stop button on the toolbar). While the E-Stop is latched, `Src` keeps the inputs that tripped it. A software E-Stop from [SystemCmd](help:blocks/Main.System.SystemCmd) `ESTOP` sets no bit, so `Src` is `0`.
- A rising edge (`0 -> 1`) on `Rst` while the E-Stop is active clears it, sets `Src` to `0` and returns the PLC to normal operation. If an input is still tripped, the next check `5` ms later trips the E-Stop again.
- `En = 0` only disables `Rst`. `Safe`, `Trip` and `Src` are updated whenever the block runs.

The block belongs on the dedicated E-Stop page. Normal pages do not run while the E-Stop is active, so there the block would always see `Safe = 1` and could never reset anything.

## Example

On the `!EStop` page (Reaction Mode `2`): a warning lamp on `DO3` is on during the E-Stop, and a reset button on `DI5` restarts the machine once the E-Stop inputs are healthy.

```fbd
block btn  IO.IREF          at 1,4  channel=DI5 name=ResetBtn
block es   Main.Safety.EStop at 11,1 name=EStopState
block lamp IO.OREF          at 24,4 channel=DO3 name=Lamp
wire btn.Y   -> es.Rst
wire es.Trip -> lamp.X
live es.Safe=0 es.Trip=1 es.Src=1
caption "Src=1: row 1 of the E-Stop input table tripped. Pressing the reset button clears the latch."
```

{{auto:pins}}

{{auto:facts}}
