package simulator.pipeline;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import simulator.memory.MemorySystem;
import simulator.memory.MemoryValue;
import simulator.model.Instruction;
import simulator.model.Opcode;
import simulator.model.Program;
import simulator.model.Register;
import simulator.operations.Operations;

/**
 * M5 - The regular (in-order) 5-stage pipeline: IF, ID, EX, MEM, WB.
 *
 * Main rules (see docs/regular-pipeline.md for the full explanation):
 *  - One instruction is fetched per cycle. Instructions enter EX in program order.
 *  - Forwarding: an ALU/FP result can be used in the cycle after its last EX cycle.
 *    A loaded value can be used in the cycle after its last MEM cycle.
 *  - All functional units (INT, FP ADD, FP MUL, FP DIV) are pipelined, so a new instruction
 *    can enter a unit every cycle.
 *  - Structural hazards: there is one MEM stage and one WB stage. When two instructions want
 *    the MEM stage in the same cycle, the older one goes first and the younger one stalls.
 *  - In-order completion (as in the instructor's practice-assignment solutions): an instruction
 *    that writes a register cannot enter EX while an older instruction still in EX has a longer EX
 *    latency or writes the same register (WAW); no instruction enters MEM ahead of an older one still in EX.
 *    So instructions reach MEM and WB in program order.
 *  - Branches read their operands in ID, execute in the integer unit for their latency and know their
 *    outcome in the last EX cycle (X). The outcome is forwarded: the decision is applied at the start
 *    of X+1 (the same timing as in the Tomasulo engine). No speculation: instructions
 *    after an unresolved branch are fetched and decoded but wait in ID (no EX) until the decision, and
 *    a second branch is not fetched until then. They are predicted either with a 2-bit predictor
 *    (starts at 11 = taken) that follows the lecture's state diagram (slide 78), or always as
 *    "not taken" (see BranchPrediction).
 *    A wrong prediction flushes the waiting wrong-path instructions (in IF and ID); the correct
 *    instruction is fetched in the decision cycle.
 *  - Every instruction type has its own EX latency, entered by the user (PipelineConfig).
 *  - Loads/stores use the data cache from M2 (MemorySystem). EX is the 1-cycle address calculation;
 *    MEM lasts (entered latency - 1) + hit latency (+ miss penalty on a miss), as in Tomasulo.
 *
 * Usage: create it, then call step() once per cycle (or run() to the end).
 */
public class RegularPipeline {

    // Names of the shared one-instruction stages (used in the "busy" set below)
    private static final String IF_STAGE = "IF";
    private static final String ID_STAGE = "ID";
    private static final String MEM_STAGE = "MEM";
    private static final String WB_STAGE = "WB";

    private final Program program;
    private final PipelineConfig config;
    private final RegisterFile registers;
    private final MemorySystem memory;

    /** Instructions currently in the pipeline, oldest first. */
    private final List<PipelineInstruction> inFlight = new ArrayList<>();

    /** Every instruction ever fetched (including flushed ones): the rows of the timing table. */
    private final List<PipelineInstruction> rows = new ArrayList<>();

    /** Pipeline parts already used in the current cycle (for structural hazard detection). */
    private final Set<String> busy = new HashSet<>();

    private int cycle = 0;
    private int pc = 0;                  // index of the next instruction to fetch
    private long nextSequence = 0;
    private boolean finished = false;

    /** How branches are predicted when they are fetched. Either way, the outcome is computed in the last EX cycle and applied at the start of the next cycle. */
    public enum BranchPrediction {
        /** Dynamic 2-bit predictor, starting at 11, following the lecture's state diagram (project clarifications). */
        TWO_BIT_DYNAMIC,
        /** Static: every branch is predicted not taken; fetch always continues with the next instruction. */
        PREDICT_NOT_TAKEN
    }

    private final BranchPrediction branchPrediction;

    // 2-bit branch predictor: 0 = 00, 1 = 01 (not taken), 2 = 10, 3 = 11 (taken). Starts at 11.
    // Only used in TWO_BIT_DYNAMIC mode.
    private int predictionBits = 3;
    /** The fetched branch whose decision is not applied yet. Younger instructions cannot enter EX meanwhile. */
    private PipelineInstruction unresolvedBranch = null;
    /** Branch whose last EX cycle (outcome computed) is this cycle. */
    private PipelineInstruction branchToResolve = null;
    /** Branch whose EX ended last cycle; its decision is applied at the start of this cycle. */
    private PipelineInstruction branchWriting = null;

