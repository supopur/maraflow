---
title: RS-485 a Modbus RTU
tags: [rs485, modbus, rtu, serial, wiring, slave, master, unit-config]
level: intermediate
see: [getting-started/unit-config, getting-started/upload, blocks/Comm.ModbusRTU.MbRtuRead, blocks/Comm.ModbusRTU.MbRtuWrite, editor/fbd-canvas]
---

# RS-485 a Modbus RTU

**Duino - S** má jeden port RS-485. RS-485 je dvouvodičová sběrnice, která propojí několik zařízení i na dlouhých kabelech. Port má vždy jen jednu úlohu. Tu určuje **RS-485 Mode** v [Unit Config](help:getting-started/unit-config):

| RS-485 Mode | Co port dělá |
| --- | --- |
| `MaraProt v1` (výchozí) | MaraFlow se přes RS-485 připojuje k nahrání programu, ke sledování a ke změně Unit Config. Na sběrnici může být několik PLC, každé s vlastním **Station ID**. |
| `Modbus RTU Master` | PLC čte a zapisuje hodnoty v jiných zařízeních, například v měničích, měřidlech nebo vzdálených I/O. Přenosy obstarávají bloky [MbRtuRead](help:blocks/Comm.ModbusRTU.MbRtuRead) a [MbRtuWrite](help:blocks/Comm.ModbusRTU.MbRtuWrite). |
| `Modbus RTU Slave` | Jiné zařízení (systém SCADA, panel HMI nebo jiné PLC) čte a zapisuje hodnoty v PLC. Hodnoty se vybírají v [Modbus Slave Map](#modbus-slave-map). |

USB a Ethernet fungují ve všech režimech. Když na portu běží Modbus, MaraFlow se připojuje přes USB nebo Ethernet. MaraFlow a Modbus nemohou sdílet jednu sběrnici, protože by se jejich zprávy srážely.

**RS-485 Baud Rate** (`9600` až `921600`, výchozí `115200`) musí být na všech zařízeních sběrnice stejná. PLC používá vždy 8 datových bitů, bez parity, 1 stop bit (8N1), takže i ostatní zařízení musí mít nastaveno 8N1.

## Zapojení

```diagram
layout bus
node PLC "Duino - S" sub="Modbus RTU Master" color=blue
node VFD "Měnič" sub="Slave ID 2" color=orange
node IO "Vzdálené I/O" sub="Slave ID 3" color=orange
node MTR "Elektroměr" sub="Slave ID 4" color=orange
caption "Jedna sběrnice Modbus RTU: PLC je master a každý slave má vlastní ID. Na každém konci kabelu je zakončovací rezistor 120 Ω."
```

- Na všech zařízeních se spojí **A s A** a **B s B**. Jeden kabel vede od zařízení k zařízení, bez hvězdy a bez dlouhých odboček.
- Zařízení, která nemají společnou zem napájení, se propojí také vodičem **GND**.
- Na oba konce kabelu patří rezistor **120 Ω** mezi A a B. Zařízení mezi nimi ho mít nesmějí.
- Pokud žádné zařízení neodpovídá, bývá chyba ve vodičích A a B: někteří výrobci je značí obráceně.

PLC přepíná port mezi vysíláním a příjmem samo.

## Připojení MaraFlow přes RS-485

Při **RS-485 Mode** `MaraProt v1` se k počítači připojí převodník USB/RS-485. Připojení se nastavuje v **Communication > Communication Settings...** na záložce **RS485 (Serial)**:

- **RS485 Port:** port převodníku.
- **Baud Rate:** hodnota **RS-485 Baud Rate** z PLC.
- **Framing / Parity:** `None (8N1)`.
- **Station Address:** **Station ID** PLC (výchozí `1`). Když je na sběrnici více PLC, určuje, se kterým MaraFlow komunikuje.

## Čtení hodnoty ze slave

1. V **Unit Config** se **RS-485 Mode** přepne na `Modbus RTU Master` a změna se zapíše tlačítkem **Write to Unit**.
2. Na stránku se vloží blok **MbRtuRead**. Po dvojkliku na blok se nastaví **Slave ID**, **Register Type** a **Register Address**. Adresa se počítá od `0`: když návod k zařízení uvádí holding registr `40101`, zadává se `100`.
3. Čtení řídí vstup `En`. Dokud je `En` rovno `1`, PLC hodnotu čte stále dokola. `Val` obsahuje poslední přečtenou hodnotu. `Ok` je `1`, když se poslední čtení povedlo. `Err` udává důvod, když se nepovedlo. Dokud je `En` rovno `0`, je `Ok` rovno `0`.

```fbd
block poll Main.Timers.PulseGen     at 4,1  name=PollTimer { THi=500 TLo=500 }
block rd   Comm.ModbusRTU.MbRtuRead at 18,1 name=ReadSlave2
block lamp IO.OREF                  at 33,4 channel=DO2
wire poll.Q -> rd.En
wire rd.Ok  -> lamp.X
caption "PulseGen povolí čtení ze slave 2 každou sekundu na 500 ms. DO2 sleduje Ok, takže kontrolka bliká, dokud slave odpovídá, a zůstane zhasnutá, když neodpovídá."
```

Zápis hodnoty stejným způsobem obstarává [MbRtuWrite](help:blocks/Comm.ModbusRTU.MbRtuWrite).

## Modbus Slave Map

Při **RS-485 Mode** `Modbus RTU Slave` odpovídá PLC masteru Modbus na svém **Station ID**. Podporuje funkční kódy `01`, `02`, `03`, `04`, `05`, `06`, `15` a `16`.

Hodnoty se vybírají v **Unit Config > Modbus Slave Map**. Každou hodnotu přidá tlačítko **+ Add Mapping**, nejvýše 64 hodnot. Každý řádek obsahuje:

- **Modbus Table:** jednu ze čtyř tabulek níže.
- **Address (0..65535):** adresa, na kterou se master ptá.
- **PLC Target:** vstup nebo výstup (`DI3`, `DO5`, `AI0`, `AO1`), marker `M0` až `M31`, registr `REG_0` až `REG_15`, slot VM (`BOOL:N`, `INT:N`, `FLOAT:N`) nebo pin bloku, například `Tmr1.ET`.
- **Read-Only:** po zaškrtnutí PLC zápisy od masteru odmítá.

| Modbus Table | Obsahuje | Master může |
| --- | --- | --- |
| `MCO - Modbus Coil` | jeden bit | číst a zapisovat |
| `MDI - Modbus Discrete Input` | jeden bit | číst |
| `MHR - Modbus Holding Register` | 16bitové číslo | číst a zapisovat |
| `MIR - Modbus Input Register` | 16bitové číslo | číst |

Registry obsahují celá čísla od `-32768` do `32767`. Cíl typu `FLOAT` přijde o desetinná místa: `23.7` se pošle jako `23`. Jedno desetinné místo se přenese tak, že program hodnotu vynásobí 10 a namapuje se výsledek.

Master, který se ptá na adresu, jež v mapě není, nebo zapisuje na adresu jen pro čtení, dostane výjimku Modbus `02` (Illegal Data Address).

Zapisovatelná položka (`MCO` nebo `MHR`) může ovládat vstupní pin bloku. Na tomto pinu pak nesmí být vodič. Plátno pin označí praporkem s adresou. Viz [Tlačítka na plátně a ovládání pinů](help:editor/fbd-canvas#visual-buttons-and-pin-drivers).

**Write to Unit** pošle mapu do PLC. Piny bloků se při změně programu přesouvají na nová místa v paměti, proto MaraFlow posílá mapu také při každém nahrání.

Maraview umí importovat soubor projektu MaraFlow a z této mapy si vytvoří své tagy Modbus.
