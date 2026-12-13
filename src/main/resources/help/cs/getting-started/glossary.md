---
title: Slovníček pojmů
tags: [glossary, terms, beginner]
level: beginner
see: [getting-started/scan-cycle, concepts/fbd-ld-st]
---

# Slovníček pojmů

| Pojem | Význam |
|---|---|
| **Cyklus (Scan Cycle)** | Jeden průchod všemi bloky vlákna v pořadí podle `O:`. `IREF` čte svůj vstup ve chvíli, kdy běží, a `OREF` nastaví svůj výstup okamžitě. Viz [Jak běží program PLC](help:getting-started/scan-cycle). |
| **Vlákno (Thread, `T:`)** | Jak často blok běží: `T:4` každých 5 ms, `T:3` 20 ms, `T:2` 100 ms (výchozí), `T:1` 1 s, `T:5` každých 5 ms po všech ostatních vláknech. |
| **Pořadí (Order, `O:`)** | Pozice bloku v jeho vlákně: `O:1` běží první. **Project > Sort Execution Order** ho nastaví podle zapojení. |
| **IREF / OREF** | Vstupní a výstupní referenční bloky: propojují program s fyzickým vstupem (`DI2`, `AI0`, ...) nebo výstupem (`DO3`, `AO0`, ...). Kanál je zobrazen na bloku. |
| **Konstanta (Constant Box) `(=x)`** | Pevná hodnota vstupu, na kterém není vodič. Mění se dvojklikem na pin. |
| **Živá hodnota (Live Value) `(x)`** | Aktuální hodnota výstupu, zobrazená u pinu během simulace nebo sledování (Watch). |
| **Sběrnice (Bus)** | Několik signálů nakreslených jako jedna tlustá čára, se šikmými odbočkami v místech, kde se k ní připojují jednotlivé vodiče. |
| **Skrytý vodič (Hidden Wire)** | Vodič nakreslený jako dva malé praporky s názvem spoje místo dlouhé čáry. Vznikne příkazem **Hide Connection** z nabídky po kliknutí pravým tlačítkem na vodič. |
| **Síť (Network)** | Jedna jednotka diagramu Ladder (LD): kontakty, cívky a bloky zapojené od levé napájecí sběrnice, s paralelními větvemi. Říká se jí také příčka (rung). |
| **Makro stránka (Macro Page)** | Stránka s bloky `MacroIn` a `MacroOut`, která se dá na jiné stránky vložit jako jeden blok. Viz [Binární sčítačky](help:getting-started/binary-adder). |