    // Statistics
    private int completedCount = 0;
    private int mispredictions = 0;

    /**
     * Uses the dynamic 2-bit predictor (TWO_BIT_DYNAMIC).
     *
     * @param program   the parsed code (from InstructionParser)
     * @param config    execution latencies entered by the user
     * @param registers register files (may already contain preloaded values)
     * @param memory    the data memory and cache (M2), already preloaded; one per simulation
     */
    public RegularPipeline(Program program, PipelineConfig config, RegisterFile registers, MemorySystem memory) {
        this(program, config, registers, memory, BranchPrediction.TWO_BIT_DYNAMIC);
    }

    /** Same as above, choosing how branches are predicted. */
    public RegularPipeline(Program program, PipelineConfig config, RegisterFile registers, MemorySystem memory,
                           BranchPrediction branchPrediction) {
        this.program = program;
        this.config = config;
        this.registers = registers;
        this.memory = memory;
        this.branchPrediction = branchPrediction == null ? BranchPrediction.TWO_BIT_DYNAMIC : branchPrediction;
        if (program.size() == 0) {
            finished = true;
        }
    }

    // =====================================================================================
    //  Running the simulation
    // =====================================================================================

    /** Runs until the program ends. Stops with an error if it takes more than maxCycles (infinite loop). */
    public void run(int maxCycles) {
        while (!finished) {
            if (cycle >= maxCycles) {
                throw new IllegalStateException("Stopped after " + maxCycles + " cycles (infinite loop?)");
            }
            step();
        }
    }

    /** Simulates exactly one clock cycle. */
    public void step() {
        if (finished) {
            return;
        }
        cycle++;
        busy.clear();
        branchToResolve = null;

        // The branch computes its outcome in its last EX cycle (X); the outcome is forwarded and the
        // decision is applied at the START of X+1, before the stages move. On a correct prediction the
        // waiting instructions can enter EX in X+1; on a wrong one they are flushed and the correct
        // instruction is fetched in X+1.
        if (branchWriting != null) {
            PipelineInstruction decided = branchWriting;
            branchWriting = null;
            unresolvedBranch = null;
            applyBranchResolution(decided);
        }

        // Move the instructions forward, starting from the END of the pipeline.
        // This way a stage is freed before the instruction behind it tries to enter it.
        // Inside each stage the oldest instruction goes first (it has priority).
        List<PipelineInstruction> snapshot = new ArrayList<>(inFlight);
        for (PipelineInstruction p : snapshot) {
            if (p.stage.equals(PipelineInstruction.MEM)) {
                doMemStage(p);
            }
        }
        for (PipelineInstruction p : snapshot) {
            if (p.stage.equals(PipelineInstruction.EX)) {
                doExStage(p);
            }
        }
        for (PipelineInstruction p : snapshot) {
            if (p.stage.equals(PipelineInstruction.ID)) {
                doIdStage(p);
            }
        }
        for (PipelineInstruction p : snapshot) {
            if (p.stage.equals(PipelineInstruction.IF)) {
                doIfStage(p);
            }
        }

        fetch();

        // A branch whose EX ended in this cycle writes back next cycle.
        branchWriting = branchToResolve;

        // The data cache works for one cycle.
        tickMemory();

        // Instructions in WB finish at the end of this cycle and leave the pipeline.
        List<PipelineInstruction> stillInFlight = new ArrayList<>();
        for (PipelineInstruction p : inFlight) {
            if (p.stage.equals(PipelineInstruction.WB)) {
                p.stage = PipelineInstruction.DONE;
                completedCount++;
            } else {
                stillInFlight.add(p);
            }
        }
        inFlight.clear();
        inFlight.addAll(stillInFlight);

        if (inFlight.isEmpty() && unresolvedBranch == null && branchWriting == null
                && !program.hasInstructionAt(pc)) {
            finished = true;
        }
    }

    // =====================================================================================
    //  Stages
    // =====================================================================================

