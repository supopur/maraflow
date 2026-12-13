---
title: "První obvod: start a stop motoru"
tags: [fbd, latch, rs, start, stop, motor, beginner]
level: beginner
see: [getting-started/scan-cycle, getting-started/simulate, blocks/Bool.RS, blocks/Bool.SR]
---

# První obvod: start a stop motoru

Nejčastější obvod v automatizaci: motor se rozběhne tlačítkem **Start** a běží dál i po jeho uvolnění, dokud někdo nestiskne **Stop**. Tlačítko dává `1` jen po dobu, kdy je stisknuté, takže si PLC musí zapamatovat, že byl motor spuštěn. Přesně to dělá blok **paměti** (klopný obvod RS).

## Obvod

- `DI2`: tlačítko Start (spínací kontakt)
- `DI3`: tlačítko Stop
- `DO4`: stykač motoru

```fbd
block start IO.IREF at 2,3 channel=DI2
block stop  IO.IREF at 2,4 channel=DI3
block rs    Bool.RS at 12,0 name=MotorLatch
block motor IO.OREF at 24,2 channel=DO4
wire start.Y -> rs.S
wire stop.Y  -> rs.R
wire rs.Q    -> motor.X
caption "Start (DI2) paměť nastaví, Stop (DI3) ji vynuluje, výstup paměti Q ovládá motor (DO4)."
```

Jak se obvod chová:

1. Stisk tlačítka Start: `S = 1`, paměť se nastaví, `Q = 1` a motor běží.
2. Uvolnění tlačítka Start: `S = 0`, ale `Q` zůstává `1`. Paměť si stav pamatuje.
3. Stisk tlačítka Stop: `R = 1`, paměť se vynuluje, `Q = 0` a motor se zastaví.

## Sestavení obvodu krok za krokem

1. Na stránku se přetáhnou dva bloky **I/O > IREF** a jeden blok **I/O > OREF**. Dvojklikem na blok se vybírá jeho kanál (`DI2`, `DI3`, `DO4`).
2. Mezi ně se přetáhne blok **Bool > RS**.
3. Vodiče se kreslí tažením myší z výstupního pinu (pravá strana bloku) na vstupní pin (levá strana).
4. Klávesa `F5` spustí simulaci. Kliknutí na `DI2` stiskne Start (další kliknutí ho uvolní): `DO4` se zapne a zůstane zapnutý. Dvě kliknutí na `DI3` stisknou a uvolní Stop: `DO4` se vypne. Viz [Simulace programu](help:getting-started/simulate).

## Proč RS a ne SR

Co když jsou obě tlačítka stisknutá současně? [RS](help:blocks/Bool.RS) má **dominantní reset** (přednost nulování): při `S = 1` a `R = 1` přejde výstup do `0`. Vyhraje Stop, což je u motoru správně. [SR](help:blocks/Bool.SR) má **dominantní set** (přednost nastavení): vyhraje Set. Hodí se jen tam, kde je bezpečným stavem zůstat zapnutý.

> **Bezpečné zapojení:** na skutečném stroji se tlačítko Stop obvykle zapojuje jako rozpínací kontakt, takže přerušený vodič motor zastaví. Vstup je pak `1`, když je vše v pořádku, a před `R` se musí invertovat (příkazem **Negate Pin** z nabídky po kliknutí pravým tlačítkem na pin `R`, nebo blokem [Not](help:blocks/Bool.Not)).
