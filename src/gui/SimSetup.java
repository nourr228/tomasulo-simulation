package gui;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import simulator.memory.MemoryConfig;
import simulator.memory.MemoryValue;
import simulator.model.Instruction;
import simulator.model.Opcode;
import simulator.model.Program;
import simulator.model.Register;
import simulator.model.SimulationConfig;
import simulator.pipeline.PipelineConfig;

/**
 * Everything the user enters in the setup wizard, in one object. The wizard fills it step by
 * step, the review screen reads it, and {@link SimulationRunner} turns it into the engine
 * configuration (Tomasulo's {@link SimulationConfig} or the regular pipeline's {@link PipelineConfig}).
 *
 * Nothing here has a default value except the memory size (fixed at {@link #MEMORY_SIZE} bytes)
 * and the initial memory contents required by the project clarifications.
 */
public final class SimSetup {

    /** Byte-addressable data memory size. Fixed by the code, so it is shown but not asked. */
    public static final int MEMORY_SIZE = 1024;

    /** Stops programs with an infinite loop. */
    public static final int MAX_CYCLES = 1000;

    /**
     * Upper bound on recorded rows over all snapshots (each cycle keeps every instruction seen so far).
     * Keeps memory bounded for very long runs; normal course programs use a tiny fraction of it.
     */
    public static final long MAX_RECORDED_ROWS = 1_500_000;

    public enum Mode {
        TOMASULO("Tomasulo (out-of-order)"),
        PIPELINE("Regular pipeline (in-order, 5 stages)");

        public final String title;
        Mode(String title) { this.title = title; }
        @Override public String toString() { return title; }
    }

    /** How a preloaded memory value is stored (which load reads it back). */
    public enum MemType {
        DOUBLE("Double (L.D)", 8), LONG("Integer 64-bit (LD)", 8), INT("Integer 32-bit (LW)", 4);
        public final String title;
        public final int bytes;
        MemType(String title, int bytes) { this.title = title; this.bytes = bytes; }
        @Override public String toString() { return title; }
    }

    public record MemInit(int address, MemType type, String value) {
        public MemoryValue toValue() {
            return switch (type) {
                case DOUBLE -> MemoryValue.ofDouble(Double.parseDouble(value));
                case LONG -> MemoryValue.ofLong(Long.parseLong(value));
                case INT -> MemoryValue.ofInt(Integer.parseInt(value));
            };
        }
    }

    // ---------- Step 1-2: architecture and program ----------
    public Mode mode;
    public String sourceName = "untitled.txt";
    public String sourceCode = "";
    public Program program;

    // ---------- Step 3: latency of every instruction type used by the program ----------
    public final Map<Opcode, Integer> latencies = new EnumMap<>(Opcode.class);

    // ---------- Step 4: station and buffer sizes (Tomasulo) ----------
    public Integer addStations, mulStations, intStations, loadBuffers, storeBuffers;

    // ---------- Step 5: cache ----------
    public Integer cacheSize, blockSize, hitLatency, missPenalty;

    // ---------- Step 6-7: initial registers and memory ----------
    public final Map<Register, MemoryValue> registers = new TreeMap<>();
    public final List<MemInit> memory = new ArrayList<>(courseMemory());

    /** The 10 doubles the project clarifications require at addresses 0-79. */
    public static List<MemInit> courseMemory() {
        double[] values = {4, 2, 3, 6, 5, 10, 7, 8, 9, 9};
        List<MemInit> list = new ArrayList<>();
        for (int i = 0; i < values.length; i++) list.add(new MemInit(i * 8, MemType.DOUBLE, Ui.num(values[i])));
        return list;
    }

    /**
     * The instruction types the program uses, in order of first appearance, with the names they
     * were written with (e.g. ADDI written as DADDI).
     */
    public Map<Opcode, List<String>> usedOpcodes() {
        Map<Opcode, List<String>> used = new LinkedHashMap<>();
        if (program == null) return used;
        for (Instruction in : program.getInstructions()) {
            List<String> names = used.computeIfAbsent(in.getOpcode(), o -> new ArrayList<>());
            if (!names.contains(in.getMnemonic())) names.add(in.getMnemonic());
        }
        return used;
    }

    public boolean usesMemory() {
        return program != null && program.getInstructions().stream().anyMatch(Instruction::isMemory);
    }

    public long branchCount() {
        return program == null ? 0 : program.getInstructions().stream().filter(Instruction::isBranch).count();
    }

    /** Category of an opcode, as shown in the latency step and the review. */
    public static String category(Opcode op) {
        if (op.isLoad()) return "Load";
        if (op.isStore()) return "Store";
        if (op.isBranch()) return "Branch";
        if (op.isIntegerArithmetic()) return "Integer";
        return switch (op) {
            case ADD_D, ADD_S, SUB_D, SUB_S -> "FP add / sub";
            case MUL_D, MUL_S -> "FP multiply";
            case DIV_D, DIV_S -> "FP divide";
            default -> "Other";
        };
    }

    public MemoryConfig memoryConfig() {
        boolean tomasulo = mode == Mode.TOMASULO;
        return new MemoryConfig(MEMORY_SIZE, cacheSize, blockSize, hitLatency, missPenalty,
                tomasulo ? loadBuffers : 1, tomasulo ? storeBuffers : 1);
    }

    /** Tomasulo configuration. Instruction types the program never uses get 1 (they are never executed). */
    public SimulationConfig tomasuloConfig() {
        Map<Opcode, Integer> all = new EnumMap<>(Opcode.class);
        for (Opcode op : Opcode.values()) all.put(op, latencies.getOrDefault(op, 1));
        Map<Integer, MemoryValue> mem = new LinkedHashMap<>();
        for (MemInit m : memory) mem.put(m.address(), m.toValue());
        return new SimulationConfig(addStations, mulStations, intStations, intStations, all, memoryConfig(),
                registers, mem);
    }

    /** Regular pipeline configuration: one latency per instruction type used by the program. */
    public PipelineConfig pipelineConfig() {
        PipelineConfig config = PipelineConfig.userEntered();
        for (Opcode op : usedOpcodes().keySet()) config.setLatency(op, latencies.getOrDefault(op, 1));
        return config;
    }
}