    /** MEM: wait for the cache (loads/stores), then go to WB. */
    private void doMemStage(PipelineInstruction p) {
        // Non-memory instructions spend exactly one cycle in MEM.
        boolean memFinished = !p.instruction.isMemory() || p.memDoneCycle != -1;

        if (!memFinished) {
            busy.add(MEM_STAGE);
            p.mark(cycle, "MEM");          // still accessing the cache
        } else if (!busy.contains(WB_STAGE)) {
            enterWb(p);
        } else {
            busy.add(MEM_STAGE);
            p.mark(cycle, PipelineInstruction.STALL);
        }
    }

    /** EX: advance one EX cycle in the functional unit, or go to MEM when EX is finished. */
    private void doExStage(PipelineInstruction p) {
        captureStoreData(p);
        if (p.exCyclesDone < p.exLatency) {
            // Move to the next EX cycle of the (pipelined) unit, if it is free.
            String nextSlot = exSlot(p.unit, p.exCyclesDone + 1);
            if (!busy.contains(nextSlot)) {
                p.exCyclesDone++;
                busy.add(nextSlot);
                p.mark(cycle, exLabel(p));
                if (p.exCyclesDone == p.exLatency) {
                    finishExecution(p);
                }
            } else {
                busy.add(exSlot(p.unit, p.exCyclesDone));
                p.mark(cycle, PipelineInstruction.STALL);
            }
            return;
        }

        // EX is finished: try to enter MEM, never ahead of an older instruction still in EX
        // (keeps completion in order even when an older instruction is held in EX, e.g. a store).
        boolean canEnter = !busy.contains(MEM_STAGE) && !olderStillInEx(p);

        // A store needs the value it writes by the start of MEM (it can be forwarded).
        if (canEnter && p.instruction.isStore() && p.operand2 == null) {
            canEnter = false;
        }

        if (canEnter) {
            enterMem(p);
        } else {
            busy.add(exSlot(p.unit, p.exCyclesDone));   // stay in the last EX cycle
            p.mark(cycle, PipelineInstruction.STALL);
        }
    }

    /** ID: wait for operands (RAW), the completion order (incl. WAW) and a free unit, then enter EX. */
    private void doIdStage(PipelineInstruction p) {
        Instruction in = p.instruction;
        String firstSlot = exSlot(p.unit, 1);
        boolean canEnter = !busy.contains(firstSlot);

        // No speculation (same as Tomasulo): an instruction after an unresolved branch is fetched and
        // decoded, but it cannot enter EX until the branch's decision.
        if (unresolvedBranch != null && p.sequence > unresolvedBranch.sequence) {
            canEnter = false;
        }

        if (canEnter) {
            // Read the registers needed in EX (store data may also be taken later, up to MEM).
            MemoryValue value1 = readOperand(p, in.getSource1());
            // FP arithmetic, integer instructions with two registers (DADD, AND, ...) and BEQ/BNE need a
            // second register (BEQZ/BNEZ have only one).
            boolean needsSource2 = in.getOpcode().isFpArithmetic()
                    || in.getFormat() == Opcode.Format.INTEGER_REGISTER
                    || (in.isBranch() && in.getSource2() != null);
            MemoryValue value2 = null;
            if (needsSource2) {
                value2 = readOperand(p, in.getSource2());
            }

            boolean rawHazard = value1 == null || (needsSource2 && value2 == null);
            if (rawHazard || hasCompletionOrderHazard(p)) {
                canEnter = false;
            } else {
                p.operand1 = value1;
                p.operand2 = value2;
                captureStoreData(p);
            }
        }

        if (canEnter) {
            p.stage = PipelineInstruction.EX;
            p.exCyclesDone = 1;
            busy.add(firstSlot);
            p.mark(cycle, exLabel(p));
            if (p.exLatency == 1) {
                finishExecution(p);
            }
        } else {
            busy.add(ID_STAGE);
            p.mark(cycle, PipelineInstruction.STALL);
        }
    }

    /** IF: go to ID when ID is free. */
    private void doIfStage(PipelineInstruction p) {
        boolean canEnter = !busy.contains(ID_STAGE);

        if (canEnter) {
            p.stage = PipelineInstruction.ID;
            busy.add(ID_STAGE);
            p.mark(cycle, "ID");
        } else {
            busy.add(IF_STAGE);
            p.mark(cycle, PipelineInstruction.STALL);
        }
    }

