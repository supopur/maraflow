---
title: Osciloskop
tags: [scope, oscilloscope, trigger, cursor, simulation, watch, csv]
level: reference
see: [getting-started/simulate, editor/batch-edit, editor/shortcuts]
---

# Osciloskop

Osciloskop (Scope) zaznamenává piny, proměnné ST, tagy a I/O registry při simulaci a ve Watch režimu. Všechny kanály sdílejí jednu časovou osu a vzorkují se po každé smyčce simulátoru, přibližně každých 5 ms simulačního času. Seznam kanálů, panely, časová základna a trigger se ukládají do projektu. Naměřená data ne.

## Kanály

- Z canvasu: pravé tlačítko na pin a **Add to Scope**, nebo výběr bloků a **Edit Selected > Add Outputs to Scope**.
- Ze Scope: **Add...** otevře seznam všech signálů projektu s filtrem. `Mezerník` přepne vybrané řádky.
- Z **Edit Blocks > Pins**: sloupec Scope.
- Tabulka kanálů ukazuje poslední hodnotu a pro viditelný úsek nebo úsek mezi kurzory Min, Max a Mean.
- Dvojklik na název kanálu mění barvu. Pravé tlačítko nabízí panel, viditelnost, zdroj triggeru a odebrání.
- Přejmenování bloku zachová jeho kanály i naměřená data.

## Panely

Kanály BOOL jdou do digitálních řádků, číselné do analogového panelu 1. Nad sebou mohou být až čtyři analogové panely, každý s vlastní osou Y. Měřítko panelu je Auto nebo Fixed. Ctrl+kolečko nebo tažení v ose Y přepne panel na Fixed. **Fit** vrátí všechny panely na Auto.

Průběhy INT a LONG se kreslí schodovitě, FLOAT jako čára. Když na jeden sloupec pixelů připadá mnoho vzorků, kreslí se jejich minimum i maximum, takže krátké špičky jsou vidět při každém zoomu.

## Časová základna

**Time/div** nastavuje viditelné okno jako deset dílků. Lze zadat libovolnou hodnotu, například `250 ms` nebo `1.5 s`.

| Vstup | Akce |
|---|---|
| Kolečko | Zoom času kolem myši |
| Shift+kolečko | Posun v čase |
| Ctrl+kolečko, kolečko nad osou Y | Zoom osy Y panelu |
| Tažení | Posun v čase |
| Tažení v ose Y | Posun osy Y panelu |
| Shift+tažení | Zoom na obdélník |
| Dvojklik, `Home` | Zobrazit všechna data |
| `End`, **Follow** | Návrat na živá data |

Posun nebo zoom vypne Follow. Záznam běží dál; **Follow** skočí zpět na živá data.

## Sběr dat a trigger

| Režim | Chování |
|---|---|
| Roll | Průběžné zobrazení nejnovějších dat |
| Auto | Zobrazuje spuštěné snímky; bez triggeru během jednoho okna roluje |
| Normal | Drží poslední spuštěný snímek a čeká na další |
| Single | Zachytí jeden snímek a zastaví |

Trigger porovnává zdrojový kanál s hodnotou **Level** na hraně Rising, Falling nebo Either. Čas průchodu se interpoluje mezi vzorky. **Pre** je podíl okna před bodem triggeru. V grafu se úroveň nastavuje tažením trojúhelníku na pravém okraji panelu zdroje a pozice tažením značky nahoře. V režimech s triggerem je časová osa vztažená k triggeru.

**Stop** zastaví záznam, **Run** ho obnoví, **Single** připraví jeden záchyt, **Clear** smaže všechny vzorky. Hloubka historie se nastavuje v **Options > Settings** jako počet vzorků na kanál.

## Kurzory

**Cursors** nebo `C` zobrazí kurzory A a B. Táhnou se myší, nebo pravým tlačítkem v grafu **Cursor A Here** a **Cursor B Here**. Odečet ukazuje A, B, dt a 1/dt. Při triggeru se časy kurzorů počítají od bodu triggeru, takže kurzory zůstávají na místě snímek od snímku. Tabulka kanálů ukazuje hodnotu v A, v B a rozdíl, a Min, Max a Mean mezi kurzory.

## Export

**Export** zapíše CSV viditelného úseku, celé historie nebo úseku mezi kurzory, jeden sloupec na kanál. Čas je v sekundách, vztažený k triggeru, pokud je zobrazen. **Copy Image** a **Save Image** vytvoří PNG grafu.

## Klávesy

Při fokusu v grafu: `Mezerník` Run nebo Stop, `S` Single, `C` kurzory, `Home` fit, `End` follow, `+` a `-` zoom, `Vlevo` a `Vpravo` posun.
