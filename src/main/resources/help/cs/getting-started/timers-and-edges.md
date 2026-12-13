---
title: Časovače a detekce hran
tags: [timer, ton, tof, tp, pulse, edge, r_trig, f_trig, singlepulse]
level: beginner
see: [getting-started/scan-cycle, getting-started/traffic-light, blocks/Main.Timers.Timer]
---

# Časovače a detekce hran

Program PLC se nikdy nezastaví, aby na něco čekal: svůj [cyklus](help:getting-started/scan-cycle) opakuje znovu a znovu. Proto ani čekání 5 sekund neznamená pauzu v programu. Blok časovače počítá čas z cyklu do cyklu a po uplynutí času přepne svůj výstup. Časy se zadávají v milisekundách (`1000` = 1 s).

## Blok Timer

[Timer](help:blocks/Main.Timers.Timer) má tři režimy. Režim se vybírá ve vlastnostech bloku položkou **Timer Mode** (režim časovače); blok pak režim zobrazuje (`TON`, `TOF`, `TP`):

| Režim | Co dělá | Typické použití |
|---|---|---|
| `TON` zpoždění zapnutí | `Q` se zapne, když je `In` zapnutý po dobu `PT` | rozběh motoru 3 s po stisku tlačítka, potlačení krátkých zákmitů |
| `TOF` zpoždění vypnutí | `Q` se zapne spolu s `In` a vypne se `PT` po vypnutí `In` | doběh ventilátoru po zastavení motoru |
| `TP` impulz | náběžná hrana `In` vytvoří na `Q` impulz délky `PT` | houkačka na 2 s, výstup s pevnou délkou |

`ET` ukazuje uplynulý čas v ms.

### Příklad: doběh ventilátoru (TOF)

Chladicí ventilátor musí běžet ještě 30 s po zastavení motoru:

```fbd
block run IO.IREF           at 2,4  channel=DI2
block tmr Main.Timers.Timer at 12,1 name=FanAfterRun mode=TOF { PT=30000 }
block fan IO.OREF           at 26,3 channel=DO3
wire run.Y -> tmr.In
wire tmr.Q -> fan.X
live run.Y=0 tmr.Q=1 tmr.ET=12000
caption "Motor (DI2) se právě zastavil. Ventilátor (DO3) běží, dokud neuplyne 30 s; ET zatím ukazuje 12 s."
```

## Další časové bloky

- [PulseGen](help:blocks/Main.Timers.PulseGen): bliká: `Q` je zapnutý `THi` ms a vypnutý `TLo` ms, stále dokola. Pro výstražnou lampu nebo pravidelné dotazování.
- [PulseLen](help:blocks/Main.Timers.PulseLen): náběžná hrana `In` vytvoří impulz délky `Len` ms.
- [TONR](help:blocks/Main.Timers.TONR): zpoždění zapnutí, které si při vypnutí `In` pamatuje načtený čas, vhodné pro počítadla motohodin.
- [WeeklySchedule](help:blocks/Main.Timers.WeeklySchedule): zapnutí a vypnutí v nastavených časech během týdne.

## Hrany: reakce na změnu, ne na stav

Tlačítko dává `1` po celou dobu, kdy je stisknuté, a to může být stovky cyklů. Často se ale něco má stát **jednou**, ve chvíli, kdy se signál změní. Tato chvíle je **hrana**:

- [R_TRIG](help:blocks/Bool.R_TRIG): `Q = 1` na jeden cyklus, když `Clk` přejde z `0` na `1` (náběžná hrana).
- [F_TRIG](help:blocks/Bool.F_TRIG): `Q = 1` na jeden cyklus, když `Clk` přejde z `1` na `0` (sestupná hrana).

Čítače ([CTU](help:blocks/Main.Counters.CTU)) a blok [Toggle](help:blocks/Bool.Toggle) už samy reagují na hrany; další R_TRIG před nimi není potřeba.

### Příklad: houkačka alarmu s potvrzením

Když se objeví alarm, musí zaznít houkačka. Obsluha ji umlčí tlačítkem Acknowledge (potvrzení). Pokud je alarm i potom stále aktivní, houkačka musí zůstat zticha; znovu ji spustí až nový alarm:

```fbd
block alarm IO.IREF       at 2,4  channel=DI4
block edge  Bool.R_TRIG   at 12,1 name=NewAlarm
block ack   IO.IREF       at 23,4 channel=DI5
block latch Bool.RS       at 33,0 name=HornLatch
block horn  IO.OREF       at 46,2 channel=DO6
wire alarm.Y -> edge.Clk
wire edge.Q  -> latch.S
wire ack.Y   -> latch.R
wire latch.Q -> horn.X
caption "Nový alarm na DI4 jednou nastaví paměť houkačky. Potvrzení (DI5) houkačku umlčí a ta zůstane zticha, dokud je DI4 zapnutý."
```

Bez bloku `NewAlarm` by stále aktivní alarm v hned následujícím cyklu paměť znovu nastavil a potvrzení by houkačku neumlčelo.

## Časovače a hrany ve Structured Text

V ST jsou tytéž bloky `TON`, `TOF`, `TP`, `R_TRIG` a `F_TRIG`; `PT` je v milisekundách:

```st
// Zpoždění zapnutí: DO3 se zapne 1500 ms po zapnutí DI2
Delay_TON(IN := DI2, PT := 1500);
DO3 := Delay_TON.Q;

// Náběžná hrana: při každém stisku tlačítka se k REG_0 jednou přičte 1
BtnEdge_R_TRIG(CLK := DI7);
IF BtnEdge_R_TRIG.Q THEN
    REG_0 := REG_0 + 1;
END_IF;
```
