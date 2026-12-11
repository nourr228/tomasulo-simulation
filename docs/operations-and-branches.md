# Operations and branches (Module 4)

Package: `simulator.operations`

This package is shared by both simulation engines. It computes results and tracks
the predicted fetch path; it does not write register values or decide when an
instruction executes. The engine owns those decisions.

## Arithmetic and branch evaluation

Use `Operations.execute(instruction, source1, source2)` with typed
`MemoryValue` operands when values are available. For `ADDI` and `SUBI`, pass
`null` as `source2`; the immediate comes from the parsed instruction. For FP
arithmetic, pass both floating-point values. The result is a `MemoryValue` and
must be committed by the engine at its normal writeback point.

Single-precision operations round as `float`; double-precision operations use
`double`. Integer operations use Java `long` arithmetic. Branches compare
integer values only. `BEQZ` and `BNEZ` require only `source1`.

The lower-level overloads accept integer values directly and floating-point
operands as IEEE-754 raw bits (`Float.floatToRawIntBits` for `.S`,
`Double.doubleToRawLongBits` for `.D`). Prefer the typed overloads when using
`MemoryValue` elsewhere in the engine.

## Fetch and branch recovery

Create one `BranchControl` per simulation run. Its predictor uses the single
2-bit predictor required for the clarified one-branch evaluation
program, initialized to `11` (state `3`). It follows the lecture's state diagram
(`11`: T->11, N->10; `10`: T->11, N->00; `01`: T->11, N->00; `00`: T->01, N->00),
which is not a plain saturating counter. `BranchPredictor.next` holds the transitions;
the regular pipeline uses the same function. The indexed predictor methods remain for
API compatibility; they address these same bits.
Fetch uses that prediction: a taken prediction redirects
to the parsed branch target; otherwise fetch continues sequentially.

`ProgramCounter` is a lighter alternative for callers that manage the queue,
flushing, and statistics themselves. Do not maintain both `ProgramCounter` and
`BranchControl` as separate fetch state in one simulation. Use
`ProgramCounter.fetchDynamic()` when repeated dynamic branch instances need
unambiguous prediction tokens. ProgramCounter also defers predictor training
until retirement; callers must call `discard(token)` for wrong-path branches.

Each `fetch()` returns a `FetchedInstruction` token. Keep that token with the
dynamic instruction through branch resolution and safe retirement. Resolve with the actual outcome,
or pass the integer operands to have Module 4 evaluate the condition:

```java
BranchControl.Resolution resolution = branchControl.resolve(fetchedBranch, taken);
// Or: branchControl.resolve(fetchedBranch, source1, source2);
```

Resolution records the outcome but does not train the predictor or commit branch
statistics. When `resolution.mispredicted()` is true, the engine must discard every dynamic
instruction in `resolution.flushed()` from its own queue and execution state,
including reservation stations and pending memory requests. Set its fetch
position to `resolution.nextFetchIndex()`. BranchControl removes these younger
tokens from its own in-flight list and removes their pending outcomes.
The memory module and engine must remove their corresponding work; this
package cannot safely mutate their private state.

On a correct prediction, no flush is needed. When a dynamic instruction has
completed and is safe to remove from branch tracking, call `retire(token)`. For
branches, retirement commits predictor training and statistics exactly once.
Retirement rejects work that an older unresolved branch could invalidate and
preserves branch training order. Each engine should create its own
`BranchControl` so simulator runs do not share predictor state.

### Branch timing in the Tomasulo engine

A branch whose EX ends in cycle X writes back in cycle X+1. This write-back takes one cycle
and does not use the CDB, because a branch produces no register value. In cycle X+2 the
branch decides: on a correct prediction, the younger issued instructions are released and
can start EX in that same cycle; on a misprediction, they are flushed and fetch is redirected.
In both cases the predictor is trained and the branch completes in X+2. Until then the younger
instructions keep issuing but do not execute. The timing diagram shows `WB` in X+1 and `BR`
in X+2.

Read final totals from `getStatistics()`: safely retired branch count, correct and
incorrect predictions, accuracy from 0.0 to 1.0, and total flushed fetched
instructions. Flushed count is per dynamic fetch, so a loop may count the same
static instruction more than once.
