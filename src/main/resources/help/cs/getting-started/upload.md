---
title: Kompilace a nahrání do PLC
tags: [compile, upload, watch, threads, usb, ethernet, rs485, password]
level: beginner
see: [getting-started/simulate, getting-started/unit-config, getting-started/rs485-and-modbus, reference/memory, reference/errors, editor/shortcuts]
---

# Kompilace a nahrání do PLC

MaraFlow přeloží stránky FBD, LD a ST projektu do kompaktního programu a pošle ho do PLC. PLC si program uloží do paměti, takže v něm zůstane i po vypnutí a zapnutí napájení.

## Kompilace

Kompilaci spustí tlačítko **Compile** na liště, příkaz **Project > Compile Program** nebo klávesa `F7` (funguje i `Cmd+B`). Otevře se okno **Compilation Results**:

- **Program RAM Usage**, **Program Bytecode (Flash)** a **EEPROM Usage (32KiB)** ukazují, kolik paměti program zabírá z celkového maxima. Viz [Paměť](help:reference/memory).
- **Thread 1 (1s)** až **Thread 4 (5ms) Exec Time** ukazují odhadovaný čas, který každé vlákno potřebuje na jeden běh. **Total CPU Usage (Est.)** ukazuje odhadované zatížení procesoru.
- **Log:** vypisuje varování a chyby. **Error Reference** otevře [seznam chybových hlášení](help:reference/errors).

**Close and Upload** pošle program do PLC. **Close, Upload, Watch** navíc spustí režim Watch (sledování).

Samostatná kompilace před nahráním není nutná. Nahrání program zkompiluje samo.

## Vlákna

Každý blok, příčka a stránka ST běží v jednom z pěti vláken. Pole **Thread:** na liště nastavuje vlákno pro nové bloky (výchozí `2 (100ms)`). Vlákno bloku se mění dvojklikem na blok.

| Vlákno | Běží |
| --- | --- |
| `1 (1s)` | každých 1000 ms |
| `2 (100ms)` | každých 100 ms |
| `3 (20ms)` | každých 20 ms |
| `4 (5ms)` | každých 5 ms |
| `5 (When Idle)` | každých 5 ms, po ostatních vláknech |

Logika, která musí reagovat rychle, patří do vlákna 4 nebo 3. Pomalé úlohy (teploty, displeje) patří do vlákna 1 nebo 2. Časovač nebo pulzní blok může změnit svůj výstup jen tehdy, když jeho vlákno běží.

Pokud má projekt stránku E-Stop a **Reaction Mode** v **Unit Config > E-Stop** je `2. Execute Dedicated E-Stop Page`, PLC při aktivním E-Stopu vykonává jen tuto stránku.

## Nahrání

1. Nahrání spustí tlačítko **Upload Compiled Bytecode to PLC** na liště, příkaz **Communication > Upload to PLC...** nebo klávesa `Cmd+U`.
2. Poprvé se otevře okno **Communication Settings** (nastavení komunikace). V něm se vybere záložka použitého připojení, vyplní se pole a nastavení se potvrdí tlačítkem **OK**. Typ připojení a hodnoty k vyplnění (port, IP adresa, heslo) popisuje příručka daného PLC. MaraFlow použije tu záložku, která byla otevřená při kliknutí na **OK**, a zapamatuje si ji pro další nahrávání. Později se mění přes **Communication > Communication Settings...**.
3. Okno **Uploading Program to PLC** ukazuje průběh. Když se zavře, PLC už běží s novým programem.

Pokud se MaraFlow k PLC nepřipojí, zobrazí chybu a zeptá se **Open Communication Settings?** Příčinou bývá nesprávný typ připojení, port nebo IP adresa, nebo chybné heslo.

Po připojení může MaraFlow také nabídnout nastavení hodin PLC podle času počítače nebo aktualizaci firmwaru PLC.

## Režim Watch (sledování)

Režim Watch ukazuje na stránkách projektu živé hodnoty z PLC, stejně jako [simulace](help:getting-started/simulate): tlusté vodiče pro `1` a hodnotu u každého výstupního pinu.

- **Communication > Upload and Watch...** (`Cmd+Shift+U`) nahraje program a pak spustí režim Watch.
- Tlačítko s brýlemi na liště (**Watch PLC Live Variables & Block Outputs**), **Communication > Watch PLC** nebo `Cmd+T` spustí režim Watch bez nahrání. Stejným způsobem se režim Watch opět ukončí.

Watch přiřazuje hodnoty k právě otevřenému projektu. Pokud v PLC běží jiná verze programu, je nutné ho nejdřív nahrát. Jinak budou hodnoty špatně.

V režimu Watch kliknutí na Visual Button nebo na blok Vars, například `BoolVar`, zapíše novou hodnotu do PLC. Úprava stránky FBD režim Watch ukončí.
