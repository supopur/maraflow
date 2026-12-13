---
title: Debounce (Boolean Input Debounce)
tags: [filter, debounce, contact, bounce, input, noise]
level: reference
see: [blocks/Main.Comparators.Hysteresis, blocks/Bool.R_TRIG, concepts/execution-order]
---

`Main.Filters.Debounce` passes a boolean signal to `Y` only after it has been stable for `Tms` milliseconds. It belongs on mechanical switches, relay contacts and noisy sensor inputs, so that contact bounce does not produce extra edges for counters or latches.

{{auto:image}}

## How it works

- While `In` equals `Y`, nothing happens and the internal timer stays at `0`.
- While `In` differs from `Y`, the timer adds the thread period on every scan. When it reaches `Tms`, `Y` takes the value of `In` and the timer restarts.
- If `In` returns to the value of `Y` before that, the timer resets. A short glitch is ignored.

Both edges are filtered the same way. `Y` starts at `0`, so an input that is `1` at start-up shows on `Y` after `Tms`.

The timer counts in steps of the thread period `T`, including the scan that first sees the change. `Y` therefore changes when `In` has differed from `Y` in `Tms / T` consecutive scans, rounded up. With `Tms = 30` that is `2` scans in the `20` ms thread, but a single scan in the `100` ms thread, where the block filters nothing. The block belongs in a thread at least a few times faster than `Tms`. `Tms = 0` (or a negative value) gives no filtering: `Y` follows `In` in the same scan.

With `En = 0` the block does not run: `Y` and the timer keep their state.

## Example

Counting parts with a bouncing limit switch on `DI3` and signalling a finished batch of 50 on `DO2`.

```fbd
block sw  IO.IREF               at 1,5  channel=DI3 name=LimitSw
block db  Main.Filters.Debounce at 11,2 name=SwClean { Tms=30 }
block cnt Main.Counters.CTU     at 25,1 name=Parts { PV=50 }
block out IO.OREF               at 38,3 channel=DO2 name=BatchDone
wire sw.Y  -> db.In
wire db.Y  -> cnt.CU
wire cnt.Q -> out.X
caption "Only switch states stable for 30 ms reach the counter, so each actuation counts once."
```

{{auto:pins}}

{{auto:facts}}
