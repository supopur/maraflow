---
title: Simulace programu
tags: [simulation, debug, scope, live, speed, beginner]
level: beginner
see: [getting-started/first-latch, getting-started/upload, editor/scope, editor/fbd-canvas, editor/shortcuts]
---

# Simulace programu

MaraFlow umí spustit stránky FBD, LD a ST projektu přímo na počítači, bez PLC. V simulaci se logika dá vyzkoušet dříve, než se nahraje do PLC.

## Spuštění, pozastavení a zastavení

| Akce | Tlačítko na liště | Menu | Klávesa |
| --- | --- | --- | --- |
| Spuštění | **Play Simulation** | **Simulation > Start** | `F5` |
| Pozastavení | **Pause Simulation** (stejné tlačítko, když simulace běží) | **Simulation > Pause** | `F6` |
| Zastavení | **Halt / Stop Simulation** | **Simulation > Stop** | `Shift+F5` |

Pozastavení zmrazí všechny hodnoty. Simulace pokračuje po kliknutí na **Resume Simulation**.

Úprava stránky FBD nebo LD simulaci zastaví. Úpravou je například přesun bloku, nakreslení vodiče nebo změna vlastností bloku.

## Rychlost simulace

Pole rychlosti na liště (**Global Simulation Speed Multiplier**) určuje, jak rychle běží simulovaný čas. Nabízí `0.01x` až `3600x (1h/s)` a **Max Speed**. Výchozí hodnota je `1x (Real-time)`. Zpomalení pomáhá sledovat rychlé změny krok za krokem. Zrychlení se hodí k testování dlouhých časovačů: při `60x (1m/s)` uběhne každou sekundu jedna minuta.

## Čtení hodnot

Když simulace běží:

- Vodič typu `BOOL`, který nese `1`, je nakreslen tlustou čarou.
- Každý výstupní pin ukazuje svou aktuální hodnotu v závorkách, například `(1)` nebo `(42)`. Po najetí myší se ukáže celý název a hodnota.
- Průběh hodnoty v čase ukáže osciloskop: pin se do něj přidá příkazem **Add to Scope** z nabídky po kliknutí pravým tlačítkem na pin. Viz [Osciloskop (Scope)](help:editor/scope).

## Změna vstupů

Simulace nemá skutečné spínače. Vstupy se jí proto zadávají na plátně:

- **Vstupní bloky (`IREF`):** kliknutí na digitální vstup, například `DI2`, ho přepne mezi `0` a `1`. Kliknutím na analogový vstup, například `AI0`, se zadává jeho hodnota. Funguje to jen v simulaci. Při sledování skutečného PLC přicházejí jeho vstupy ze zapojení.
- **Visual Button** (tlačítko na plátně): kreslí se nástrojem **Visual Button Tool** na liště a navazuje se na volný vstupní pin typu `BOOL` nebo na `BoolVar`. Za běhu simulace reaguje na kliknutí. Tlačítko `Momentary (Push)` dává `1`, dokud je stisknuté. Tlačítko `Toggle (Switch)` mění stav při každém kliknutí. Viz [Tlačítka na plátně a ovládání pinů](help:editor/fbd-canvas#visual-buttons-and-pin-drivers).
- **Bloky Vars** (`BoolVar`, `IntVar`, `LongVar`, `FloatVar`): ovládají se kliknutím na blok. S **Input Mode** `Switch` kliknutí změní hodnotu. Se `Slider` nebo `Dialog` se hodnota zadává.
- **Bloky senzorů** (například `TMP75`, `BME280`, `SHT40`, `DS18B20Read`): kliknutím na blok se nastavují simulované hodnoty.

Pokud je zapnutý režim Safety PLC, tlačítko s hřibem na liště (**Emergency Stop**) E-Stop (nouzové zastavení) aktivuje a znovu uvolní.

Stejné živé zobrazení nabízí i režim Watch (sledování). Hodnoty pak přicházejí ze skutečného PLC. Viz [Kompilace a nahrání](help:getting-started/upload).
