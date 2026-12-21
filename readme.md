# Tomasulo & Regular Pipeline Simulator

A Java (Swing) cycle-by-cycle GUI simulator for **CSEN 702: Microprocessors (Winter 2026)** at the German University in Cairo (GUC). It simulates both **Tomasulo's out-of-order algorithm** and a **5-stage in-order Regular Pipeline** with forwarding, configurable latencies, a byte-addressable big-endian data memory, a fully associative LRU data cache, address-clash handling, and 2-bit dynamic branch prediction.

Only one architecture runs at a time; the mode is selected in the setup wizard before starting a simulation.

---

## Table of Contents

- [Features & Course Requirements](#features--course-requirements)
- [Getting Started](#getting-started)
  - [Prerequisites](#prerequisites)
  - [Running the GUI](#running-the-gui)
  - [Running the CLI (Regular Pipeline)](#running-the-cli-regular-pipeline)
  - [Running the Tests](#running-the-tests)
- [GUI Workflow](#gui-workflow)
- [Supported MIPS Instructions](#supported-mips-instructions)
- [Architecture & Design Details](#architecture--design-details)
  - [Tomasulo Algorithm (`simulator.tomasulo`)](#tomasulo-algorithm-simulatortomasulo)
  - [Regular Pipeline (`simulator.pipeline`)](#regular-pipeline-simulatorpipeline)
  - [Data Cache & Memory (`simulator.memory`)](#data-cache--memory-simulatormemory)
  - [Operations & 2-Bit Branch Prediction (`simulator.operations`)](#operations--2-bit-branch-prediction-simulatoroperations)
- [Example Program & Preloaded Memory](#example-program--preloaded-memory)
- [Project Structure](#project-structure)
- [Detailed Module Documentation](#detailed-module-documentation)

---

## Features & Course Requirements

This implementation satisfies the **CSEN 702 Project Requirements** and **Updated Project Clarifications**:

| Requirement | Implementation |
| --- | --- |
| **Dual execution modes** | Toggle between **Tomasulo (Out-of-Order)** and **Regular Pipeline (In-Order)**; only one runs per session. |
| **Cycle-by-cycle GUI** | Interactive 8-step setup wizard, playback controls (first, previous, play/pause at `0.5x–4x`, next, jump to final cycle), scrubber with cache-miss and misprediction ticks, timing diagram, register files, cache, and memory views. |
| **MIPS assembly input** | Loads `.txt` files or typed assembly (with live parser validation), supports labels, loops, and `RAW`/`WAR`/`WAW` hazards. |
| **User-configurable parameters** | Execution latency per instruction type, reservation station / buffer counts, total cache size, block size, cache hit latency, cache miss penalty, and preloaded Integer (`R1–R31`) & FP (`F0–F31`) registers. |
| **All instructions enter Tomasulo** | Integer ALU ops and branches execute in dedicated **Integer reservation stations** (`I1, I2, ...`) alongside FP Add/Sub (`A1, ...`), FP Mul/Div (`M1, ...`), Load (`L1, ...`), and Store (`S1, ...`) buffers. |
| **Address clash handling** | Checks byte-range overlaps across older in-flight loads/stores (`RAW`/`WAR`/`WAW`) and prevents issuing conflicting memory operations under the lecture issue policy (Lecture 13, Part 2, Slide 25). |
| **2-bit dynamic branch prediction** | Initialized to `11` (predict taken) using the lecture state diagram without a Pattern History Table (single branch predictor state). No speculation is committed; mispredictions flush younger wrong-path instructions and redirect fetch. |
| **Common Data Bus (CDB) arbitration** | When multiple instructions are ready to publish on the CDB in the same cycle, the **oldest instruction** (lowest dynamic ID) wins. |
| **Byte-addressable memory & cache** | Big-endian byte array storing IEEE-754 binary representations (8 bytes per double); FP registers display decimal values. Fully associative data cache starting **empty**, LRU replacement, **write-through + write-allocate**. |
| **Preloaded memory** | Addresses `0–79` are preloaded by default in the GUI with the 10 required double-precision values: `[4.00, 2.00, 3.00, 6.00, 5.00, 10.00, 7.00, 8.00, 9.00, 9.00]`. |
| **Regular pipeline output** | Timing sequence table (`IF`, `ID`, `A1..`, `M1..`, `D1..`, `EX`, `MEM`, `WB`, `Stall`), forwarding, pipelined FP units (including `DIV.D`), structural hazard detection, and snapshots of registers, cache, and memory. |

---

## Getting Started

### Prerequisites

- **JDK 21 or newer** (JDK 25+ recommended). No Maven, Gradle, or external libraries are required — the project uses pure JDK and Swing.

### Running the GUI

From the repository root on Windows (PowerShell):

```powershell
.\run-gui.ps1
```

Or double-click `run-gui.bat`. The script automatically locates a JDK 21+ (`JAVA_HOME`, `PATH`, the VS Code Red Hat Java extension JDK, or standard install paths), compiles `src/` into `build/`, and launches `gui.App`.

To specify a JDK path explicitly:

```powershell
.\run-gui.ps1 -JavaHome 'C:\path\to\jdk-25'
```

On macOS / Linux:

```bash
mkdir -p build
find src -name '*.java' > sources.txt
javac -encoding UTF-8 -d build @sources.txt
java -cp build gui.App
```

### Running the CLI (Regular Pipeline)

You can also run the console-based regular pipeline runner directly against an instruction file (defaults to `instructions.txt` and `registers.txt`):

```bash
java -cp build Main instructions.txt
```

It prompts interactively for instruction latencies and cache parameters, prints the parser report, timing sequence table, branch prediction summary, non-zero registers, cache lines, and backing memory bytes.

### Running the Tests

All test suites are standalone Java classes under `tests/` (no JUnit required):

```bash
mkdir -p build-tests
find src tests -name '*.java' > test-sources.txt
javac -encoding UTF-8 -d build-tests @test-sources.txt

# Module tests
java -cp build-tests simulator.memory.MemoryModuleTest
java -cp build-tests simulator.operations.OperationsModuleTest
java -cp build-tests simulator.parser.ParserModuleTest
java -cp build-tests simulator.pipeline.RegularPipelineTest
java -cp build-tests simulator.tomasulo.TomasuloAllTests

# GUI stress test & screenshot generator
java -cp build-tests gui.RunnerStress
java -cp build-tests gui.GuiScreenshots screenshots tomasulo
java -cp build-tests gui.GuiScreenshots screenshots pipeline
```

---

## GUI Workflow

The **Setup Wizard** (`gui.SetupWizard`) walks through eight validated steps before starting:

1. **Architecture** — Choose **Tomasulo** or **Regular pipeline**.
2. **Program** — Load a `.txt` assembly file, load the built-in course example, or type instructions directly (live-validated by `InstructionParser`).
3. **Latencies** — Enter execution latency (cycles) for every instruction type used in the program.
4. **Stations & Buffers** *(Tomasulo only)* — Configure counts for FP Add/Sub, FP Mul/Div, Integer stations, Load buffers, and Store buffers.
5. **Data Cache** — Configure total cache size (bytes), block size (bytes, must evenly divide cache size), hit latency, and miss penalty.
6. **Registers** — Preload integer (`R1–R31`) and floating-point (`F0–F31`) registers manually or from a `registers.txt`-style file (`R3 = 396`, `F4 = 2.5`).
7. **Memory** — Inspect/edit initial memory (preloaded with the 10 clarification doubles at addresses `0–79`).
8. **Review** — Verify all settings (each section has an **Edit** button) and click **Start simulation**.

The **Simulator View** (`gui.SimulatorView`) provides:
- **Transport controls**: First, Previous, Play/Pause (`0.5x–4x`), Next, **Show final cycle**, keyboard shortcuts (`Left`, `Right`, `Home`, `End`, `Space`), and a cycle scrubber marking cache misses (teal) and branch mispredictions (red).
- **Overview**: Cycle events, instruction queue, CDB broadcast, 2-bit predictor state, instruction status, reservation stations & load/store buffers (Tomasulo) or stage lanes & timing sequence table (Regular Pipeline).
- **Timing Diagram**: Dynamic instructions vs. cycles with hover tooltips, click-to-jump cycles, and zoom (`Ctrl+wheel` or `+/-`).
- **Registers**: Separate Integer and Floating-Point register tables with decimal FP display and amber highlights for values changed since the previous cycle.
- **Memory & Cache**: Backing memory shown as raw bytes alongside decoded double/integer values, plus live cache line occupancy, hits, and misses.
- **Program**: Parsed instruction listing and label resolution.

*(Simulation runs are capped at 1,000 cycles in the GUI to guard against infinite loops.)*

---

## Supported MIPS Instructions

Defined in `simulator.model.Opcode` and parsed by `simulator.parser.InstructionParser`:

| Category | Instructions | Notes |
| --- | --- | --- |
| **FP Arithmetic** | `ADD.D`, `SUB.D`, `MUL.D`, `DIV.D`, `ADD.S`, `SUB.S`, `MUL.S`, `DIV.S` | Double-precision (`.D`) and single-precision (`.S`) supported. |
| **Integer Immediate** | `ADDI`, `SUBI`, `ANDI`, `ORI`, `XORI`, `SLTI`, `SLTIU`, `DSLL`, `DSRL`, `DSRA`, `LUI` | Includes aliases `DADDI`, `DADDIU`, `DADDUI`, `ADDIU`, `DSUBI`, `DSUBUI`, `SLL`, `SRL`, `SRA`. |
| **Integer Register** | `DADD`, `DSUB`, `DMUL`, `DDIV`, `AND`, `OR`, `XOR`, `NOR`, `SLT`, `SLTU`, `DSLLV`, `DSRLV`, `DSRAV` | Includes aliases `ADD`, `ADDU`, `DADDU`, `SUB`, `SUBU`, `DSUBU`, `MUL`, `DIV`, etc. |
| **Loads** | `LW`, `LD`, `L.S`, `L.D` | `LW`/`L.S` transfer 4 bytes; `LD`/`L.D` transfer 8 bytes. `LW` sign-extends to 64 bits. |
| **Stores** | `SW`, `SD`, `S.S`, `S.D` | Same byte widths; updates both cache and backing memory (write-through). |
| **Branches** | `BEQ`, `BNE`, `BEQZ`, `BNEZ` | Integer comparisons only; resolved against labels. |

---

## Architecture & Design Details

### Tomasulo Algorithm (`simulator.tomasulo`)

- **Reservation Stations & Buffers**:
  - `A1..An`: FP `ADD`/`SUB`
  - `M1..Mn`: FP `MUL`/`DIV`
  - `I1..In`: All integer arithmetic and branch instructions
  - `L1..Ln` / `S1..Sn`: Configurable Load and Store buffers
- **Common Data Bus (CDB)**: Arbitrates concurrent write-back candidates by selecting the **oldest instruction** (lowest dynamic sequence ID) in `CommonDataBus.select(cycle)`.
- **Address Clashes & Memory Ordering**: Checks effective addresses before issuing memory operations via `MemorySystem.issueConflict(...)` under `lectureIssuePolicy = true`:
  - `Load -> Load`: Allowed (no dependency).
  - `Store -> Load` (RAW) / `Load -> Store` (WAR): Blocked if the older address is unknown or byte ranges overlap.
  - `Store -> Store` (WAW): Program order preserved.
- **Branch Handling**: Branches produce no CDB write-back. When a branch completes EX in cycle `X`, it resolves in cycle `X+1` (displayed as `BR`). Younger instructions issued past an unresolved branch wait without executing. On a misprediction, younger instructions are flushed from stations, buffers, the CDB queue, and `BranchControl`, and fetch redirects to the correct target.

### Regular Pipeline (`simulator.pipeline`)

- **5-Stage In-Order Pipeline**: `IF -> ID -> EX -> MEM -> WB` with full **forwarding** and a **structural hazard detection unit** (oldest instruction wins contention).
- **Functional Units**: `INT`, `FP ADD`, `MUL` (shared FP & integer), and `DIV` (shared FP & integer). **All functional units are pipelined**, including `DIV.D`.
- **Stage Labels**: `A1, A2, ...` (FP adder), `M1, M2, ...` (multiplier), `D1, D2, ...` (divider), `EX` / `EX1, EX2, ...` (integer), `Stall` (waiting).
- **Hazards**:
  - **RAW**: Handled via forwarding (ALU/FP ready after last `EX`; loads ready after last `MEM`).
  - **WAW**: Prevented by stalling issue into `EX` if an older instruction targeting the same destination is still executing.
  - **WAR**: Eliminated by in-order register reads and forwarding from older instructions.
- **Timing Table**: Exported cycle-by-cycle in the style of CSEN 702 Tutorial 2 (Exercises 1 & 2).

### Data Cache & Memory (`simulator.memory`)

- **Memory Model**: Byte-addressable array in **big-endian** byte order (`0x01020304` stored as `01 02 03 04` across increasing addresses). Floating-point values are stored as IEEE-754 raw bit patterns (8 bytes for `.D`, 4 bytes for `.S`), while the register file displays human-readable decimal values.
- **Cache Organization**: **Fully associative** data cache (instruction fetches bypass the cache). Starts **empty** at simulation start.
  - `blockNumber = address / blockSizeBytes`
  - `offset = address % blockSizeBytes`
  - `lineCount = cacheSizeBytes / blockSizeBytes`
- **Replacement Policy**: **LRU** (Least Recently Used) across all resident blocks.
- **Write Policy**: **Write-through + Write-allocate**. A write miss fetches the block into the cache and updates both the cache line and backing memory; there are no dirty bits or extra write-back penalties.
- **Access Latency**: Each memory access charges `hitLatency` on a hit, or `hitLatency + missPenalty` on a miss (plus `(configuredOpLatency - 1)` extra cycles for non-unit load/store latencies).

### Operations & 2-Bit Branch Prediction (`simulator.operations`)

Both engines share `BranchPredictor.next(...)`, implementing the single **2-bit dynamic branch predictor** initialized to **`11`** (predict taken) per the lecture state diagram:

| Current State | Prediction | If Taken | If Not Taken |
| --- | --- | --- | --- |
| `11` | Taken | `11` | `10` |
| `10` | Taken | `11` | `00` |
| `01` | Not Taken | `11` | `00` |
| `00` | Not Taken | `01` | `00` |

Predictor bits are updated upon branch resolution/retirement so both architectures follow identical branch transition semantics.

---

## Example Program & Preloaded Memory

### Course Example (`CSEN 702 Project Requirements`)

```asm
ADDI R1, R0, #0
ADDI R2, R0, #32
LOOP:
L.D F0, 0(R1)
MUL.D F2, F0, F4
ADD.D F2, F2, F6
S.D F2, 0(R1)
ADDI R1, R1, #8
BNE R1, R2, LOOP
```

### Default Preloaded Memory (`SimSetup.courseMemory()`)

| Byte Addresses | Double-Precision Value |
| --- | --- |
| `0–7` | `4.00` |
| `8–15` | `2.00` |
| `16–23` | `3.00` |
| `24–31` | `6.00` |
| `32–39` | `5.00` |
| `40–47` | `10.00` |
| `48–55` | `7.00` |
| `56–63` | `8.00` |
| `64–71` | `9.00` |
| `72–79` | `9.00` |

---

## Project Structure

```text
tomasulo-simulation/
├── docs/                           # Detailed module design docs
│   ├── cache-and-memory.md
│   ├── gui.md
│   ├── operations-and-branches.md
│   └── regular-pipeline.md
├── src/
│   ├── Main.java                   # CLI entry point (Regular Pipeline)
│   ├── gui/                        # Swing GUI wizard, runner & views
│   │   ├── App.java
│   │   ├── SetupWizard.java
│   │   ├── SimSetup.java
│   │   ├── SimulationRunner.java
│   │   ├── SimulatorView.java
│   │   ├── Snapshot.java
│   │   ├── Theme.java
│   │   ├── TimingDiagram.java
│   │   └── Ui.java
│   └── simulator/
│       ├── memory/                 # Backing memory, DataCache, MemorySystem
│       ├── model/                  # Instruction, Opcode, Program, Register, Config
│       ├── operations/             # ALU ops, BranchControl, BranchPredictor, PC
│       ├── parser/                 # MIPS assembly parser
│       ├── pipeline/               # 5-stage RegularPipeline & RegisterFile
│       └── tomasulo/               # TomasuloEngine, CDB, RS, Checkpoints
├── tests/
│   ├── gui/                        # GuiScreenshots, RunnerStress
│   └── simulator/                  # Unit, compliance & edge-case tests per module
├── instructions.txt                # Sample MIPS program for CLI
├── registers.txt                   # Sample register preload file for CLI
├── run-gui.bat                     # Windows double-click launcher
└── run-gui.ps1                     # PowerShell build & launch script
```

---

## Detailed Module Documentation

- [Cache \& Memory (docs/cache-and-memory.md)](https://www.google.com/search?q=docs%2Fcache-and-memory.md)
- [GUI (docs/gui.md)](https://www.google.com/search?q=docs%2Fgui.md)
- [Operations \& Branches (docs/operations-and-branches.md)](https://www.google.com/search?q=docs%2Foperations-and-branches.md)
- [Regular Pipeline (docs/regular-pipeline.md)](https://www.google.com/search?q=docs%2Fregular-pipeline.md)
