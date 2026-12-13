---
title: Konfigurace jednotky (Unit Config)
tags: [unit-config, station-id, ethernet, dhcp, static-ip, rs485, password, boot, estop]
level: beginner
see: [getting-started/upload, getting-started/rs485-and-modbus, getting-started/mqtt, blocks/Main.Safety.EStop]
---

# Konfigurace jednotky (Unit Config)

**Unit Config** obsahuje nastavení, která jsou uložená přímo v PLC: jeho název, síťovou adresu, port RS-485, stavové výstupy, chování po zapnutí a heslo. PLC si je pamatuje i po vypnutí napájení.

## Otevření, změna, zápis

1. Okno se otevře příkazem **Communication > Unit Config...** nebo tlačítkem s ozubeným kolem na liště (**Unit Config**).
2. MaraFlow se připojí k PLC podle nastavení v Communication Settings (viz [Kompilace a nahrání](help:getting-started/upload)) a načte jeho aktuální nastavení. Okno se otevře, jen když připojení funguje. Jeho název je **Unit Config (Connected)**.
3. Po úpravách se nastavení zapíše tlačítkem **Write to Unit** a PLC ho okamžitě uloží. **Cancel** zavře okno beze změn.

MaraFlow ukládá nastavení také do souboru projektu, kromě hesel.

Po změně IP adresy, portu, přenosové rychlosti nebo Station ID, přes které se MaraFlow připojuje, je nutné stejnou změnu udělat i v **Communication > Communication Settings...**. Jinak se další připojení nepovede.

## Záložky

| Záložka | Obsah |
| --- | --- |
| **Unit Config** | Nastavení popsaná níže. |
| **Modbus Slave Map** | Hodnoty, které PLC nabízí jako slave Modbus RTU. Viz [Modbus Slave Map](help:getting-started/rs485-and-modbus#modbus-slave-map). |
| **MQTT Publisher** | Hodnoty, které PLC posílá do brokeru MQTT. Viz [MQTT Publisher](help:getting-started/mqtt). |
| **E-Stop** | Vstupy a reakce E-Stopu (nouzového zastavení). Zobrazí se, když je otevřený projekt. Tato nastavení jsou součástí programu, takže začnou platit po dalším nahrání. |
| **Diagnostics & Actions** | Model, verze firmwaru, stav programu, počet cyklů, poslední chyba a hodiny PLC. Tlačítka **Refresh**, **Stop VM**, **Clear Fault**, **Reset E-Stop** a **Sync RTC Now**. |

## Název a adresa (Hardware & Identity)

- **Unit Name:** nejvýše 15 znaků. Nové PLC se jmenuje `duinos`. Každé PLC v jedné síti má mít jiný název. PLC používá název i v síti: malými písmeny, mezery a `_` nahradí znakem `-` a ostatní znaky (například písmena s diakritikou) vynechá. Z názvu `Linka 2` tak vznikne `linka-2.local`. Název je také součástí topiců MQTT.
- **Station ID:** `1` až `247`, výchozí `1`. Adresa PLC na sběrnici RS-485. V režimu `MaraProt v1` ji používá MaraFlow, v režimu `Modbus RTU Slave` master Modbus. Přes USB a Ethernet na ní nezáleží.

## Síť (Network / IP Configuration)

Tato nastavení se používají v režimu Ethernet.

- **IP Mode:** `Static IP` nebo `DHCP`. Nové PLC používá `Static IP` s **Static IPv4** `192.168.1.77`, **Subnet Mask** `255.255.255.0` a **Gateway** `192.168.1.1`. Při `DHCP` přidělí adresu síť a PLC je pak dostupné pod svým názvem, například `duinos.local`.
- **MaraProt TCP Port:** port, ke kterému se MaraFlow připojuje, výchozí `5020`.
- **Enable NTP Clock Sync** a **NTP Server:** PLC si nastavuje hodiny podle časového serveru. Ve výchozím stavu vypnuto. Výchozí server `pool.ntp.org` je na internetu, takže PLC potřebuje správnou bránu a přístup k internetu.

## Sběrnice RS-485 (RS-485 / Serial Bus Configuration)

- **RS-485 Mode:** `MaraProt v1` (výchozí, MaraFlow se připojuje přes RS-485), `Modbus RTU Master` nebo `Modbus RTU Slave`. Viz [RS-485 a Modbus RTU](help:getting-started/rs485-and-modbus).
- **RS-485 Baud Rate:** `9600` až `921600`, výchozí `115200`. Formát je vždy 8 datových bitů, bez parity, 1 stop bit (8N1).

## Stavové výstupy, start a zabezpečení (Status Outputs, Boot & Security)

- **RUN Output**, **FAULT Output**, **E-STOP Output:** digitální výstup, který PLC zapne, když program běží, po chybě, nebo když je E-Stop aktivní. Výchozí `None`.
- **Power-On Boot Mode:** `Auto-Run` (výchozí) spustí program po zapnutí napájení. `Boot to STOP` ho nechá zastavený až do dalšího nahrání.
- **Access Password:** heslo PLC, nejvýše 10 znaků. Nové PLC má heslo `admin`.
- **Force Outputs to Safe State on STOP / Fault:** ve výchozím stavu zapnuto. Když se program zastaví, PLC vypne digitální výstupy a analogové výstupy nastaví na `0`. Výstupy RUN, FAULT a E-STOP fungují dál.

> **Pozor na Access Password.** MaraFlow neumí heslo z PLC přečíst. Pole ukazuje `admin` nebo heslo zadané dříve v této relaci. **Write to Unit** vždy zapíše to, co je v poli, takže při každém zápisu musí pole obsahovat platné heslo. Prázdné pole heslo odstraní a nahrát program pak může kdokoli. Po změně hesla se nové heslo zadá také jako **PLC Password** v Communication Settings.
