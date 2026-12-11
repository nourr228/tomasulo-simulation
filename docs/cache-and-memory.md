# M2 - Cache and Memory

The `simulator.memory` package implements the shared data-memory module. It uses the existing
`Instruction`, `Opcode`, and parser classes. M1 (Tomasulo) and M5 (regular pipeline) drive it once
per simulated cycle; M6 (GUI) reads its snapshots. Those engines and the GUI are separate modules
and are not implemented here.

## Run the tests and demonstration

From the `tomasulo-simulation` folder in PowerShell:

```powershell
.\run-memory-tests.ps1
.\run-memory-tests.ps1 -Demo
```

The script compiles every Java source, including the existing parser and `Main`, with
`-Xlint:all`. It runs standalone behavioral tests without Maven, JUnit, or downloads.
JDK 25+ is required by the existing compact `Main.java`. The script uses `JAVA_HOME`, a JDK
on `PATH`, or the Red Hat Java extension's bundled JDK. You can select one explicitly:

```powershell
.\run-memory-tests.ps1 -JavaHome 'C:\path\to\jdk-25' -Demo
```

The demo loads 7 from address 0, stores 42 there, then loads 42. With its configuration, the
first load misses and completes in cycle 5, the store hits and finishes in cycle 7, and the
second load hits and finishes in cycle 9. It also demonstrates the ordering of overlapping
loads and stores. `MemoryDemo.java` is a runnable example of the integration API.

## Files

| File | Responsibility |
| --- | --- |
| `MemoryConfig.java` | Validate memory/cache/block sizes, hit latency, miss penalty, and load/store buffer counts. |
| `Memory.java` | Zero-initialized byte-addressed backing memory, range checks, and defensive copies. |
| `MemoryValue.java` | Encode/decode signed integers and IEEE-754 floating-point values without losing raw bits. |
| `DataCache.java` | Fully associative cache, LRU replacement, hit/miss timing and statistics, and line snapshots. |
| `MemorySystem.java` | Configurable buffers, cycle stepping, address clashes, store authorization, and flushes. |
| `MemoryDemo.java` | Example consumer of the module. |
| `tests/simulator/memory/MemoryModuleTest.java` | Behavioral tests and independent byte-array/sequential-execution oracles. |

## Addressing and data representation

- Memory is an array of bytes. Addresses range from `0` through `memorySizeBytes - 1`.
- An effective address is the integer base-register value plus the instruction's signed byte
  offset. The module checks arithmetic overflow and the **whole** accessed range before execution.
- `LW`, `SW`, `L.S`, and `S.S` transfer 4 bytes. `LD`, `SD`, `L.D`, and `S.D` transfer 8 bytes.
- **Big-endian** order is used consistently: `0x01020304` occupies bytes `01 02 03 04`, in
  increasing address order. `LW` sign-extends its word to a Java `long`; `LD` retains all 64 bits.
- Floating-point values are stored as IEEE-754 bit patterns. `L.S` reads a float; `L.D` reads
  a double. `MemoryValue` retains raw bits, including signed zero and NaN payloads.
- Unaligned accesses are allowed. An access spanning cache blocks visits every touched block
  from the lowest address upwards. Byte-range overlap, rather than only equal start addresses,
  determines whether two accesses clash.

Store values must match the opcode's width and register type. Use `MemoryValue.ofInt((int) r)`
for `SW` (low 32 bits), `ofLong(r)` for `SD`, `ofFloat((float) f)` for `S.S`, and `ofDouble(f)`
for `S.D`. A loaded value can be read using `asLong()` or `asDouble()` according to its register type.
If the engine holds all FP registers as doubles, it should round to float when supplying `S.S`.

## Cache policy and timing

- The cache starts **empty**, including when backing memory has been preloaded.
- It stores data only. Instruction fetching does not access this cache.
- It is **fully associative**: any memory block can occupy any cache line.
- `blockNumber = address / blockSizeBytes`; `offset = address % blockSizeBytes`.
  No index bits are needed. The line count is `cacheSizeBytes / blockSizeBytes`.
- A block already resident is a hit. Otherwise the whole block is fetched; the least recently
  used block is evicted when the cache is full. Reads and writes both update replacement order.
- Stores use **write-through + write-allocate**: a missed block is fetched, then the requested
  bytes are updated in both the cache and backing memory. There are no dirty blocks or extra
  write-back costs. The configured hit time/penalty models the complete block access, including
  the write-through transfer; no second memory latency is added.
- Cache size must be a positive multiple of block size. Block sizes need not be powers of two.
  If memory ends partway through a block, that final line contains only its valid bytes.
- Each load/store is **one** cache access: `cycles = hitLatency + (miss ? missPenalty : 0)`.
  An access spanning several blocks is a hit only if every touched block is resident; if any is
  missing, it pays the hit latency and the miss penalty once, and all missing blocks are filled.
  Hit latency must be at least 1; miss penalty may be 0.
- One cache port executes one request at a time. Its first cycle is the `tick()` where it starts.
  A latency-1 request issued before tick 1 finishes on tick 1. The next request starts on the
  following tick, never in the same tick as the previous completion.
- A timing preview does not modify cache contents, LRU order, or counters. During a timed
  request, all bytes/cache changes and counters become visible **at completion**. This keeps an
  unfinished request cancellable. This is an atomic access model, rather than a per-byte bus model.