    /**
     * Fetches the next instruction if the IF stage is free. Branches follow the predictor.
     * As in Tomasulo, a second branch is not fetched while one is unresolved, so each branch is
     * predicted with bits already trained by the branch before it.
     */
    private void fetch() {
        if (busy.contains(IF_STAGE) || !program.hasInstructionAt(pc)) {
            return;
        }
        Instruction in = program.get(pc);
        if (in.isBranch() && unresolvedBranch != null) {
            return;
        }
        // Loads/stores: EX is the 1-cycle address calculation; their entered latency is used in MEM.
        int exCycles = in.isMemory() ? Math.min(1, latencyOf(in)) : latencyOf(in);
        PipelineInstruction p = new PipelineInstruction(nextSequence, in, unitOf(in), exCycles);
        nextSequence++;
        p.mark(cycle, "IF");
        busy.add(IF_STAGE);
        inFlight.add(p);
        rows.add(p);

        if (in.isBranch()) {
            unresolvedBranch = p;
            // 2-bit: 10 or 11 means "taken". Static predict-not-taken: never taken.
            p.predictedTaken = branchPrediction == BranchPrediction.TWO_BIT_DYNAMIC && predictionBits >= 2;
            if (p.predictedTaken) {
                pc = in.getBranchTarget();
            } else {
                pc = pc + 1;
            }
        } else {
            pc = pc + 1;
        }
    }

    // =====================================================================================
    //  Helpers for the stages
    // =====================================================================================

    /**
     * A store takes the value it writes as soon as it is available (from ID on, with forwarding),
     * and keeps it. It does not have to wait for it before MEM, but it must not read it later than
     * that: a younger instruction with a shorter latency may write the same register first (WAR).
     */
    private void captureStoreData(PipelineInstruction p) {
        if (p.instruction.isStore() && p.operand2 == null) {
            p.operand2 = readOperand(p, p.instruction.getStoreValueRegister());
        }
    }

    /** Called in the last EX cycle: ALU and FP instructions compute their result, branches their outcome. */
    private void finishExecution(PipelineInstruction p) {
        Opcode op = p.instruction.getOpcode();
        if (op.isBranch()) {
            // Outcome known at the end of EX (cycle X): forwarded, decision at the start of X+1.
            p.actualTaken = Operations.evaluateBranch(p.instruction, p.operand1, p.operand2);
            branchToResolve = p;
            return;
        }
        if (op.isFpArithmetic() || op.isIntegerArithmetic()) {
            p.result = Operations.execute(p.instruction, p.operand1, p.operand2);
            p.resultReadyCycle = cycle;   // can be forwarded from the next cycle
        }
    }

    /** Puts the instruction in MEM. Loads and stores are sent to the data cache (M2). */
    private void enterMem(PipelineInstruction p) {
        p.stage = PipelineInstruction.MEM;
        busy.add(MEM_STAGE);
        p.mark(cycle, "MEM");

        if (p.instruction.isMemory()) {
            // Same rule as Tomasulo: memory time = (entered latency - 1) + hit latency (+ miss penalty).
            if (!memory.issue(p.sequence, p.instruction, latencyOf(p.instruction) - 1)) {
                throw new IllegalStateException("No free load/store buffer for " + p.instruction);
            }
            // address = base register (read in ID) + offset
            memory.resolveAddress(p.sequence, p.operand1.asLong());
            if (p.instruction.isStore()) {
                memory.resolveStoreValue(p.sequence, toStoreValue(p.instruction.getOpcode(), p.operand2));
                // Safe: older branches are always resolved before a store reaches MEM.
                memory.authorizeStore(p.sequence);
            }
        }
    }

    /** Puts the instruction in WB and writes its result to the register file. */
    private void enterWb(PipelineInstruction p) {
        p.stage = PipelineInstruction.WB;
        busy.add(WB_STAGE);
        p.mark(cycle, "WB");

        Register destination = p.instruction.getDestination();
        if (destination != null && p.result != null) {
            registers.setValue(destination, p.result);
        }
        if (p.instruction.isLoad()) {
            memory.releaseLoad(p.sequence);   // free the load buffer in M2
        }
    }

    /** Advances the data cache by one cycle and records loads/stores that finished. */
    private void tickMemory() {
        for (MemorySystem.Completion done : memory.tick()) {
            PipelineInstruction p = findBySequence(done.sequence());
            if (p == null) {
                continue;
            }
            p.memDoneCycle = cycle;
            p.setNote(done.timing().isHit() ? "cache hit" : "cache miss");
            if (p.instruction.isLoad()) {
                p.result = toRegisterValue(done.value());
                p.resultReadyCycle = cycle;   // loaded value can be forwarded from the next cycle
            }
        }
    }

