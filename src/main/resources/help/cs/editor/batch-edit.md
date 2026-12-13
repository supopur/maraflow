---
title: Hromadná úprava bloků
tags: [batch, edit, selection, thread, order, rename, pins, constants]
level: reference
see: [editor/fbd-canvas, concepts/execution-order, editor/scope, editor/shortcuts]
---

# Hromadná úprava bloků

## Menu canvasu

Menu se otevře pravým tlačítkem na canvasu nebo na vybraném bloku. Při výběru více bloků menu pracuje s celým výběrem.

**Edit Selected** obsahuje:

- **Blocks...** a **Pins...** otevřou tabulku úprav.
- **Thread** přesune výběr do jiného vlákna PLC. U každé položky je počet vybraných bloků, které v něm už běží.
- **Header Color** nastaví barvu hlavičky.
- **Renumber Order...** přečísluje pořadí vykonávání od zadaného začátku s krokem, seřazené shora dolů, zdola nahoru, zleva doprava, zprava doleva nebo podle současného pořadí.
- **Add Outputs to Scope** a **Remove from Scope**.

## Tabulka úprav

`Ctrl+E` otevře tabulku pro aktuální výběr. **Show** přepíná mezi vybranými bloky a všemi bloky na stránce. Seznam **Block types** filtruje řádky podle typu, **Filter** hledá text ve všech sloupcích.

Změny se nejdřív jen připraví. Upravené buňky jsou tučně na žlutém pozadí, neplatné názvy červeně. **Apply** zapíše všechny změny jako jeden krok zpět, **OK** zapíše a zavře, **Revert** připravené změny zahodí.

### Bloky

Name, Thread, Order, Color, Description a sloupec pro každý parametr zobrazených typů bloků. Buňka parametru nabízí všechny hodnoty, které parametr v projektu už má. Změna InputCount, OutputCount, DataType, Channel a podobných parametrů přestaví piny stejně jako dialog vlastností; vodiče k odebraným pinům se smažou.

### Piny

Všechny piny zobrazených bloků i s připojením. Konstanty lze měnit na nepřipojených vstupech, Negated na pinech BOOL a sloupec Scope přidá nebo odebere pin z osciloskopu. Filtr podle směru a podle připojení.

## Úprava více řádků

- Při výběru více řádků se hodnota upravené buňky zapíše do stejného sloupce všech vybraných řádků.
- Úprava názvu u více řádků je přejmenuje v pořadí tabulky. `#` v názvu se nahradí 1, 2, 3; bez `#` se číslo připojí na konec. `Motor#_Run` dá `Motor1_Run`, `Motor2_Run`.
- Pravé tlačítko na řádcích nabízí Thread, Color, **Renumber Order...** a **Rename with Pattern...**.
- `Ctrl+C` zkopíruje vybrané buňky jako text oddělený tabulátory. `Ctrl+V` je vloží na vybranou buňku. Jedna zkopírovaná hodnota vyplní celý výběr, jeden zkopírovaný řádek vyplní každý vybraný řádek. **Copy Table** zkopíruje zobrazenou tabulku i s hlavičkou.
- `Delete` vrátí vybrané buňky na původní hodnotu.
- **Select on Canvas** vybere na canvasu bloky vybraných řádků.
