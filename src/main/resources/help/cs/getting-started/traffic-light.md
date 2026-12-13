---
title: Jednoduchý sekvencer semaforu
tags: [traffic-light, sequencer, state-machine, pulsegen, counter, mod, mux, unpackbits, st, fbd]
level: beginner
see: [getting-started/timers-and-edges, getting-started/seven-segment-driver, st/tutorial, blocks/Main.Timers.PulseGen, blocks/Math.Mod]
---

# Jednoduchý sekvencer semaforu

Semafor opakuje čtyři fáze. Každá fáze určuje, která světla svítí, a dá se zapsat jako 3bitové číslo (`B2` červená, `B1` žlutá, `B0` zelená):

| Fáze | `B2` (červená) | `B1` (žlutá) | `B0` (zelená) | Binárně | Desítkově |
|---|---|---|---|---|---|
| `0` | `ON` | `OFF` | `OFF` | `0b100` | `4` |
| `1` | `ON` | `ON` | `OFF` | `0b110` | `6` |
| `2` | `OFF` | `OFF` | `ON` | `0b001` | `1` |
| `3` | `OFF` | `ON` | `OFF` | `0b010` | `2` |

## FBD: počítání kroků a výběr vzoru světel

Princip: čítač počítá 2sekundové kroky a zbytek po dělení čtyřmi je fáze `0, 1, 2, 3, 0, 1, ...`. Fáze vybere vzor světel z tabulky, stejně jako u [ovládání sedmisegmentového displeje](help:getting-started/seven-segment-driver):

1. [PulseGen](help:blocks/Main.Timers.PulseGen) `Every2s` dává každé 2 s krátký impulz (`THi` 100 ms + `TLo` 1900 ms).
2. [Counter](help:blocks/Main.Timers.Counter) `Steps` přičte 1 při každém impulzu na vstupu `CU`.
3. [Mod](help:blocks/Math.Mod) `Phase` počítá `CV mod 4`: výsledek je vždy `0..3`, aniž by se čítač musel nulovat.
4. [Mux](help:blocks/Main.Switches.Mux) `Lights` (Input Count `4`) obsahuje čtyři vzory z tabulky jako desítková čísla: `4`, `6`, `1`, `2`.
5. [UnpackBits](help:blocks/Main.Conversion.UnpackBits) `Lamps` rozdělí vzor na `B2` červenou, `B1` žlutou a `B0` zelenou.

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
caption "Krok 5: 5 mod 4 = fáze 1, Lights vybere X1 = 6 (binárně 110), takže svítí červená a žlutá."
```

Obrázek ukazuje světla pomocí grafiky `Visual`, takže je jde sledovat v simulátoru. Na skutečném PLC se `B2`, `B1` a `B0` připojí na tři bloky `OREF` (například `DO2`, `DO3`, `DO4`).

Všechny fáze tu trvají stejně, 2 s. Pro různé časy (krátkou žlutou) je jednodušší verze v ST níže.

## ST: jiný čas pro každou fázi

Když má každá fáze vlastní čas (4 s červená, 1,5 s červená a žlutá, 4 s zelená, 1,5 s žlutá), je `CASE` ve Structured Text s jedním `TON` krátký a dobře čitelný. Červená je `DO2`, žlutá `DO3`, zelená `DO4`:

```st
VAR
    Phase   : INT := 0;
    PhaseMs : INT := 4000;
END_VAR

CASE Phase OF
    0: // Červená
        DO2 := TRUE;  DO3 := FALSE; DO4 := FALSE;
        PhaseMs := 4000;
    1: // Červená + žlutá
        DO2 := TRUE;  DO3 := TRUE;  DO4 := FALSE;
        PhaseMs := 1500;
    2: // Zelená
        DO2 := FALSE; DO3 := FALSE; DO4 := TRUE;
        PhaseMs := 4000;
    3: // Žlutá
        DO2 := FALSE; DO3 := TRUE;  DO4 := FALSE;
        PhaseMs := 1500;
    ELSE
        Phase := 0;
END_CASE;

// Časovač se sám restartuje: když je Q zapnutý, je IN na jeden cyklus vypnutý.
// Když čas fáze uplyne, začne další fáze.
Step_TON(IN := NOT Step_TON.Q, PT := PhaseMs);
IF Step_TON.Q THEN
    Phase := (Phase + 1) MOD 4;
END_IF;
```
