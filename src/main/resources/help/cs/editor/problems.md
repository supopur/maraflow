---
title: Problémy
tags: [problémy, chyby, varování, diagnostika, piny, i2c, konflikt]
level: reference
see: [editor/fbd-canvas, editor/batch-edit, editor/shortcuts]
---

# Problémy

MaraFlow kontroluje projekt průběžně při úpravách. Počet chyb a varování je vpravo na panelu nástrojů; kliknutím na něj nebo přes **Window > Problems** otevřete seznam.

Dvojklik na řádek nebo `Enter` skočí na blok, prvek žebříčku nebo řádek ST. Pokud se řádek týká více bloků, najdete je všechny v nabídce pravého tlačítka. Bloky s problémem mají v pravém horním rohu odznak; po najetí myší se zobrazí zpráva.

Překlad klávesou `F7` přidá stejná zjištění do výpisu překladu.

## Co se kontroluje

| Kategorie | Závažnost | Zjištění |
|---|---|---|
| Parameters | Chyba | Hodnota je mimo rozsah nebo není z povolených možností |
| Pins | Chyba | Dva bloky nebo cívka v LD používají jeden pin a aspoň jeden ho budí |
| Names | Chyba | Dva bloky na stránce mají stejné jméno |
| Wiring | Chyba | Vodič končí na pinu, který blok už nemá |
| Structured Text | Chyba | Syntaktická nebo typová chyba na stránce ST |
| Hardware | Chyba | Více PID regulátorů, os krokových motorů, enkodérů nebo klouzavých průměrů, než PLC zvládne |
| Hardware | Varování | Druhý budič displeje CH455G nebo druhý blok E-Stop |
| Hardware | Varování | Enkodér s hardwarovým čítáním na jiných vstupech než 4 a 5 nebo 9 a 10 |
| I2C | Chyba | Různá čidla na stejné I2C adrese |
| I2C | Varování | Stejné čidlo čtené dvěma bloky nebo přímý přístup I2C na adresu čidla |
| 1-Wire | Varování | Dva bloky čtou stejné DS18B20 |
| Interrupts | Chyba | Dva vstupy sdílejí jednu linku přerušení na čipu, nebo jeden vstup s různým nastavením |
| Interrupts | Varování | Dva bloky přerušení snímají jeden vstup a sdílejí jeho západku |
| Registers | Varování | Více bloků zapisuje stejný registr |
| Modbus | Varování | Více bloků zapisuje stejný registr stejného slave |
| Ladder | Varování | Více normálních cívek zapisuje stejný operand |

Více čidel DS18B20 smí sdílet jeden pin 1-Wire; je to sběrnice, ne konflikt.
