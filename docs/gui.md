# M6 - GUI

Package: `gui` (Swing, JDK only, no external libraries). The engines (M1 Tomasulo, M5 regular
pipeline) and the shared modules are used unchanged.

## Run it

From the `tomasulo-simulation` folder:

```powershell
.\run-gui.ps1
```

or double-click `run-gui.bat`. The script finds a JDK 21+ (JAVA_HOME, PATH, the JDK bundled
with the VS Code Java extension, or common install folders), compiles `src` into `build`, and
starts `gui.App`. Pass `-JavaHome 'C:\path\to\jdk'` to choose a JDK.

## Flow

1. **Architecture** - dropdown: Tomasulo or Regular pipeline (only one is active at a time).
2. **Program** - open a `.txt` file, load the course example, or type; checked live by the M3 parser.
3. **Latencies** - one value per instruction type the program uses (no defaults).
4. **Stations & buffers** (Tomasulo only) - FP add/sub, FP mul/div, integer stations, load and store buffers.
5. **Data cache** - total size, block size, hit latency, miss penalty (validated: block divides cache).
6. **Registers** - preload R1-R31 and F0-F31 (or load a `R3 = 396` style file).
7. **Memory** - preloaded with the 10 doubles required by the clarifications (addresses 0-79); editable.
8. **Review** - every value on one screen, each section with an Edit button; then *Start simulation*.

The wizard refuses to continue while a value is missing or invalid and says what is wrong.

## Simulator screen

- Transport: first, previous, play/pause (speed 0.5x-4x), next, **Show final cycle**; scrubber
  (red ticks = mispredictions, teal ticks = cache misses); keys Left/Right/Home/End/Space.
- **Overview**: events of the cycle, instruction queue, CDB, 2-bit predictor state, instruction
  status, reservation stations, load/store buffers (Tomasulo) or stage lanes, timing sequence
  table and instruction progress (pipeline).
- **Timing diagram**: rows = dynamic instructions, columns = cycles; hover for details, click a
  cycle number to jump; Ctrl+wheel or +/- to zoom.
- **Registers**, **Memory & cache** (memory as bytes plus their double/integer reading),
  **Program**.
- Values that changed since the previous cycle are highlighted in amber.

## Files

| File | Responsibility |
| --- | --- |
| `App.java` | Window, screen switching, background run with progress overlay. |
| `SetupWizard.java` | The eight setup steps, validation and review. |
| `SimSetup.java` | Everything the user entered; builds `SimulationConfig` / `PipelineConfig`. |
| `SimulationRunner.java` | Runs an engine to the end and records a `Snapshot` per cycle (limit: 1000 cycles). |
| `Snapshot.java` | What is shown for one cycle. |
| `SimulatorView.java` | Simulator screen, tabs and tables. |
| `TimingDiagram.java` | The timing diagram component. |
| `Theme.java`, `Ui.java` | Colors, fonts and the painted widget kit. |

## Tests

`tests/gui/GuiScreenshots.java` drives the real wizard (fills every field, presses Continue),
runs the simulation, steps through it and saves a PNG of each screen:

```powershell
javac -encoding UTF-8 -d build-tests (Get-ChildItem src, tests\gui -Recurse -Filter *.java).FullName
java -cp build-tests gui.GuiScreenshots screenshots tomasulo
java -cp build-tests gui.GuiScreenshots screenshots pipeline
```

`tests/gui/RunnerStress.java` checks that an infinite loop stops cleanly at the cycle limit.
