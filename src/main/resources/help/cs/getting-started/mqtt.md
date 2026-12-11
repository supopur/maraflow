---
title: MQTT publisher
tags: [mqtt, broker, telemetry, iot, ethernet, unit-config]
level: intermediate
see: [getting-started/unit-config, getting-started/rs485-and-modbus, getting-started/upload]
---

# MQTT publisher

PLC **Duino - S** umí posílat hodnoty na MQTT broker (Mosquitto, EMQX, doplněk Home Assistant), odkud si je přečte Node-RED, Grafana nebo SCADA. Program se nemění: hodnoty se vybírají v **Unit Config -> MQTT Publisher**.

Jednotka musí být v režimu **Ethernet**. Publisher používá MQTT 3.1.1 přes nešifrované TCP (port `1883`) s QoS 0, proto ho provozujte v důvěryhodné síti. Ke cloudovému brokeru s TLS se připojte přes místní broker v režimu bridge.

## Témata a obsah zpráv

Každá hodnota má vlastní téma:

`<základní téma>/<jméno jednotky>/<název tématu>`

Například základní téma `plc`, jméno jednotky `kotel` a název `teplota` dají `plc/kotel/teplota`. Řádek bez názvu použije druh a index cíle, např. `di3`, `f12`.

Obsah zprávy je prostý text:

- logické hodnoty (DI, DO, sloty BOOL): `0` nebo `1`
- celá čísla (surové hodnoty AI, AO, sloty INT): desítkově, např. `2048`
- reálná čísla (sloty FLOAT): s počtem desetinných míst podle řádku, např. `23.46`

PLC navíc udržuje trvalé (retained) téma `<základní téma>/<jméno jednotky>/status`. Během spojení obsahuje `online`. Když PLC zmizí, broker ho přepne na `offline` (Last Will).

## Nastavení připojení

| Pole | Význam |
| --- | --- |
| Broker Host / Port | Jméno nebo IPv4 adresa brokeru, výchozí port `1883`. |
| Username / Password | U brokeru bez ověřování nechte prázdné. Heslo se ukládá jen v jednotce, nikdy do souboru projektu, a nikdy se nečte zpět. Prázdné pole zachová uložené heslo. |
| Client ID | Prázdné = `<jméno jednotky>-<poslední 3 bajty MAC>`, takže se dvě jednotky se stejným jménem navzájem neodpojují. |
| Base Topic | Začátek všech témat, výchozí `plc`. |
| Keep-Alive | Interval MQTT pingů v sekundách, když se nic neposílá, výchozí `60`. |

## Kdy se hodnoty posílají

**Publish Trigger** nabízí:

- **Interval:** všechny hodnoty mapy každých **Interval (ms)**.
- **On change:** hodnota se pošle, když se změní aspoň o **Deadband** (`0` = jakákoli změna). Logické hodnoty se posílají při každé změně. **Min. Gap (ms)** omezuje, jak často se smí poslat jeden řádek, aby kmitající vstup nezahltil broker.
- **Interval + on change:** obojí.

Po každém (opětovném) připojení a po každé změně mapy se pošlou všechny hodnoty. Zaškrtněte **Retain**, aby dashboard, který se přihlásí později, dostal poslední hodnotu hned.

## Mapa publikování

Přidejte až 32 řádků. **PLC Target** přijímá stejné odkazy jako Modbus Slave Map: `DI3`, `DO5`, `AI0`, `AO1`, sloty VM `BOOL:N` / `INT:N` / `FLOAT:N`, registry a piny bloků, např. `Tmr1.ET`. Piny bloků se překládají na sloty VM aktuálního programu, proto se mapa posílá znovu při každém nahrání programu.

Sloupec **Full Topic** ukazuje téma přesně tak, jak ho sestaví PLC.

## Kontrola spojení

Otevřete **Unit Config** při připojení k jednotce. Karta MQTT Publisher ukazuje aktuální stav (připojeno, opakování s důvodem, počet odeslaných zpráv). Tlačítkem **Refresh** ho obnovíte. Zprávy na PC uvidíte příkazem:

```
mosquitto_sub -h <broker> -t 'plc/#' -v
```
