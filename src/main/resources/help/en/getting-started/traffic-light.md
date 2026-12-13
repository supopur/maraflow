---
title: Simple Traffic Light Sequencer
tags: [traffic-light, sequencer, state-machine, pulsegen, counter, mod, mux, unpackbits, st, fbd]
level: beginner
see: [getting-started/timers-and-edges, getting-started/seven-segment-driver, st/tutorial, blocks/Main.Timers.PulseGen, blocks/Math.Mod]
---

# Simple Traffic Light Sequencer

A traffic light repeats four phases. Each phase says which lamps are on, and it can be written as a 3-bit number (`B2` red, `B1` yellow, `B0` green):

| Phase | `B2` (Red) | `B1` (Yellow) | `B0` (Green) | Binary | Decimal |
|---|---|---|---|---|---|
| `0` | `ON` | `OFF` | `OFF` | `0b100` | `4` |
| `1` | `ON` | `ON` | `OFF` | `0b110` | `6` |
| `2` | `OFF` | `OFF` | `ON` | `0b001` | `1` |
| `3` | `OFF` | `ON` | `OFF` | `0b010` | `2` |

## FBD: counting steps, picking the lamp pattern

The idea: a counter counts 2-second steps, and the remainder after dividing by 4 is the phase `0, 1, 2, 3, 0, 1, ...`. The phase picks a lamp pattern from a table, the same way as in the [seven-segment driver](help:getting-started/seven-segment-driver):

1. [PulseGen](help:blocks/Main.Timers.PulseGen) `Every2s` gives a short pulse every 2 s (`THi` 100 ms + `TLo` 1900 ms).
2. [Counter](help:blocks/Main.Timers.Counter) `Steps` adds 1 on each pulse at `CU`.
3. [Mod](help:blocks/Math.Mod) `Phase` computes `CV mod 4`: always `0..3`, without resetting the counter.
4. [Mux](help:blocks/Main.Switches.Mux) `Lights` (Input Count `4`) holds the four patterns from the table, as decimal numbers: `4`, `6`, `1`, `2`.
5. [UnpackBits](help:blocks/Main.Conversion.UnpackBits) `Lamps` splits the pattern into `B2` red, `B1` yellow, `B0` green.

```fbd
block tick Main.Timers.PulseGen      at 2,5  name=Every2s { THi=100 TLo=1900 }
block cnt  Main.Timers.Counter       at 15,4 name=Steps
block mod  Math.Mod                  at 28,4 name=Phase { B=4 }
block mux  Main.Switches.Mux         at 40,3 name=Lights { X0=4 X1=6 X2=1 X3=2 }
block unpk Main.Conversion.UnpackBits at 53,2 name=Lamps
wire tick.Q -> cnt.CU
wire cnt.CV -> mod.A
wire mod.Y  -> mux.Adr
wire mux.Y  -> unpk.In
rect   at 66,2 size 5x11 fill=#263238 stroke=#111111
circle at 67,3 size 3x3  bind=unpk.B2 active=#E53935 inactive=#4A2020
circle at 67,6 size 3x3  bind=unpk.B1 active=#FDD835 inactive=#4A4420
circle at 67,9 size 3x3  bind=unpk.B0 active=#43A047 inactive=#1E3A20
live tick.Q=0 cnt.CV=5 cnt.Q=0 mod.Y=1 mod.Err=0 mux.Y=6 unpk.B0=0 unpk.B1=1 unpk.B2=1 unpk.B3=0 unpk.B4=0 unpk.B5=0 unpk.B6=0 unpk.B7=0
caption "Step 5: 5 mod 4 = phase 1, Lights selects X1 = 6 (binary 110), so red and yellow are on."
```

The picture shows the lamps with `Visual` graphics, so they can be watched in the simulator. On the real PLC, `B2`, `B1` and `B0` are wired to three `OREF` blocks (for example `DO2`, `DO3`, `DO4`).

All phases last the same 2 s here. For different times (a short yellow), the ST version below is simpler.

## ST: a different time for each phase

When each phase has its own time (4 s red, 1.5 s red and yellow, 4 s green, 1.5 s yellow), a `CASE` in Structured Text with one `TON` is short and easy to read. Red is `DO2`, yellow `DO3`, green `DO4`:

```st
VAR
    Phase   : INT := 0;
    PhaseMs : INT := 4000;
END_VAR

CASE Phase OF
    0: // Red
        DO2 := TRUE;  DO3 := FALSE; DO4 := FALSE;
        PhaseMs := 4000;
    1: // Red + Yellow
        DO2 := TRUE;  DO3 := TRUE;  DO4 := FALSE;
        PhaseMs := 1500;
    2: // Green
        DO2 := FALSE; DO3 := FALSE; DO4 := TRUE;
        PhaseMs := 4000;
    3: // Yellow
        DO2 := FALSE; DO3 := TRUE;  DO4 := FALSE;
        PhaseMs := 1500;
    ELSE
        Phase := 0;
END_CASE;

// The timer restarts itself: when Q is on, IN is off for one scan.
// When the phase time is up, the next phase starts.
Step_TON(IN := NOT Step_TON.Q, PT := PhaseMs);
IF Step_TON.Q THEN
    Phase := (Phase + 1) MOD 4;
END_IF;
```
