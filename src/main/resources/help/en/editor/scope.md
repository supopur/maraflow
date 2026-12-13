---
title: Scope
tags: [scope, oscilloscope, trigger, cursor, simulation, watch, csv]
level: reference
see: [getting-started/simulate, editor/batch-edit, editor/shortcuts]
---

# Scope

The Scope records pins, ST variables, tags and I/O registers during simulation and Watch mode. All channels share one timebase and are sampled after every engine loop, about every 5 ms of simulation time. The channel list, panes, time base and trigger are saved in the project file. Recorded samples are not.

## Channels

- Adding from the canvas: **Add to Scope** in a pin's right-click menu, or **Edit Selected > Add Outputs to Scope** for selected blocks.
- Adding from the Scope: **Add...** opens a filterable list of every signal in the project. `Space` toggles the selected rows.
- Adding from **Edit Blocks > Pins**: the Scope column.
- The channel table shows the latest value and, for the visible range or the range between cursors, Min, Max and Mean.
- Double-clicking a channel name changes its color. The right-click menu sets pane, visibility and trigger source, and removes the channel.
- Renaming a block keeps its channels and their recorded data.

## Panes

BOOL channels go to the digital lanes, numeric channels to analog pane 1. Up to four analog panes can be stacked; each has its own Y axis. A pane scale is Auto or Fixed. Ctrl+wheel or dragging in the Y axis gutter switches the pane to Fixed. **Fit** returns all panes to Auto.

INT and LONG traces are drawn as steps, FLOAT traces as lines. When a pixel column holds many samples, its minimum and maximum are both drawn, so short spikes stay visible at any zoom.

## Time Base

**Time/div** sets the visible window as ten divisions. Any value can be typed, for example `250 ms` or `1.5 s`.

| Input | Action |
|---|---|
| Wheel | Zoom time around the mouse |
| Shift+Wheel | Pan time |
| Ctrl+Wheel, Wheel over Y axis | Zoom Y of the pane |
| Drag | Pan time |
| Drag on Y axis | Pan Y of the pane |
| Shift+Drag | Zoom to rectangle |
| Double-click, `Home` | Fit all recorded data |
| `End`, **Follow** | Return to the live edge |

Panning or zooming leaves Follow. Recording continues; **Follow** jumps back to live data.

## Acquisition and Trigger

| Mode | Behavior |
|---|---|
| Roll | Continuous display of the newest data |
| Auto | Shows triggered frames; rolls when no trigger occurs within one window |
| Normal | Shows the last triggered frame and waits for the next one |
| Single | Captures one frame, then stops |

The trigger compares the source channel against **Level** on a Rising, Falling or Either edge. The crossing time is interpolated between samples. **Pre** is the share of the window before the trigger point. On the plot, dragging the triangle at the right edge of the source pane sets the level, and dragging the marker at the top sets the position. In triggered modes the time axis is relative to the trigger.

**Stop** halts recording, **Run** resumes it, **Single** arms one capture, **Clear** drops all samples. History depth is set in **Options > Settings**, as samples per channel.

## Cursors

**Cursors** or `C` shows cursors A and B. They can be dragged, or placed with **Cursor A Here** or **Cursor B Here** in the plot's right-click menu. The readout shows A, B, dt and 1/dt. With a trigger the cursor times count from the trigger point, so the cursors stay put from frame to frame. The channel table shows each value at A, at B and the difference, and Min, Max and Mean between the cursors.

## Export

**Export** writes CSV for the visible range, the whole history or the range between cursors, with one column per channel. Time is in seconds, relative to the trigger when one is shown. **Copy Image** and **Save Image** produce a PNG of the plot.

## Keys

With the plot focused: `Space` Run or Stop, `S` Single, `C` cursors, `Home` fit, `End` follow, `+` and `-` zoom, `Left` and `Right` pan.