    /** Updates the predictor with the real outcome and flushes the wrong path if needed. */
    private void applyBranchResolution(PipelineInstruction branch) {
        if (branchPrediction == BranchPrediction.TWO_BIT_DYNAMIC) {
            predictionBits = nextPredictionBits(predictionBits, branch.actualTaken);
        }

        if (branch.actualTaken == branch.predictedTaken) {
            branch.setNote("predicted correctly (" + takenText(branch.actualTaken) + ")");
            return;
        }

        // Misprediction: remove every younger instruction (they are still in IF or ID: none entered EX).
        mispredictions++;
        branch.setNote("mispredicted, actually " + takenText(branch.actualTaken));
        List<PipelineInstruction> keep = new ArrayList<>();
        for (PipelineInstruction p : inFlight) {
            if (p.sequence > branch.sequence) {
                p.stage = PipelineInstruction.FLUSHED;
                p.setNote("flushed (wrong path)");
            } else {
                keep.add(p);
            }
        }
        inFlight.clear();
        inFlight.addAll(keep);
        memory.flushAfter(branch.sequence);   // nothing younger is in memory, but keep M2 in sync

        // Fetch from the correct address in this (decision) cycle.
        if (branch.actualTaken) {
            pc = branch.instruction.getBranchTarget();
        } else {
            pc = branch.instruction.getIndex() + 1;
        }
    }

    /**
     * The 2-bit predictor state diagram from the lecture (Lectures 1-2-3, slide 78):
     *
     *   11 (predict taken)     : taken -> 11, not taken -> 10
     *   10 (predict taken)     : taken -> 11, not taken -> 00
     *   01 (predict not taken) : taken -> 11, not taken -> 00
     *   00 (predict not taken) : taken -> 01, not taken -> 00
     *
     * Note this is not a simple counter: from 10 a not-taken branch goes straight to 00, and from
     * 01 a taken branch goes straight to 11. A prediction must be wrong twice before it changes.
     */
    static int nextPredictionBits(int bits, boolean taken) {
        return simulator.operations.BranchPredictor.next(bits, taken);   // same diagram as Tomasulo
    }

    /**
     * Reads a register for instruction "reader" in the current cycle, using forwarding.
     * Returns null if the value is not ready yet (RAW hazard, the reader must stall).
     */
    private MemoryValue readOperand(PipelineInstruction reader, Register register) {
        if (register == null) {
            return MemoryValue.ofLong(0);   // no register to read (LUI): nothing to wait for
        }
        if (register.isZeroRegister()) {
            return MemoryValue.ofLong(0);
        }

        // Find the youngest OLDER instruction still in the pipeline that writes this register.
        PipelineInstruction producer = null;
        for (PipelineInstruction p : inFlight) {
            if (p.sequence >= reader.sequence) {
                break;
            }
            if (register.equals(p.instruction.getDestination())) {
                producer = p;
            }
        }

        if (producer == null) {
            return registers.getValue(register);   // no one is writing it: read the register file
        }
        if (producer.resultReadyCycle != -1 && producer.resultReadyCycle < cycle) {
            return producer.result;                // forwarded value
        }
        return null;                               // not computed yet
    }

    /**
     * In-order completion (as in the instructor's practice-assignment solutions): an instruction
     * stays in ID while an older instruction is still in EX and
     *  - has a longer EX latency (the younger one would otherwise finish first), or
     *  - writes the same register (WAW).
     * Older instructions with the same or a shorter latency started earlier, so they finish first anyway.
     * Stores and branches write no register: they enter EX normally (as the S.D on lecture slide 85)
     * and only wait before MEM (see olderStillInEx).
     */
    private boolean hasCompletionOrderHazard(PipelineInstruction p) {
        Register destination = p.instruction.getDestination();
        if (destination == null) {
            return false;
        }
        for (PipelineInstruction older : inFlight) {
            if (older.sequence >= p.sequence) {
                break;
            }
            if (!older.stage.equals(PipelineInstruction.EX)) {
                continue;
            }
            if (older.exLatency > p.exLatency) {
                return true;
            }
            if (destination.equals(older.instruction.getDestination())) {
                return true;
            }
        }
        return false;
    }

