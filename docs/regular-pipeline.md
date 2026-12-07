# M5 - Regular Pipeline

Package: `simulator.pipeline`

The in-order 5-stage pipeline (IF, ID, EX, MEM, WB) with forwarding. Only one engine runs at a
time: either this one or Tomasulo (M1). Each run needs its own `MemorySystem` and `RegisterFile`.

## Files

| File | Responsibility |
| --- | --- |
| `PipelineConfig.java` | User latencies: FP ADD/SUB, MUL (FP and integer), DIV (FP and integer), other integer instructions. |
| `RegisterFile.java` | 32 integer registers (long) and 32 FP registers (double). R0 is always 0. |
| `PipelineInstruction.java` | One fetched instruction: its stage, values, and its row in the timing table. |
| `RegularPipeline.java` | The engine. `step()` simulates one cycle and `run(max)` runs to the end. |
| `PipelineDemo.java` | Runs the project's example loop and prints the table, registers, cache, and memory. |
| `tests/simulator/pipeline/RegularPipelineTest.java` | Timing checks, including Practice Assignment 7 (a). |

## How to use it (M6 GUI)

```java
Program program = new InstructionParser().parseFile(path);
MemorySystem memory = new MemorySystem(memoryConfig);       // preload memory before running
RegisterFile registers = new RegisterFile();                // preload registers if needed
RegularPipeline pipeline = new RegularPipeline(program, new PipelineConfig(2, 4, 10, 1), registers, memory);

pipeline.step();                       // one cycle (use run(1000) to go to the end)
pipeline.getRows();                    // timing table rows; row.getLabel(cycle) gives "IF", "EX2", "-", ...
pipeline.getRegisters();               // register files
pipeline.getMemory().getCacheLines();  // cache content
pipeline.getMemory().getMemoryBytes(address, 8);
```

## Timing rules

- **Stages.** Every instruction goes IF, ID, EX, MEM, WB. Table labels: `EX` for a 1-cycle EX, or
  `EX1`, `EX2`, ... otherwise. `-` means a stall.
- **EX latency.** FP instructions and integer ALU instructions use the user latencies. `DMUL` uses the
  multiply latency and `DDIV` the divide latency, since the multiplier and divider are shared (lecture slide 81). Loads, stores, and branches
  spend 1 cycle in EX (address calculation).
- **Functional units.** These are INT, FP ADD, MUL (FP and integer), and DIV (FP and integer). All are pipelined (DIV.D too),
  so a new instruction can enter a unit every cycle.
- **MEM.** Loads and stores access the M2 data cache, so MEM takes the hit latency, plus the miss
  penalty on a miss. Other instructions spend 1 cycle in MEM.
- **Forwarding (RAW).** An ALU or FP result can be used in the cycle after its last EX cycle. A
  loaded value can be used in the cycle after its last MEM cycle. The instruction waits in ID until
  its operands are ready. A store needs its data value only when it enters MEM.
- **Structural hazards.** A special hazard-detection unit allows one instruction per cycle in each
  of IF, ID, MEM, and WB, and in each EX cycle of a unit. If two instructions want the same part in
  the same cycle, the **older one wins** and the younger one stalls where it is.
- **WAW.** An instruction cannot enter EX while an older instruction that writes the same register
  is still in EX. Registers are therefore always written in program order.
- **WAR.** This cannot happen: instructions read their registers in order, and forwarding only
  takes values from older instructions.

## Branches

- There is one 2-bit counter, which starts at `11` (strongly taken), as stated in the clarifications.
  It predicts taken in states `10` and `11`.
- The prediction is made when the branch is fetched (IF). If the prediction is taken, the next fetch
  comes from the branch target.
- The branch compares its registers in ID, using forwarding. If an operand is not ready, the branch
  waits in IF, as in Practice Assignment 2 (C). The outcome is known at the end of ID.
- The counter is then updated using the standard 2-bit state diagram.
- **Wrong prediction:** the one instruction fetched in the branch's ID cycle is flushed (it is shown
  in the table with the note "flushed"). The correct instruction is fetched in the next cycle, so the
  penalty is 1 cycle.

Note: M4's `BranchPredictor` starts at `01`. The pipeline keeps its own counter so it can start at `11`.

## Memory and cache

The M2 module provides a fully associative cache with LRU replacement, write-through, and
write-allocate. The cache starts empty. Memory is byte-addressed and big-endian.
`PipelineDemo.fillMemoryWithRandomValues` stores random doubles from 1 to 10 every 8 bytes.
