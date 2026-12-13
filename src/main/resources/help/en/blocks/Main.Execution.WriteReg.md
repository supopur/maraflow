---
title: WriteReg (Write Virtual Register)
tags: [register, variable, global, tag, retentive, eeprom]
level: reference
see: [blocks/Main.Execution.ReadReg, concepts/execution-order, blocks/Main.System.SystemCmd]
---

`Main.Execution.WriteReg` stores `In` in a virtual register. A virtual register is a named global variable of the program. Any [ReadReg](help:blocks/Main.Execution.ReadReg) block with the same name, on any page and in any thread, reads it back. Registers pass values between pages and threads without long wires, and keep a value through a power cycle.

{{auto:image}}

## Registers

- **Register** in Block Properties selects the register (default `REG_0`). The list offers `REG_0..REG_15` and every name already used in the project; a new name can also be typed. Names are not case sensitive.
- There is no fixed number of registers. Each distinct name is one variable.
- Ladder operands with the same name, and Structured Text code that uses the name without declaring it as a `VAR`, work on the same variable.
- All blocks that use one register need the same **Data Type**.
- A register starts at `0` after a download, a power cycle, or a stop from MaraFlow, unless it is retentive (described below).

## Writing

**Trigger Mode** selects when the block writes:

- `Continuous While En` (default): writes in every scan while `En = 1`.
- `Rising Edge of En`: writes once, in the scan where `En` changes from `0` to `1`. With `En` left unwired (constant `1`) this is the first scan only.

`Out` always shows the current value of the register, also while `En = 0`. It then reflects writes made by other blocks.

If several WriteReg blocks write the same register, the last one in execution order wins, and the project check warns about it.

## Retentive in EEPROM

With **Retentive in EEPROM** set to `Yes`, every write also updates a retentive copy that the PLC saves to EEPROM. The copy is written to EEPROM at most once every `5` s per register, so a change in the last seconds before a power loss can be lost; [SystemCmd](help:blocks/Main.System.SystemCmd) `FLUSH_RETENTIVE` saves at once.

- The EEPROM slot is the number in the register name: `REG_7` uses slot `7`. Valid slots are `0..63`. A name without digits uses slot `0`, and two names with the same number share a slot.
- After a power cycle the saved value comes back only through a ReadReg block of the same register that also has **Retentive in EEPROM** set to `Yes`.

## Example

A part counter on one page publishes its count in `REG_0`. A ReadReg on another page picks it up and shows it on the display.

```fbd
block sen IO.IREF                 at 1,4   channel=DI2 name=PartSensor
block cnt Main.Counters.CTU       at 11,1  name=PartCount { PV=100 }
block wr  Main.Execution.WriteReg at 25,1  name=PublishCount
block rd  Main.Execution.ReadReg  at 11,12 name=GetCount
block dsp IO.CH455G               at 25,11 name=Display { Dec=0 }
wire sen.Y  -> cnt.CU
wire cnt.CV -> wr.In
wire rd.Out -> dsp.Val
live cnt.CV=42 wr.Out=42 rd.Out=42 dsp.Act=1
caption "Both register blocks use REG_0. The lower chain can sit on another page or in another thread; the display shows 42."
```

{{auto:pins}}

{{auto:facts}}
