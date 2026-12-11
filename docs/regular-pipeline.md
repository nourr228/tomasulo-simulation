# M5 - Regular Pipeline

Package: `simulator.pipeline`

The in-order 5-stage pipeline (IF, ID, EX, MEM, WB) with forwarding. Only one engine runs at a
time: either this one or Tomasulo (M1). Each run needs its own `MemorySystem` and `RegisterFile`.

## Files

| File | Responsibility |
| --- | --- |
| `PipelineConfig.java` | User latencies. `PipelineConfig.userEntered()` plus `setLatency(opcode, cycles)` gives every instruction its own latency, with no defaults (used by `Main`). The group constructors (FP ADD/SUB, MUL, DIV, integer, load, store, branch) remain for tests. |
| `RegisterFile.java` | 32 integer registers (long) and 32 FP registers (double). R0 is always 0. |
| `PipelineInstruction.java` | One fetched instruction: its stage, values, and its row in the timing table. |
| `RegularPipeline.java` | The engine. `step()` simulates one cycle and `run(max)` runs to the end. |
| `tests/simulator/pipeline/RegularPipelineTest.java` | Timing checks, including Practice Assignment 7 (a), the predictor state diagram, and user latencies. |

## How to use it (M6 GUI)

```java
Program program = new InstructionParser().parseFile(path);
MemorySystem memory = new MemorySystem(memoryConfig);       // preload memory before running
RegisterFile registers = new RegisterFile();                // preload registers if needed
// latencies: ADD/SUB, MUL, DIV, other integer, load, store, branch
RegularPipeline pipeline = new RegularPipeline(program, new PipelineConfig(2, 4, 10, 1, 1, 1, 1), registers, memory);

pipeline.step();                       // one cycle (use run(1000) to go to the end)
pipeline.getRows();                    // timing table rows; row.getLabel(cycle) gives "IF", "M3", "Stall", ...
pipeline.getRegisters();               // register files
pipeline.getMemory().getCacheLines();  // cache content
pipeline.getMemory().getMemoryBytes(address, 8);
```

## Timing rules

- **Stages.** Every instruction goes IF, ID, EX, MEM, WB. EX labels follow the lecture (slides 84-85):
  `A1, A2, ...` in the FP adder, `M1, M2, ...` in the multiplier, `D1, D2, ...` in the divider, and in the
  integer unit `EX` for one cycle or `EX1, EX2, ...` otherwise. `Stall` means the instruction waited.
- **EX latency.** The project lets the user enter the execution latency of each instruction type, so
  every type has its own latency in `PipelineConfig`: FP add/sub, multiply, divide, other integer
  instructions, loads, stores, and branches. `DMUL` uses the multiply latency and `DDIV` the divide
  latency, since the multiplier and divider are shared (lecture slide 81). For loads and stores EX is
  the 1-cycle address calculation, and their entered latency is used in MEM (see below). The short constructor
  `PipelineConfig(addSub, mul, div, integer)` uses 1 cycle for loads, stores and branches, as in the
  lecture's integer unit.
- **Functional units.** These are INT, FP ADD, MUL (FP and integer), and DIV (FP and integer). All are pipelined (DIV.D too),
  so a new instruction can enter a unit every cycle.
- **MEM.** Loads and stores access the M2 data cache. MEM lasts `(entered latency - 1) + hit latency`,
  plus the miss penalty on a miss: exactly the memory execution time of the Tomasulo engine, with the
  same cache. With a latency of 1, MEM is just the cache time. Other instructions spend 1 cycle in MEM.
- **Forwarding (RAW).** An ALU or FP result can be used in the cycle after its last EX cycle. A
  loaded value can be used in the cycle after its last MEM cycle. The instruction waits in ID until
  its operands are ready. A store needs its data value only when it enters MEM.
- **Structural hazards.** A special hazard-detection unit allows one instruction per cycle in each
  of IF, ID, MEM, and WB, and in each EX cycle of a unit. If two instructions want the same part in
  the same cycle, the **older one wins** and the younger one stalls where it is.
- **In-order completion (includes WAW).** Following the instructor's practice-assignment solutions,
  an instruction that writes a register cannot enter EX while an older instruction that is still in
  EX has a longer EX latency, or writes the same register. Stores and branches (no register) enter
  EX normally. No instruction enters MEM ahead of an older one still in EX. Instructions therefore
  reach MEM and WB in program order, and registers are always written in program order.
  Note: lecture slide 84 shows independent instructions completing out of order; this simulator
  does not allow that (e.g. an ADD.D after a MUL.D waits in ID until the MUL.D leaves EX).
- **WAR.** This cannot happen: instructions read their registers in order, and forwarding only
  takes values from older instructions.

## Branches

There are two prediction modes (`RegularPipeline.BranchPrediction`), chosen with the 5-argument
constructor. `Main.BRANCH_PREDICTION` selects the mode for a run:

- `PREDICT_NOT_TAKEN`: every branch is predicted not taken, so fetch always continues with the next
  instruction. A taken branch flushes the wrong-path instructions waiting in IF and ID, and the
  target is fetched in the decision cycle. The 2-bit bits are not used.
- `TWO_BIT_DYNAMIC` (the default of the 4-argument constructor): the 2-bit predictor described below.

- There is one set of 2-bit prediction bits, which starts at `11`, as stated in the clarifications.
  It predicts taken in states `10` and `11`.
- The prediction is made when the branch is fetched (IF). If the prediction is taken, the next fetch
  comes from the branch target.
- The branch reads its registers in ID like any other instruction (with forwarding; it waits in ID
  if one is not ready). It executes in the integer unit for its latency and knows its outcome in its
  **last EX cycle (X)**. The outcome is forwarded, so the decision (bits updated, flush if wrong) is
  applied at the **start of X+1**, the same timing as the Tomasulo engine (where a branch has no
  write-back). The branch itself then simply continues
  through MEM and WB.
- **No speculation.** Instructions after an unresolved branch are fetched and decoded, but they wait
  in ID and cannot enter EX before the decision (like Tomasulo's issued-but-blocked instructions).
  A second branch is not fetched until the first one is decided, so each prediction uses bits already
  trained by the previous branch.
- The bits are then updated using the lecture's 2-bit state diagram (slide 78). It is not a plain
  counter:

  | Bits | Taken | Not taken |
  | --- | --- | --- |
  | `11` (predict taken) | `11` | `10` |
  | `10` (predict taken) | `11` | `00` |
  | `01` (predict not taken) | `11` | `00` |
  | `00` (predict not taken) | `01` | `00` |
- **Correct prediction:** the waiting instructions are released and can enter EX in the decision cycle.
- **Wrong prediction:** the waiting wrong-path instructions (in IF and ID) are flushed (shown in the
  table with the note "flushed"), and the correct instruction is fetched in the decision cycle.

Note: the transitions come from M4's `BranchPredictor.next`, so Tomasulo and the pipeline use the
same state diagram. The pipeline keeps its own copy of the bits (one per run).

## Memory and cache

The M2 module provides a fully associative cache with LRU replacement, write-through, and
write-allocate. The cache starts empty. Memory is byte-addressed and big-endian.
The clarifications' example memory holds the values 4, 2, 3, 6, 5, 10, 7, 8, 9, 9 as doubles in
bytes 0-79 (8 bytes each); how memory is filled before a run is up to the runner (`Main`) or the GUI.
