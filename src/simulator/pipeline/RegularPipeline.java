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

public class RegularPipeline {

    private static final String IF_STAGE = "IF";
    private static final String ID_STAGE = "ID";
    private static final String MEM_STAGE = "MEM";
    private static final String WB_STAGE = "WB";

    private final Program program;
    private final PipelineConfig config;
    private final RegisterFile registers;
    private final MemorySystem memory;

    private final List<PipelineInstruction> inFlight = new ArrayList<>();

    private final List<PipelineInstruction> rows = new ArrayList<>();

    private final Set<String> busy = new HashSet<>();

    private int cycle = 0;
    private int pc = 0;
    private long nextSequence = 0;
    private boolean finished = false;

    public enum BranchPrediction {
        TWO_BIT_DYNAMIC,
        PREDICT_NOT_TAKEN
    }

    private final BranchPrediction branchPrediction;

    private int predictionBits = 3;
    private PipelineInstruction unresolvedBranch = null;
    private PipelineInstruction branchToResolve = null;
    private PipelineInstruction pendingBranch = null;

    private int completedCount = 0;
    private int mispredictions = 0;

    public RegularPipeline(Program program, PipelineConfig config, RegisterFile registers, MemorySystem memory) {
        this(program, config, registers, memory, BranchPrediction.TWO_BIT_DYNAMIC);
    }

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

    public void run(int maxCycles) {
        while (!finished) {
            if (cycle >= maxCycles) {
                throw new IllegalStateException("Stopped after " + maxCycles + " cycles (infinite loop?)");
            }
            step();
        }
    }

    public void step() {
        if (finished) {
            return;
        }
        cycle++;
        busy.clear();
        branchToResolve = null;

        if (pendingBranch != null) {
            PipelineInstruction decided = pendingBranch;
            pendingBranch = null;
            unresolvedBranch = null;
            applyBranchResolution(decided);
        }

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

        pendingBranch = branchToResolve;

        tickMemory();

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

        if (inFlight.isEmpty() && unresolvedBranch == null && pendingBranch == null
                && !program.hasInstructionAt(pc)) {
            finished = true;
        }
    }

    private void doMemStage(PipelineInstruction p) {
        boolean memFinished = !p.instruction.isMemory() || p.memDoneCycle != -1;

        if (!memFinished) {
            busy.add(MEM_STAGE);
            p.mark(cycle, "MEM");
        } else if (!busy.contains(WB_STAGE)) {
            enterWb(p);
        } else {
            busy.add(MEM_STAGE);
            p.mark(cycle, PipelineInstruction.STALL);
        }
    }

