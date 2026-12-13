---
title: Odesílání do MQTT (MQTT Publisher)
tags: [mqtt, broker, telemetry, iot, ethernet, unit-config]
level: intermediate
see: [getting-started/unit-config, getting-started/rs485-and-modbus, getting-started/upload]
---

# Odesílání do MQTT (MQTT Publisher)

**Duino - S** umí publikovat hodnoty z PLC do brokeru MQTT, například Mosquitto, EMQX nebo doplňku Home Assistant. Odtud je pak mohou číst Node-RED, Grafana nebo systém SCADA. Program se nemění: hodnoty se vybírají v **Unit Config > MQTT Publisher**.

- MQTT funguje jen v režimu **Ethernet**.
- PLC hodnoty jen publikuje. Příkazy přes MQTT nepřijímá.
- Používá MQTT 3.1.1 přes obyčejné TCP s QoS 0, bez šifrování, a patří proto jen do důvěryhodné sítě. Připojení ke cloudovému brokeru přes TLS zajistí most (bridge) přes lokální broker.

## Nastavení

1. V okně **Communication > Unit Config...** se otevře záložka **MQTT Publisher**.
2. Zaškrtne se **Enable MQTT Publisher** a vyplní se alespoň **Broker Host**.
3. Do **Publish Map** se přidají hodnoty k publikování (viz níže).
4. Tlačítko **Write to Unit** nastavení zapíše do PLC.

## Nastavení připojení

| Pole | Význam |
| --- | --- |
| **Broker Host:** / **Port:** | Název počítače nebo adresa IPv4 brokeru. Výchozí port `1883`. |
| **Username:** / **Password:** | U brokerů bez přihlašování zůstávají prázdné. Heslo si ukládá PLC. MaraFlow ho nikdy nečte zpět a neukládá ho do souboru projektu. Prázdné pole **Password** uložené heslo nemění. Zaškrtnutí **Clear stored password** ho odstraní. |
| **Client ID:** | Když je pole prázdné, použije se `<unit name>-<poslední 3 bajty MAC>`. Tak se od sebe odliší i dvě jednotky se stejným názvem. |
| **Base Topic:** | První část každého topicu, výchozí `plc`. |
| **Keep-Alive (s):** | Počet sekund mezi pingy MQTT, když se nic neposílá, výchozí `60`. |

## Kdy se hodnoty odesílají

**Publish Trigger:** vybírá jednu z možností:

- `Interval`: všechny hodnoty z mapy každých **Interval (ms):** (výchozí `5000`).
- `On change`: hodnota se pošle, když se změní alespoň o svůj **Deadband** (necitlivost). `0`, zobrazené jako `any change`, posílá každou změnu. **Min. Gap (ms):** (výchozí `200`) je nejkratší doba mezi dvěma zprávami jednoho řádku. Kmitající vstup tak nezahltí broker.
- `Interval + on change` (výchozí): obojí současně.

Po každém připojení a po každé změně mapy pošle PLC všechny hodnoty jednou. Zaškrtnuté **Retain** u řádku zajistí, že dashboard, který se přihlásí k odběru později, dostane poslední hodnotu hned.

## Mapa publikování (Publish Map)

Každou hodnotu přidá tlačítko **+ Add Value**, nejvýše 32 hodnot. Sloupce jsou:

- **PLC Target:** stejné odkazy jako v [Modbus Slave Map](help:getting-started/rs485-and-modbus#modbus-slave-map): `DI3`, `DO5`, `AI0`, `AO1`, sloty VM `BOOL:N` / `INT:N` / `FLOAT:N`, markery, registry a piny bloků, například `Tmr1.ET`.
- **Topic Name:** poslední část topicu, nejvýše 22 znaků.
- **Retain:** broker si ponechá poslední hodnotu.
- **Deadband:** viz výše.
- **Decimals:** počet desetinných míst pro hodnoty `FLOAT` (`0` až `6`).
- **Full Topic:** topic přesně tak, jak ho PLC sestaví.

Piny bloků se převádějí na sloty VM aktuálního programu, proto MaraFlow posílá mapu znovu při každém nahrání.

## Topicy a obsah zpráv

Každá hodnota jde do vlastního topicu (tématu):

`<base topic>/<unit name>/<topic name>`

Například base topic `plc`, název jednotky `boiler` a topic name `temp` dají `plc/boiler/temp`. Řádek bez topic name použije druh a číslo svého cíle, například `di3` nebo `f12`. Piny bloků by měly mít vlastní topic name: číslo jejich slotu se při změně programu může změnit.

Obsah zpráv (payload) je prostý text:

- logické hodnoty (`DI`, `DO`, sloty `BOOL`): `0` nebo `1`
- celá čísla (surové hodnoty `AI`, `AO`, sloty `INT`): desítkově, například `2048`
- desetinná čísla (sloty `FLOAT`): s počtem desetinných míst podle řádku, například `23.46`

PLC navíc udržuje topic `<base topic>/<unit name>/status` s příznakem retain. Dokud je PLC připojené, obsahuje `online`. Když PLC zmizí, broker ho nastaví na `offline` (Last Will).

Analogové vstupy mají trochu šumu. Pokud je deadband řádku `AI` menší než šum, PLC posílá hodnotu pořád. Pomůže větší deadband, například `30`.

## Kontrola připojení

Když je MaraFlow k jednotce připojený, ukazuje záložka **MQTT Publisher** v **Unit Config** **Unit status:** (například `Connected`, nebo `Retrying after error` s důvodem) a počet zpráv odeslaných od startu. Tlačítko **Refresh** údaje obnoví.

Zprávy se dají sledovat na počítači s nástroji Mosquitto:

```
mosquitto_sub -h <broker> -t 'plc/#' -v
```
