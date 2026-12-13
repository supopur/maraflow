---
title: Simulating a Program
tags: [simulation, debug, scope, live, speed, beginner]
level: beginner
see: [getting-started/first-latch, getting-started/upload, editor/scope, editor/fbd-canvas, editor/shortcuts]
---

# Simulating a Program

MaraFlow can run the FBD, LD and ST pages of a project on the computer, without a PLC. The simulation tests the logic before it is uploaded.

## Start, pause and stop

| Action | Toolbar button | Menu | Key |
| --- | --- | --- | --- |
| Start | **Play Simulation** | **Simulation > Start** | `F5` |
| Pause | **Pause Simulation** (the same button while running) | **Simulation > Pause** | `F6` |
| Stop | **Halt / Stop Simulation** | **Simulation > Stop** | `Shift+F5` |

Pause freezes all values. **Resume Simulation** continues.

An edit on an FBD or LD page, such as moving a block, drawing a wire or changing a block's properties, stops the simulation.

## Simulation speed

The speed box on the toolbar (**Global Simulation Speed Multiplier**) sets how fast simulated time runs. It offers `0.01x` to `3600x (1h/s)` and **Max Speed**; the default is `1x (Real-time)`. A slower speed shows fast changes step by step. A faster one helps with long timers: at `60x (1m/s)` one minute passes every second.

## Reading the values

While the simulation runs:

- A `BOOL` wire carrying `1` is drawn thick.
- Every output pin shows its current value in brackets, such as `(1)` or `(42)`. Hovering over it shows the full name and value.
- **Add to Scope** in the context menu of a pin follows its value over time. More in [Scope](help:editor/scope).

## Changing inputs

The simulation has no real switches, so the inputs are set on the canvas:

- **Input blocks (`IREF`):** a click on a digital input such as `DI2` switches it between `0` and `1`. A click on an analog input such as `AI0` asks for its value. This works only in simulation; while watching a real PLC, its inputs come from the wiring.
- **Visual Button:** drawn with the **Visual Button Tool** on the toolbar and bound to a free `BOOL` input pin or a `BoolVar`. While the simulation runs, a click operates it. A `Momentary (Push)` button gives `1` while it is held, a `Toggle (Switch)` button changes state on each click. Details: [Visual Buttons and Pin Drivers](help:editor/fbd-canvas#visual-buttons-and-pin-drivers).
- **Vars blocks** (`BoolVar`, `IntVar`, `LongVar`, `FloatVar`): a click on the block sets them. With **Input Mode** `Switch` the click changes the value; with `Slider` or `Dialog` a value is entered.
- **Sensor blocks** (such as `TMP75`, `BME280`, `SHT40`, `DS18B20Read`): a click on the block sets the simulated readings.

If Safety PLC mode is on, the mushroom button on the toolbar (**Emergency Stop**) trips and releases the E-Stop.

The same live view appears in Watch mode, with the values coming from the real PLC. More in [Compiling and Uploading](help:getting-started/upload).