- `Statistics.accesses` counts completed requests, and `hits`/`misses` count one outcome per
  request, so `accesses = hits + misses`. (`AccessTiming.blockHits`/`blockMisses` still give the
  per-block detail of a single access.)

## Buffer scheduling and address clashes

Loads and stores have separate configurable buffer pools. `issue()` returns `false` when the
corresponding pool is full, which tells the engine to stall issue. Slots are named `L1`, `L2`,
`S1`, etc. A store releases its slot when it completes. A completed load retains its slot until
the engine calls `releaseLoad()` after register write-back/CDB publication.

The oldest **eligible** memory request obtains the single cache port. A younger independent
request can bypass one still waiting for operands, subject to these ordering rules:

| Earlier request | Later request | Rule |
| --- | --- | --- |
| Load | Load | No memory dependency; the ready load may proceed. |
| Store | Load | Wait if the earlier address is unknown or the byte ranges overlap (RAW). |
| Load | Store | Wait if the earlier address is unknown or the byte ranges overlap (WAR). |
| Store | Store | Preserve store order, including disjoint stores (covers WAW). |

An earlier load in `READY` has already captured its bytes, so it does not block a later store
while waiting for the CDB. A known disjoint load may bypass a store waiting for data or safe
authorization. There is no store-to-load forwarding: overlapping loads wait for the store to
finish, then read through the cache.

The state machine is `WAITING -> EXECUTING -> READY` for loads. Stores go from `WAITING` to
`EXECUTING` and leave the buffer on completion. Snapshots explain waits for base registers,
store data, authorization, address clashes, older stores, the cache port, or load write-back.

## Integrating with M1 and M5

1. Create a `MemoryConfig` from the GUI settings, then create one `MemorySystem` per simulation.
   Preload bytes or typed values before issuing instructions or calling `tick()`.
2. Issue memory instructions in program order using `issue(dynamicId, instruction)`. The ID
   must increase for **every dynamic instruction** in the engine, including repeated loop
   iterations and instructions on a corrected branch path. Do not use the static parser index
   or a reusable reservation-station name. A failed issue may be retried with the same ID if
   no later instruction has been successfully issued.
3. When the base register is ready, call `resolveAddress(id, baseValue)`. For stores, call
   `resolveStoreValue(id, typedValue)` independently when the data register is ready.
   M1 retains its register-renaming/producer tags and calls these methods when CDB operands
   arrive; this package does not duplicate the register file or renaming tables.
4. Authorize each store with `authorizeStore(id)` only after older branches are resolved and
   the store is safe from cancellation by older instructions. In a pipeline that stalls at
   unresolved branches, this point is straightforward. Readiness alone never authorizes a store.
5. Call `tick()` exactly once per global cycle, consistently after that cycle's issue/operand
   updates. Do not tick separately per buffer. Its returned `Completion` events contain the
   dynamic ID, original instruction, address, typed value, finish cycle, and cache timing.
6. M1 arbitrates the CDB externally. Hold a completed load in `READY` until it wins publication,
   then call `releaseLoad(id)`. M5 calls it after load write-back. The event is emitted only once;
   an engine may keep its own completion queue or inspect the `READY` snapshots while waiting.
   Apply any engine-specific issue/execute/write-back phase separation around this API.
7. On a misprediction, call `flushAfter(branchDynamicId)` **before** the next memory tick and
   discard younger entries in the engine's own completion/CDB queues too. Waiting, executing,
   and `READY` younger requests are removed. An unfinished store has not written any bytes.
   Completed cache reads may leave cache lines/statistics behind; a completed safe store is
   not rolled back. Correct store authorization is therefore part of the engine's contract.
8. The module owns data-access latency. The engine owns address-calculation stages, other
   instruction execution latencies, register hazards, branches, and CDB contention. Avoid
   charging the same cache latency twice.

The module is designed for a single simulation thread. Use separate instances for a Tomasulo
run and a pipeline comparison so their memory contents, caches, statistics, and clocks are independent.

## GUI inspection and reset

`getLoadBuffers()` / `getStoreBuffers()` return immutable snapshots of occupied slots with
their dynamic ID, instruction, address, data/result, state, timing, and waiting reason.
Unused slots can be displayed by comparing slot names with the configured buffer counts.
`getCacheLines()` returns resident blocks in LRU-to-MRU order, with unsigned byte values;
unused cache lines are the configured line count minus the resident count.

`getMemoryBytes()` reads committed backing memory without creating a cache access. Returned
arrays and line lists are defensive copies. `reset()` clears all bytes, buffers, cache lines,
counters, IDs, and the clock; reapply the desired initial memory image afterwards.

## Validation covered

Tests exercise all eight parsed load/store opcodes, integer sign extension and 64-bit precision,
IEEE-754 values, cold/cache hits, LRU eviction, write-through/write-allocate, unaligned and
cross-block accesses, partial final blocks, exact cycles, finite buffers, delayed CDB release,
RAW/WAR/WAW clashes, unknown addresses, independent bypass, safe stores, flushes, bad inputs,
and reset. Randomized cache traces are checked against a separate byte array. A delayed-operand
trace is checked against program-order execution to catch stale reads and reordered writes.