    /** True if an older instruction is still in EX: then this one may not enter MEM before it. */
    private boolean olderStillInEx(PipelineInstruction p) {
        for (PipelineInstruction older : inFlight) {
            if (older.sequence >= p.sequence) {
                return false;
            }
            if (older.stage.equals(PipelineInstruction.EX)) {
                return true;
            }
        }
        return false;
    }

    private PipelineInstruction findBySequence(long sequence) {
        for (PipelineInstruction p : inFlight) {
            if (p.sequence == sequence) {
                return p;
            }
        }
        return null;
    }

    /** Which functional unit executes the instruction. */
    private String unitOf(Instruction in) {
        Opcode op = in.getOpcode();
        if (op == Opcode.ADD_D || op == Opcode.SUB_D || op == Opcode.ADD_S || op == Opcode.SUB_S) {
            return "ADD";
        }
        // The multiplier and divider are shared by FP and integer instructions (lecture slide 81).
        if (op == Opcode.MUL_D || op == Opcode.MUL_S || op == Opcode.DMUL) {
            return "MUL";
        }
        if (op == Opcode.DIV_D || op == Opcode.DIV_S || op == Opcode.DDIV) {
            return "DIV";
        }
        return "INT";   // other integer instructions, loads, stores, branches
    }

    /** Number of EX cycles of the instruction. */
    private int latencyOf(Instruction in) {
        int cycles = groupLatencyOf(in);
        if (cycles < 1) {
            throw new IllegalStateException("No latency was entered for " + in.getMnemonic());
        }
        return cycles;
    }

    /** The latency for this instruction: its own value if one was set, else its group's (0 = none). */
    private int groupLatencyOf(Instruction in) {
        if (config.hasLatency(in.getOpcode())) {
            return config.getLatency(in.getOpcode());   // latency entered for this exact instruction
        }
        String unit = unitOf(in);
        if (unit.equals("ADD")) {
            return config.getAddSubLatency();
        }
        if (unit.equals("MUL")) {
            return config.getMulLatency();
        }
        if (unit.equals("DIV")) {
            return config.getDivLatency();
        }
        if (in.isLoad()) {
            return config.getLoadLatency();
        }
        if (in.isStore()) {
            return config.getStoreLatency();
        }
        if (in.isBranch()) {
            return config.getBranchLatency();
        }
        return config.getIntegerLatency();   // ADDI, SUBI, DADD, AND, ...
    }

    /** Name of one EX cycle of a unit, e.g. "EX-MUL-3". Used for structural hazard detection. */
    private String exSlot(String unit, int exCycle) {
        return "EX-" + unit + "-" + exCycle;
    }

    /**
     * Timing-table label of one EX cycle, as in the lecture (slides 84-85):
     * FP adder A1, A2, ...; multiplier M1, M2, ...; divider D1, D2, ...;
     * integer unit "EX" for one cycle, otherwise EX1, EX2, ...
     */
    private String exLabel(PipelineInstruction p) {
        return switch (p.unit) {
            case "ADD" -> "A" + p.exCyclesDone;
            case "MUL" -> "M" + p.exCyclesDone;
            case "DIV" -> "D" + p.exCyclesDone;
            default -> p.exLatency == 1 ? "EX" : "EX" + p.exCyclesDone;
        };
    }

    /** Converts a register value into the exact value written by SW / SD / S.S / S.D. */
    private MemoryValue toStoreValue(Opcode op, MemoryValue registerValue) {
        if (op == Opcode.SW) {
            return MemoryValue.ofInt((int) registerValue.asLong());
        }
        if (op == Opcode.SD) {
            return MemoryValue.ofLong(registerValue.asLong());
        }
        if (op == Opcode.S_S) {
            return MemoryValue.ofFloat((float) registerValue.asDouble());
        }
        return MemoryValue.ofDouble(registerValue.asDouble());   // S.D
    }

    /** Converts a loaded value (4 or 8 bytes) into a register value (long or double). */
    private MemoryValue toRegisterValue(MemoryValue loaded) {
        if (loaded.registerType() == Register.Type.INTEGER) {
            return MemoryValue.ofLong(loaded.asLong());
        }
        return MemoryValue.ofDouble(loaded.asDouble());
    }

