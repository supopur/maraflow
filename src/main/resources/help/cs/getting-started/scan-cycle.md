---
title: Jak běží program PLC
tags: [scan-cycle, threads, execution, order, beginner]
level: beginner
see: [getting-started/first-latch, concepts/execution-order, concepts/fbd-ld-st]
---

# Jak běží program PLC

Program na počítači se spustí, udělá svou práci a skončí. Program PLC nikdy nekončí: PLC ho spouští znovu a znovu, mnohokrát za sekundu. Jeden průchod programem se nazývá **cyklus** (sken).

```diagram
layout lr
node IN "1. Čtení vstupů" sub="bloky IREF čtou DI / AI" color=teal
node RUN "2. Výpočet logiky" sub="bloky v pořadí O:1, O:2, ..." color=blue
node OUT "3. Zápis výstupů" sub="bloky OREF nastaví DO / AO" color=orange
edge IN -> RUN
edge RUN -> OUT
edge OUT -> IN "další cyklus, např. o 100 ms později"
caption "Jeden cyklus vlákna. MaraFlow ho opakuje pro každé vlákno s periodou tohoto vlákna."
```

## Co se děje během jednoho cyklu

Bloky jednoho vlákna se vykonávají jeden po druhém, v pořadí vykonávání (`O:` na každém bloku). Každý blok udělá svou práci ve chvíli, kdy na něj přijde řada:

- Vstupní blok ([IREF](help:blocks/IO.IREF)) přečte fyzický vstup ve chvíli, kdy se vykoná.
- Logický blok spočítá své výstupy z hodnot na svých vstupních pinech.
- Výstupní blok ([OREF](help:blocks/IO.OREF)) přepne fyzický výstup hned, jak se vykoná.

Když pořadí odpovídá výkresu zleva doprava (vstupy vlevo, výstupy vpravo), každý cyklus nejprve přečte vstupy, pak počítá a nakonec zapíše výstupy, jako na obrázku výše. Příkaz **Project > Sort Execution Order** (seřadit pořadí vykonávání) bloky takto očísluje.

## Vlákna (`T:`)

Ne všechno musí běžet stejně často. Každý blok patří do nějakého **vlákna**, které je na bloku zobrazeno jako `T:`. Každé vlákno opakuje svůj cyklus s vlastní periodou:

| Vlákno | Běží každých | Typické použití |
|---|---|---|
| `T:4` | 5 ms | rychlé vstupy, krátké impulzy |
| `T:3` | 20 ms | regulační smyčky, ošetření zákmitů |
| `T:2` | 100 ms | běžná logika (výchozí pro nové bloky) |
| `T:1` | 1 s | pomalé úlohy: teploty, statistiky |
| `T:5` | každých 5 ms, po všech ostatních vláknech | práce, která může počkat na zbytek |

Blok patří do nejpomalejšího vlákna, které je ještě dost rychlé. Zpráva **Compile** (`F7`) ukazuje, kolik času každé vlákno spotřebuje.

## Proč záleží na pořadí (`O:`)

Pokud blok `B` používá výstup bloku `A`, musí se `A` vykonat dřív (mít nižší `O:` než `B`). Jinak `B` vidí ještě hodnotu, kterou `A` spočítal v **předchozím** cyklu, tedy se zpožděním jednoho cyklu. V rámci jednoho vlákna se o to postará **Sort Execution Order**. Mezi dvěma vlákny se hodnota předá při příštím běhu vlákna, které ji čte.

Podrobnosti popisuje článek [Pořadí vykonávání](help:concepts/execution-order).