    private void doExStage(PipelineInstruction p) {
        captureStoreData(p);
        if (p.exCyclesDone < p.exLatency) {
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

        boolean canEnter = !busy.contains(MEM_STAGE);

        if (canEnter && p.instruction.isStore() && p.operand2 == null) {
            canEnter = false;
        }

        if (canEnter) {
            enterMem(p);
        } else {
            busy.add(exSlot(p.unit, p.exCyclesDone));
            p.mark(cycle, PipelineInstruction.STALL);
        }
    }

    private void doIdStage(PipelineInstruction p) {
        Instruction in = p.instruction;
        String firstSlot = exSlot(p.unit, 1);
        boolean canEnter = !busy.contains(firstSlot);

        if (unresolvedBranch != null && p.sequence > unresolvedBranch.sequence) {
            canEnter = false;
        }

        if (canEnter) {
            MemoryValue value1 = readOperand(p, in.getSource1());
            boolean needsSource2 = in.getOpcode().isFpArithmetic()
                    || in.getFormat() == Opcode.Format.INTEGER_REGISTER
                    || (in.isBranch() && in.getSource2() != null);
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

    private void fetch() {
        if (busy.contains(IF_STAGE) || !program.hasInstructionAt(pc)) {
            return;
        }
        Instruction in = program.get(pc);
        if (in.isBranch() && unresolvedBranch != null) {
            return;
        }
        int exCycles = in.isMemory() ? Math.min(1, latencyOf(in)) : latencyOf(in);
        PipelineInstruction p = new PipelineInstruction(nextSequence, in, unitOf(in), exCycles);
        nextSequence++;
        p.mark(cycle, "IF");
        busy.add(IF_STAGE);
        inFlight.add(p);
        rows.add(p);

        if (in.isBranch()) {
            unresolvedBranch = p;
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

    private void captureStoreData(PipelineInstruction p) {
        if (p.instruction.isStore() && p.operand2 == null) {
            p.operand2 = readOperand(p, p.instruction.getStoreValueRegister());
        }
    }

    private void finishExecution(PipelineInstruction p) {
        Opcode op = p.instruction.getOpcode();
        if (op.isBranch()) {
            p.actualTaken = Operations.evaluateBranch(p.instruction, p.operand1, p.operand2);
            branchToResolve = p;
            return;
        }
        if (op.isFpArithmetic() || op.isIntegerArithmetic()) {
            p.result = Operations.execute(p.instruction, p.operand1, p.operand2);
            p.resultReadyCycle = cycle;
        }
    }

    private void enterMem(PipelineInstruction p) {
        p.stage = PipelineInstruction.MEM;
        busy.add(MEM_STAGE);
        p.mark(cycle, "MEM");

        if (p.instruction.isMemory()) {
            if (!memory.issue(p.sequence, p.instruction, latencyOf(p.instruction) - 1)) {
                throw new IllegalStateException("No free load/store buffer for " + p.instruction);
            }
            memory.resolveAddress(p.sequence, p.operand1.asLong());
            if (p.instruction.isStore()) {
                memory.resolveStoreValue(p.sequence, toStoreValue(p.instruction.getOpcode(), p.operand2));
                memory.authorizeStore(p.sequence);
            }
        }
    }

    private void enterWb(PipelineInstruction p) {
        p.stage = PipelineInstruction.WB;
        busy.add(WB_STAGE);
        p.mark(cycle, "WB");

        Register destination = p.instruction.getDestination();
        if (destination != null && p.result != null) {
            registers.setValue(destination, p.result);
        }
        if (p.instruction.isLoad()) {
            memory.releaseLoad(p.sequence);
        }
    }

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
                p.resultReadyCycle = cycle;
            }
        }
    }

    private void applyBranchResolution(PipelineInstruction branch) {
        if (branchPrediction == BranchPrediction.TWO_BIT_DYNAMIC) {
            predictionBits = nextPredictionBits(predictionBits, branch.actualTaken);
        }

        if (branch.actualTaken == branch.predictedTaken) {
            branch.setNote("predicted correctly (" + takenText(branch.actualTaken) + ")");
            return;
        }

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
        memory.flushAfter(branch.sequence);

        if (branch.actualTaken) {
            pc = branch.instruction.getBranchTarget();
        } else {
            pc = branch.instruction.getIndex() + 1;
        }
    }

    static int nextPredictionBits(int bits, boolean taken) {
        return simulator.operations.BranchPredictor.next(bits, taken);
    }

    private MemoryValue readOperand(PipelineInstruction reader, Register register) {
        if (register == null) {
            return MemoryValue.ofLong(0);
        }
        if (register.isZeroRegister()) {
            return MemoryValue.ofLong(0);
        }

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
            return registers.getValue(register);
        }
        if (producer.resultReadyCycle != -1 && producer.resultReadyCycle < cycle) {
            return producer.result;
        }
        return null;
    }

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

    private String unitOf(Instruction in) {
        Opcode op = in.getOpcode();
        if (op == Opcode.ADD_D || op == Opcode.SUB_D || op == Opcode.ADD_S || op == Opcode.SUB_S) {
            return "ADD";
        }
        if (op == Opcode.MUL_D || op == Opcode.MUL_S || op == Opcode.DMUL) {
            return "MUL";
        }
        if (op == Opcode.DIV_D || op == Opcode.DIV_S || op == Opcode.DDIV) {
            return "DIV";
        }
        return "INT";
    }

    private int latencyOf(Instruction in) {
        int cycles = groupLatencyOf(in);
        if (cycles < 1) {
            throw new IllegalStateException("No latency was entered for " + in.getMnemonic());
        }
        return cycles;
    }

    private int groupLatencyOf(Instruction in) {
        if (config.hasLatency(in.getOpcode())) {
            return config.getLatency(in.getOpcode());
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
        return config.getIntegerLatency();
    }

    private String exSlot(String unit, int exCycle) {
        return "EX-" + unit + "-" + exCycle;
    }

    private String exLabel(PipelineInstruction p) {
        return switch (p.unit) {
            case "ADD" -> "A" + p.exCyclesDone;
            case "MUL" -> "M" + p.exCyclesDone;
            case "DIV" -> "D" + p.exCyclesDone;
            default -> p.exLatency == 1 ? "EX" : "EX" + p.exCyclesDone;
        };
    }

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
        return MemoryValue.ofDouble(registerValue.asDouble());
    }

    private MemoryValue toRegisterValue(MemoryValue loaded) {
        if (loaded.registerType() == Register.Type.INTEGER) {
            return MemoryValue.ofLong(loaded.asLong());
        }
        return MemoryValue.ofDouble(loaded.asDouble());
    }

    private String takenText(boolean taken) {
        return taken ? "taken" : "not taken";
    }

    public int getCycle() {
        return cycle;
    }

    public boolean isFinished() {
        return finished;
    }

    public List<PipelineInstruction> getRows() {
        return rows;
    }

    public RegisterFile getRegisters() {
        return registers;
    }

    public MemorySystem getMemory() {
        return memory;
    }

    public BranchPrediction getBranchPrediction() {
        return branchPrediction;
    }

    public String getPredictionBits() {
        return "" + (predictionBits / 2) + (predictionBits % 2);
    }

    public int getCompletedCount() {
        return completedCount;
    }

    public int getMispredictions() {
        return mispredictions;
    }

    public static final int DEFAULT_CYCLES_PER_BLOCK = 15;

    public String getTimingTableText() {
        return getTimingTableText(DEFAULT_CYCLES_PER_BLOCK);
    }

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
