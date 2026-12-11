package simulator.tomasulo;

import java.util.*;
import simulator.model.*;
import simulator.memory.*;
import simulator.operations.BranchControl;
import simulator.operations.Operations;

/** Single-issue, out-of-order Tomasulo engine with one CDB. */
public final class TomasuloEngine implements SimulationEngine {
    private Program program;
    private SimulationConfig config;
    private long cycle, nextId;
    private RegisterFile registers;
    private MemorySystem memory;
    private BranchControl branches;
    private CommonDataBus bus;
    private List<ReservationStation> stations;
    private Map<Long, DynamicInstruction> history;
    private Map<Long, PendingMemoryOperands> memoryOperands;
    private DynamicInstruction pendingIssue;
    private BranchCheckpoint checkpoint;
    /** A branch whose EX ended last cycle; it writes back (1 cycle, no CDB value) in this cycle. */
    private ReservationStation branchWriting;
    /** A branch that wrote back last cycle; its outcome is applied (release or flush) at the start of this cycle. */
    private ReservationStation pendingResolve;
    private List<String> events;
    /** Stores whose memory access finished; they write their result (and free the buffer) the next cycle. */
    private final List<DynamicInstruction> storeWrites = new ArrayList<>();

    @Override public void initialize(Program program, SimulationConfig config) {
        this.program = Objects.requireNonNull(program);
        this.config = Objects.requireNonNull(config);
        cycle = 0; nextId = 1;
        registers = new RegisterFile(config.initialRegisters());
        memory = new MemorySystem(config.memoryConfig(), true);
        config.initialMemory().forEach(memory::preload);
        branches = new BranchControl(program);
        bus = new CommonDataBus();
        stations = new ArrayList<>();
        history = new LinkedHashMap<>();
        memoryOperands = new LinkedHashMap<>();
        storeWrites.clear();
        events = new ArrayList<>();
        pendingIssue = null; checkpoint = null; branchWriting = null; pendingResolve = null;
        addStations(StationType.ADD, "A", config.addStationCount());
        addStations(StationType.MULTIPLY, "M", config.mulStationCount());
        addStations(StationType.INTEGER, "I", config.integerStationCount());
        fillQueue();
    }
    private void addStations(StationType type, String prefix, int count) {
        for (int i = 1; i <= count; i++) stations.add(new ReservationStation(prefix + i, type));
    }
    private void requireInitialized() {
        if (program == null) throw new IllegalStateException("Initialize the engine first");
    }
    @Override public void reset() { requireInitialized(); initialize(program, config); }
    @Override public long getCurrentCycle() { requireInitialized(); return cycle; }
    @Override public boolean isFinished() {
        requireInitialized();
        return pendingIssue == null && !program.hasInstructionAt(branches.getNextInstructionIndex())
                && branches.getInFlight().isEmpty() && checkpoint == null && branchWriting == null && pendingResolve == null && bus.empty() && storeWrites.isEmpty()
                && !memory.hasPendingRequests() && memoryOperands.isEmpty()
                && stations.stream().allMatch(s -> s.status == StationStatus.FREE);
    }
    private void log(String message) { events.add("Cycle " + cycle + ": " + message); }
    private boolean blocked(long id) { return checkpoint != null && id > checkpoint.branchId; }

