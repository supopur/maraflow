---
title: ReadReg (Read Virtual Register)
tags: [register, variable, global, tag, retentive, eeprom]
level: reference
see: [blocks/Main.Execution.WriteReg, concepts/execution-order]
---

`Main.Execution.ReadReg` outputs the value of a virtual register on `Out`. A virtual register is a named global variable that [WriteReg](help:blocks/Main.Execution.WriteReg) blocks, ladder operands and Structured Text can write. It picks up a value on another page or in another thread without a wire drawn across the program.

{{auto:image}}

## Registers

- **Register** in Block Properties selects the register (default `REG_0`). A ReadReg and a WriteReg pair up by this name; names are not case sensitive. The list offers `REG_0..REG_15` and all names used in the project, and a new one can be typed.
- There is no fixed number of registers, and any number of ReadReg blocks may read the same register.
- The reader and the writers of one register need the same **Data Type**.
- A register that nobody writes reads `0`.

## When the value is read

**Trigger Mode** selects when `Out` is updated:

- `Continuous While En` (default): `Out` copies the register in every scan while `En = 1`.
- `Rising Edge of En`: `Out` copies the register once, in the scan where `En` changes from `0` to `1`, and then holds it. This takes a snapshot.

With `En = 0` (or between rising edges) `Out` keeps its last value.

Blocks run in execution order. If the ReadReg runs before the WriteReg of the same register in the same thread, it sees the value from the previous scan. A register written in another thread shows the latest value written there; a fast thread can update it several times between two scans of a slow thread. More in [Threads and Execution Order](help:concepts/execution-order).

## Retentive in EEPROM

With **Retentive in EEPROM** set to `Yes`, each read first loads the retentive copy of the register (the value saved in EEPROM, restored at power-up) into the register, then outputs it. The EEPROM slot is the number in the register name (`REG_7` is slot `7`, valid slots `0..63`).

The WriteReg blocks of the register need the option as well. A retentive ReadReg overwrites the register with the retentive copy on every read, so writes from non-retentive WriteReg blocks would be lost.

## Example

The 100 ms thread reads a speed setpoint that a fast thread or another page writes to `REG_0`, limits it and sends it to the frequency inverter.

```fbd
block rd  Main.Execution.ReadReg    at 1,3  name=GetSetpoint
block lim Math.Clamp                at 15,2 name=SpeedLimit { Min=0 Max=1500 }
block vfd Comm.ModbusRTU.MbRtuWrite at 29,1 name=VfdSpeed
wire rd.Out -> lim.In
wire lim.Y  -> vfd.Val
live rd.Out=1800 lim.Y=1500 vfd.Ok=1
caption "ReadReg uses REG_0. Out follows the register while En=1; the clamp limits 1800 to 1500 before it is written to the inverter."
```

{{auto:pins}}

{{auto:facts}}