    private String takenText(boolean taken) {
        return taken ? "taken" : "not taken";
    }

    // =====================================================================================
    //  Getters for the GUI (M6)
    // =====================================================================================

    public int getCycle() {
        return cycle;
    }

    public boolean isFinished() {
        return finished;
    }

    /** All fetched instructions in fetch order: the rows of the timing table. */
    public List<PipelineInstruction> getRows() {
        return rows;
    }

    public RegisterFile getRegisters() {
        return registers;
    }

    /** The memory module (M2): use it to show the cache lines and memory bytes. */
    public MemorySystem getMemory() {
        return memory;
    }

    /** How branches are predicted in this run. */
    public BranchPrediction getBranchPrediction() {
        return branchPrediction;
    }

    /** Current predictor bits as text: "00", "01", "10" or "11" (they stay 11 in PREDICT_NOT_TAKEN mode). */
    public String getPredictionBits() {
        return "" + (predictionBits / 2) + (predictionBits % 2);
    }

    public int getCompletedCount() {
        return completedCount;
    }

    public int getMispredictions() {
        return mispredictions;
    }

    /** Cycles shown side by side in one block of the text table (keeps each line under ~120 characters). */
    public static final int DEFAULT_CYCLES_PER_BLOCK = 15;

    /** The timing table as plain text, in blocks of DEFAULT_CYCLES_PER_BLOCK cycles. */
    public String getTimingTableText() {
        return getTimingTableText(DEFAULT_CYCLES_PER_BLOCK);
    }

    /**
     * The timing table as plain text (rows = instructions, columns = cycles).
     * Long runs are split into blocks of cyclesPerBlock cycles so every line fits in a terminal
     * instead of wrapping. Rows are numbered (#) so they can be followed from block to block; a
     * block only lists the instructions that were in the pipeline during its cycles.
     * Notes (cache hit/miss, branch outcome, flushed) are listed under the table.
     */
    public String getTimingTableText(int cyclesPerBlock) {
        if (cyclesPerBlock < 1) {
            throw new IllegalArgumentException("cyclesPerBlock must be at least 1");
        }
        String nl = System.lineSeparator();
        if (cycle == 0) {
            return "(no cycles simulated yet)" + nl;
        }
        int nameWidth = "Instruction".length();
        for (PipelineInstruction row : rows) {
            nameWidth = Math.max(nameWidth, row.getInstruction().toString().length());
        }
        String rowStart = "%3s  %-" + nameWidth + "s |";

        StringBuilder sb = new StringBuilder();
        for (int first = 1; first <= cycle; first += cyclesPerBlock) {
            int last = Math.min(cycle, first + cyclesPerBlock - 1);
            if (cycle > cyclesPerBlock) {
                sb.append("Cycles ").append(first).append(" to ").append(last).append(nl);
            }
            StringBuilder header = new StringBuilder(String.format(rowStart, "#", "Instruction"));
            for (int c = first; c <= last; c++) {
                header.append(String.format(" %-5s", c));
            }
            sb.append(header.toString().stripTrailing()).append(nl);
            sb.append("-".repeat(header.length())).append(nl);

            for (int i = 0; i < rows.size(); i++) {
                PipelineInstruction row = rows.get(i);
                if (!activeBetween(row, first, last)) {
                    continue;
                }
                StringBuilder line = new StringBuilder(String.format(rowStart, i + 1, row.getInstruction()));
                for (int c = first; c <= last; c++) {
                    line.append(String.format(" %-5s", row.getLabel(c)));
                }
                sb.append(line.toString().stripTrailing()).append(nl);
            }
            sb.append(nl);
        }

        boolean hasNotes = false;
        for (int i = 0; i < rows.size(); i++) {
            String note = rows.get(i).getNote();
            if (note.isEmpty()) {
                continue;
            }
            if (!hasNotes) {
                sb.append("Notes:").append(nl);
                hasNotes = true;
            }
            sb.append(String.format("%3d  %-" + nameWidth + "s  %s", i + 1, rows.get(i).getInstruction(), note))
                    .append(nl);
        }
        return sb.toString();
    }

    private static boolean activeBetween(PipelineInstruction row, int first, int last) {
        for (int c = first; c <= last; c++) {
            if (!row.getLabel(c).isEmpty()) {
                return true;
            }
        }
        return false;
    }
}