    @Override public void nextCycle() {
        requireInitialized();
        if (isFinished()) return;
        cycle++;
        events = new ArrayList<>();
        // Branch timeline: EX ends in cycle X, write-back in X+1 (1 cycle, no CDB value),
        // decision in X+2 (same rule for release and flush). The decision is applied
        // before execution, so released instructions can start EX in that very cycle.
        if (pendingResolve != null) {
            ReservationStation branch = pendingResolve;
            pendingResolve = null;
            resolveBranch(branch);
        }
        if (branchWriting != null) {
            ReservationStation branch = branchWriting;
            branchWriting = null;
            branch.task.write = cycle;
            branch.task.status = "WAITING_DECISION";
            log("Branch write-back: " + branch.name + " #" + branch.task.id);
            pendingResolve = branch;
        }
        // Execute before broadcasting: a result written in this cycle cannot start a dependent EX yet.
        List<ReservationStation> resolved = executeStations();
        prepareMemory();
        advanceMemory();
        if (!resolved.isEmpty()) branchWriting = resolved.get(0);
        ReservationStation releasedByWriteBack = writeResult();
        writeStores();
        // Issue last, but do not reuse a station released by this cycle's CDB.
        // Other free stations remain eligible and operand forwarding is unchanged.
        fillQueue();
        issue(releasedByWriteBack);
        fillQueue();
        if (memory.getCycle() != cycle) throw new IllegalStateException("Memory clock mismatch");
    }
    /** One-entry fetched queue. Never fetch a second branch while one is unresolved. */
    private void fillQueue() {
        if (pendingIssue != null) return;
        int index = branches.getNextInstructionIndex();
        if (!program.hasInstructionAt(index)) return;
        if (checkpoint != null && program.get(index).isBranch()) return;
        var token = branches.fetch();
        if (token == null) return;
        pendingIssue = new DynamicInstruction(nextId++, token);
        history.put(pendingIssue.id, pendingIssue);
    }
    private void issue(ReservationStation releasedByWriteBack) {
        if (pendingIssue == null) return;
        DynamicInstruction task = pendingIssue;
        Instruction inst = task.instruction();
        if (inst.isMemory()) {
            // Lecture 13: calculate addresses in issue order, then check older buffers.
            // A stalled instruction remains at the head of the queue, with no rename/allocation.
            Operand base = registers.capture(inst.getBaseRegister());
            if (!base.ready()) { log("Issue stalled: waiting for base register"); return; }
            int address;
            try {
                address = memory.effectiveAddress(inst, base.value.asLong());
            } catch (IllegalArgumentException ex) {
                // An invalid predicted-path address must not fault before branch resolution.
                if (blocked(task.id)) { log("Issue stalled: waiting for branch before address validation"); return; }
                throw ex;
            }
            String conflict = memory.issueConflict(task.id, inst, address);
            if (!conflict.isEmpty()) { log("Issue stalled: " + conflict); return; }
            if (!memory.issue(task.id, inst, config.latency(inst.getOpcode()) - 1)) { log("Issue stalled: memory buffer full"); return; }
            Operand data = inst.isStore() ? registers.capture(inst.getStoreValueRegister()) : null;
            var operands = new PendingMemoryOperands(task, base, data);
            // Do not expose a predicted-path load to M2's scheduler until its branch resolves.
            if (!blocked(task.id)) {
                memory.resolveAddress(task.id, base.value.asLong());
                operands.addressResolved = true;
            }
            memoryOperands.put(task.id, operands);
            task.station = memory.getBuffer(task.id).slot();
        } else {
            StationType type = StationType.forOpcode(inst.getOpcode());
            ReservationStation station = stations.stream().filter(s -> s.type == type && s.status == StationStatus.FREE
                            && s != releasedByWriteBack)
                    .findFirst().orElse(null);
            if (station == null) { log("Issue stalled: " + type + " stations full"); return; }
            if (inst.isBranch() && checkpoint != null) return;
            // Capture source operands before changing the destination mapping.
            Operand first = inst.getOpcode() == Opcode.LUI
                    ? new Operand(MemoryValue.ofLong(0), null)
                    : registers.capture(inst.getSource1());
            // ADDI, SUBI, ANDI, DSLL, LUI, ...: the immediate is stored in Vk (always ready, no Qk).
            Operand second = inst.getOpcode().isIntegerImmediate()
                    ? new Operand(MemoryValue.ofLong(inst.getImmediate()), null)
                    : registers.capture(inst.getSource2());
            station.allocate(task, first, second,
                    config.latency(inst.getOpcode()));
            task.station = station.name;
            if (inst.isBranch()) checkpoint = new BranchCheckpoint(task.id, registers);
        }
        if (inst.writesRegister()) registers.rename(inst.getDestination(), task.id);
        task.issue = cycle;
        task.status = "WAITING";
        log("Issued #" + task.id + " to " + task.station + " (" + inst.getOpcode() + ")");
        pendingIssue = null;
    }
    private List<ReservationStation> executeStations() {
        List<ReservationStation> resolved = new ArrayList<>();
        for (ReservationStation station : stations) {
            if (station.status == StationStatus.FREE || station.status == StationStatus.COMPLETED) continue;
            DynamicInstruction task = station.task;
            if (blocked(task.id)) continue;
            if (station.status == StationStatus.BUSY) {
                if (!station.ready()) continue;
                station.status = StationStatus.EXECUTING;
                task.status = "EXECUTING";
                task.start = cycle;
                log("Execution started: " + station.name + " #" + task.id);
            }
            // Lecture-style assumption: each arithmetic station has its own execution unit.
            if (--station.remaining != 0) continue;
            task.end = cycle;
            station.status = StationStatus.COMPLETED;
            if (task.instruction().isBranch()) {
                task.status = "WAITING_WRITE";
                log("Execution finished: " + station.name + " #" + task.id);
                resolved.add(station);
            } else {
                MemoryValue value = Operations.execute(task.instruction(), station.first.value,
                        station.second == null ? null : station.second.value);
                bus.enqueue(new CommonDataBus.Result(task, value, cycle, false));
                task.status = "WAITING_CDB";
                log("Execution finished: " + station.name + " #" + task.id);
            }
        }
        return resolved;
    }
    /** Resolve ready operands; M2 schedules the unified memory execution interval. */
    private void prepareMemory() {
        for (PendingMemoryOperands p : memoryOperands.values()) {
            long id = p.task.id;
            if (blocked(id)) continue;
            if (p.storeData != null && p.storeData.ready() && !p.dataResolved) {
                memory.resolveStoreValue(id, storeValue(p.task.instruction().getOpcode(), p.storeData.value));
                p.dataResolved = true;
            }
            if (p.storeData != null && !p.authorized) {
                memory.authorizeStore(id);
                p.authorized = true;
            }
            if (!p.addressResolved && p.base.ready()) {
                // Resolve addresses early for conflict detection, without an extra timed stage.
                memory.resolveAddress(id, p.base.value.asLong());
                p.addressResolved = true;
                p.task.status = "WAITING_MEMORY";
            }
        }
    }
    private static MemoryValue storeValue(Opcode op, MemoryValue v) {
        return switch (op) {
            case SW -> MemoryValue.ofInt((int) v.asLong());
            case SD -> MemoryValue.ofLong(v.asLong());
            case S_S -> MemoryValue.ofFloat((float) v.asDouble());
            case S_D -> MemoryValue.ofDouble(v.asDouble());
            default -> throw new IllegalArgumentException("Not a store: " + op);
        };
    }
    private void advanceMemory() {
        for (MemorySystem.Completion result : memory.tick()) {
            DynamicInstruction task = history.get(result.sequence());
            if (task.start == -1) {
                // A one-cycle hit can start and finish inside the same tick.
                task.start = cycle - result.timing().cycles()
                        - (config.latency(task.instruction().getOpcode()) - 1L) + 1;
                log("Execution started: " + task.station + " #" + task.id);
            }
            task.end = cycle;
            if (task.instruction().isLoad()) {
                task.status = "WAITING_CDB";
                bus.enqueue(new CommonDataBus.Result(task, result.value(), cycle, true));
            } else {
                memoryOperands.remove(task.id);
                task.status = "WAITING_WRITE";
                storeWrites.add(task);
            }
            log("Memory access completed: " + task.station + " #" + task.id);
        }
        for (MemorySystem.BufferEntry b : memory.getLoadBuffers()) updateMemoryStatus(b);
        for (MemorySystem.BufferEntry b : memory.getStoreBuffers()) updateMemoryStatus(b);
    }
    private void updateMemoryStatus(MemorySystem.BufferEntry entry) {
        if (entry.state() == MemorySystem.State.EXECUTING) {
            DynamicInstruction task = history.get(entry.sequence());
            if (task.start == -1) {
                task.start = entry.startedCycle();
                log("Execution started: " + task.station + " #" + task.id);
            }
            task.status = "EXECUTING_MEMORY";
        }
    }
    /** A store writes its result in the cycle after its memory access ends, then frees its buffer. */
    private void writeStores() {
        for (var it = storeWrites.iterator(); it.hasNext();) {
            DynamicInstruction task = it.next();
            if (task.end >= cycle) continue;
            memory.releaseStore(task.id);
            task.write = cycle;
            finish(task);
            log("Store write result: " + task.station + " #" + task.id);
            it.remove();
        }
    }
    private ReservationStation writeResult() {
        CommonDataBus.Result result = bus.select(cycle);
        if (result == null) return null;
        ReservationStation releasedStation = null;
        long id = result.task().id;
        MemoryValue value = result.value();
        registers.broadcast(id, value);
        if (checkpoint != null) checkpoint.receive(id, value);
        for (ReservationStation s : stations) s.receive(id, value);
        for (PendingMemoryOperands p : memoryOperands.values()) p.receive(id, value);
        if (result.load()) {
            memory.releaseLoad(id);
            memoryOperands.remove(id);
        } else {
            releasedStation = stations.stream().filter(s -> s.task == result.task())
                    .findFirst().orElseThrow();
            releasedStation.clear();
        }
        result.task().write = cycle;
        finish(result.task());
        log("CDB: " + result.task().station + " #" + id + " = " + value);
        return releasedStation;
    }
    private void finish(DynamicInstruction task) {
        task.status = "COMPLETED";
        task.completion = cycle;
        branches.retire(task.token);
    }
    private void resolveBranch(ReservationStation station) {
        DynamicInstruction task = station.task;
        boolean taken = Operations.evaluateBranch(task.instruction(), station.first.value,
                station.second == null ? null : station.second.value);
        task.actualTaken = taken;
        var resolution = branches.resolve(task.token, taken);
        if (resolution.mispredicted()) {
            flushAfter(task.id);
            checkpoint.restore(registers);
            log("Branch #" + task.id + " mispredicted; flushed " + resolution.flushedInstructionCount() + " fetched instructions");
        } else {
            log("Branch #" + task.id + " predicted correctly");
        }
        checkpoint = null;
        station.clear();
        finish(task); // BranchControl trains the predictor here, once.
    }
    private void flushAfter(long id) {
        for (ReservationStation station : stations) {
            if (station.task != null && station.task.id > id) station.clear();
        }
        memory.flushAfter(id);
        memoryOperands.entrySet().removeIf(e -> e.getKey() > id);
        bus.flushAfter(id);
        storeWrites.removeIf(t -> t.id > id);
        if (pendingIssue != null && pendingIssue.id > id) pendingIssue = null;
        for (DynamicInstruction task : history.values()) {
            if (task.id > id && !task.status.equals("FLUSHED")) {
                if (task.status.equals("COMPLETED")) throw new IllegalStateException("Wrong-path instruction completed");
                task.status = "FLUSHED";
            }
        }
    }
    private String tag(Long id) {
        if (id == null) return null;
        DynamicInstruction task = history.get(id);
        return task == null ? null : task.station;
    }
    private SimulationState.OperandView operandView(Operand operand) {
        return operand == null ? null : new SimulationState.OperandView(operand.value, operand.producerId, tag(operand.producerId));
    }
    @Override public SimulationState getState() {
        requireInitialized();
        List<SimulationState.RegisterView> integers = new ArrayList<>(), floats = new ArrayList<>();
        registers.snapshot().forEach((r, entry) -> {
            var view = new SimulationState.RegisterView(r, entry.value(), entry.producerId(), tag(entry.producerId()));
            (r.isInteger() ? integers : floats).add(view);
        });
        List<SimulationState.StationView> stationViews = stations.stream().map(s -> new SimulationState.StationView(
                s.name, s.type.name(), s.status == StationStatus.FREE ? "FREE" : "BUSY", s.task == null ? null : s.task.id,
                s.task == null ? null : s.task.instruction(), operandView(s.first), operandView(s.second), s.remaining)).toList();
        var memoryViews = memoryOperands.values().stream().map(p -> new SimulationState.MemoryDependencyView(
                p.task.id, operandView(p.base), operandView(p.storeData), 0, blocked(p.task.id))).toList();
        Map<Integer, Integer> counters = new TreeMap<>();
        for (Instruction instruction : program.getInstructions()) {
            if (instruction.isBranch()) counters.put(instruction.getIndex(), branches.getPredictor().getState(instruction.getIndex()));
        }
        return new SimulationState(cycle, isFinished(), integers, floats, stationViews,
                history.values().stream().map(DynamicInstruction::view).toList(),
                memory.getLoadBuffers(), memory.getStoreBuffers(), memoryViews, memory.getCacheLines(),
                memory.getCacheStatistics(), pendingIssue == null ? List.of() : List.of(pendingIssue.instruction()),
                branches.getNextInstructionIndex(), branches.getStatistics(), counters, bus.last, List.of(), events);
    }
    public MemoryValue getRegisterValue(Register register) { requireInitialized(); return registers.value(register); }
    public byte[] getMemoryBytes(int address, int length) { requireInitialized(); return memory.getMemoryBytes(address, length); }
}
