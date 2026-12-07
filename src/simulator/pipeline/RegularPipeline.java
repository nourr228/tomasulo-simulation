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
 *  - WAW hazards: an instruction cannot enter EX while an older instruction that writes the
 *    same register is still in EX (so registers are always written in program order).
 *  - Branches are resolved at the end of ID using a 2-bit predictor (starts at 11 = taken).
 *    A wrong prediction flushes the one wrongly fetched instruction (1 cycle penalty).
 *  - Loads/stores use the data cache from M2 (MemorySystem); their MEM stage lasts
 *    hit latency (+ miss penalty on a miss).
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

    // 2-bit branch predictor: 0 = 00, 1 = 01 (not taken), 2 = 10, 3 = 11 (taken). Starts at 11.
    private int predictionBits = 3;
    private PipelineInstruction branchToResolve = null;

    // Statistics
    private int completedCount = 0;
    private int mispredictions = 0;

    /**
     * @param program   the parsed code (from InstructionParser)
     * @param config    execution latencies entered by the user
     * @param registers register files (may already contain preloaded values)
     * @param memory    the data memory and cache (M2), already preloaded; one per simulation
     */
    public RegularPipeline(Program program, PipelineConfig config, RegisterFile registers, MemorySystem memory) {
        this.program = program;
        this.config = config;
        this.registers = registers;
        this.memory = memory;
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

        // The branch outcome is known at the END of its ID cycle, after this cycle's fetch.
        applyBranchResolution();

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

        if (inFlight.isEmpty() && !program.hasInstructionAt(pc)) {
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

        // EX is finished: try to enter MEM.
        boolean canEnter = !busy.contains(MEM_STAGE);

        // A store needs the value it writes at the start of MEM (it can be forwarded).
        if (canEnter && p.instruction.isStore()) {
            MemoryValue value = readOperand(p, p.instruction.getStoreValueRegister());
            if (value == null) {
                canEnter = false;
            } else {
                p.operand2 = value;
            }
        }

        if (canEnter) {
            enterMem(p);
        } else {
            busy.add(exSlot(p.unit, p.exCyclesDone));   // stay in the last EX cycle
            p.mark(cycle, PipelineInstruction.STALL);
        }
    }

    /** ID: wait for operands (RAW), WAW hazards and a free unit, then enter EX. */
    private void doIdStage(PipelineInstruction p) {
        Instruction in = p.instruction;
        String firstSlot = exSlot(p.unit, 1);
        boolean canEnter = !busy.contains(firstSlot);

        // A branch already read its operands and was resolved when it entered ID.
        if (canEnter && !in.isBranch()) {
            // Read the registers needed in EX (store data is read later, in MEM).
            MemoryValue value1 = readOperand(p, in.getSource1());
            // FP arithmetic and integer instructions with two registers (DADD, AND, ...) need a second register.
            boolean needsSource2 = in.getOpcode().isFpArithmetic()
                    || in.getFormat() == Opcode.Format.INTEGER_REGISTER;
            MemoryValue value2 = null;
            if (needsSource2) {
                value2 = readOperand(p, in.getSource2());
            }

            boolean rawHazard = value1 == null || (needsSource2 && value2 == null);
            if (rawHazard || hasWawHazard(p)) {
                canEnter = false;
            } else {
                p.operand1 = value1;
                p.operand2 = value2;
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

    /** IF: go to ID when ID is free. A branch also needs its operands, because it is resolved in ID. */
    private void doIfStage(PipelineInstruction p) {
        boolean canEnter = !busy.contains(ID_STAGE);

        if (canEnter && p.instruction.isBranch()) {
            MemoryValue value1 = readOperand(p, p.instruction.getSource1());
            MemoryValue value2 = null;
            if (p.instruction.getSource2() != null) {      // BEQZ / BNEZ have only one source
                value2 = readOperand(p, p.instruction.getSource2());
            }
            boolean ready = value1 != null && (p.instruction.getSource2() == null || value2 != null);
            if (ready) {
                p.operand1 = value1;
                p.operand2 = value2;
            } else {
                canEnter = false;
            }
        }

        if (canEnter) {
            p.stage = PipelineInstruction.ID;
            busy.add(ID_STAGE);
            p.mark(cycle, "ID");
            if (p.instruction.isBranch()) {
                // Compare the registers now; the outcome is applied at the end of this cycle.
                p.actualTaken = Operations.evaluateBranch(p.instruction, p.operand1, p.operand2);
                branchToResolve = p;
            }
        } else {
            busy.add(IF_STAGE);
            p.mark(cycle, PipelineInstruction.STALL);
        }
    }

    /** Fetches the next instruction if the IF stage is free. Branches follow the predictor. */
    private void fetch() {
        if (busy.contains(IF_STAGE) || !program.hasInstructionAt(pc)) {
            return;
        }
        Instruction in = program.get(pc);
        PipelineInstruction p = new PipelineInstruction(nextSequence, in, unitOf(in), latencyOf(in));
        nextSequence++;
        p.mark(cycle, "IF");
        busy.add(IF_STAGE);
        inFlight.add(p);
        rows.add(p);

        if (in.isBranch()) {
            p.predictedTaken = predictionBits >= 2;      // 10 or 11 means "taken"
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

    /** Called in the last EX cycle: ALU and FP instructions compute their result here. */
    private void finishExecution(PipelineInstruction p) {
        Opcode op = p.instruction.getOpcode();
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
            if (!memory.issue(p.sequence, p.instruction)) {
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
    private void applyBranchResolution() {
        if (branchToResolve == null) {
            return;
        }
        PipelineInstruction branch = branchToResolve;

        // Standard 2-bit saturating counter
        if (branch.actualTaken) {
            predictionBits = Math.min(3, predictionBits + 1);
        } else {
            predictionBits = Math.max(0, predictionBits - 1);
        }

        if (branch.actualTaken == branch.predictedTaken) {
            branch.setNote("predicted correctly (" + takenText(branch.actualTaken) + ")");
            return;
        }

        // Misprediction: remove every younger instruction (only the one in IF can exist here).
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

        // Fetch from the correct address in the next cycle.
        if (branch.actualTaken) {
            pc = branch.instruction.getBranchTarget();
        } else {
            pc = branch.instruction.getIndex() + 1;
        }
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

    /** True if an older instruction writing the same register is still in EX (WAW hazard). */
    private boolean hasWawHazard(PipelineInstruction p) {
        Register destination = p.instruction.getDestination();
        if (destination == null) {
            return false;
        }
        for (PipelineInstruction older : inFlight) {
            if (older.sequence >= p.sequence) {
                break;
            }
            if (destination.equals(older.instruction.getDestination())
                    && older.stage.equals(PipelineInstruction.EX)) {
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
        if (in.getOpcode().isIntegerArithmetic()) {
            return config.getIntegerLatency();
        }
        return 1;   // loads, stores and branches: one cycle (address calculation)
    }

    /** Name of one EX cycle of a unit, e.g. "EX-MUL-3". Used for structural hazard detection. */
    private String exSlot(String unit, int exCycle) {
        return "EX-" + unit + "-" + exCycle;
    }

    /** "EX" for 1-cycle instructions, otherwise "EX1", "EX2", ... */
    private String exLabel(PipelineInstruction p) {
        if (p.exLatency == 1) {
            return "EX";
        }
        return "EX" + p.exCyclesDone;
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

    /** Current predictor bits as text: "00", "01", "10" or "11". */
    public String getPredictionBits() {
        return "" + (predictionBits / 2) + (predictionBits % 2);
    }

    public int getCompletedCount() {
        return completedCount;
    }

    public int getMispredictions() {
        return mispredictions;
    }

    /** The timing table as plain text (rows = instructions, columns = cycles). */
    public String getTimingTableText() {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format("%-24s", "Instruction"));
        for (int c = 1; c <= cycle; c++) {
            sb.append(String.format("%-5s", c));
        }
        sb.append(System.lineSeparator());

        for (PipelineInstruction row : rows) {
            sb.append(String.format("%-24s", row.getInstruction()));
            for (int c = 1; c <= cycle; c++) {
                sb.append(String.format("%-5s", row.getLabel(c)));
            }
            sb.append(row.getNote());
            sb.append(System.lineSeparator());
        }
        return sb.toString();
    }
}
