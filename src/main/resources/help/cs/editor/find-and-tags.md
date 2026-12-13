---
title: Hledání, křížové odkazy a tagy
tags: [hledat, nahradit, hledání, křížové odkazy, použití, tagy, přejmenovat]
level: reference
see: [editor/problems, editor/shortcuts, editor/batch-edit]
---

# Hledání, křížové odkazy a tagy

## Hledat v projektu

**Edit > Find in Project** prohledá všechny stránky najednou: názvy bloků, popisy, hodnoty parametrů, konstanty na nezapojených vstupech, názvy sítí, texty na plátně, operandy a komentáře v ladderu, kód ST, popisy tagů, kanály osciloskopu a mapu Modbus.

Zaškrtávací pole pod políčky omezí hledání na názvy, operandy, komentáře a texty nebo kód ST. **Current Page** hledá jen na aktuální stránce. S volbou **Regex** může náhrada používat skupiny jako `$1`.

**Replace** nahradí vybrané řádky, **Replace All** všechny. Šedé řádky zde změnit nelze: názvy bloků a tagů se mění přejmenováním a parametry, které mění piny bloku, ve vlastnostech bloku. Jedno nahrazení je jeden krok zpět, i když zasáhne více stránek.

Dvojklik na řádek nebo `Enter` na něj skočí.

## Křížové odkazy

**Project > Cross Reference** vypíše každý tag, registr, paměťový bit, pin desky a blok s místy, která ho čtou, zapisují nebo deklarují. Zapisuje cívka v ladderu, přiřazení v ST, výstupní blok a blok WriteReg; čtou kontakty, výrazy v ST, vstupní bloky a vodiče. Kanály osciloskopu jsou uvedeny jako Monitor, zápisy přes Modbus jako External.

Pin desky sdružuje všechny své názvy, takže `DO4` a `PWM4` jsou společně pod `DIO4`.

**Rename** přejmenuje tag nebo registr ve všech operandech i v kódu ST; komentáře a řetězce nechá být.

Volba **Find Usages** v nabídce pravého tlačítka na bloku otevře seznam rovnou na tomto bloku.

## Tagy

**Project > Tags** upravuje tabulku tagů: název, typ a popis, s počtem čtení a zápisů. Přejmenování tagu v tabulce přejmenuje všechna jeho použití. Nepoužité tagy jsou šedé.
