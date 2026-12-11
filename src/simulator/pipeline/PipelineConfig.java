package simulator.pipeline;

import java.util.EnumMap;
import java.util.Map;

import simulator.model.Opcode;

/**
 * Execution latencies (in cycles) entered by the user for the regular pipeline.
 * The project lets the user enter the "execution latency for each type of instruction".
 *
 * Each value is the number of EX cycles of that instruction type:
 *   - addSubLatency : ADD.D, SUB.D (and .S)                        -> FP adder,   labels A1, A2, ...
 *   - mulLatency    : MUL.D (and .S) and integer DMUL (shared unit) -> multiplier, labels M1, M2, ...
 *   - divLatency    : DIV.D (and .S) and integer DDIV (shared unit) -> divider,    labels D1, D2, ...
 *   - integerLatency: other integer instructions (ADDI, SUBI, DADD, AND, SLT, DSLL, ...)
 *   - loadLatency   : LW, LD, L.S, L.D   (EX = address calculation)
 *   - storeLatency  : SW, SD, S.S, S.D   (EX = address calculation)
 *   - branchLatency : BEQ, BNE, BEQZ, BNEZ
 *
 * Loads and stores then spend the cache time in MEM (hit latency, plus the miss penalty on a miss).
 * A branch executes in the integer unit for its latency and knows its outcome in its last EX cycle
 * (same as Tomasulo).
 *
 * A latency can also be set for ONE instruction (opcode) with setLatency, e.g. ADD.D = 2 and
 * SUB.D = 3. That value wins over the group value above; opcodes without one use the group value.
 */
public class PipelineConfig {

    private final int addSubLatency;
    private final int mulLatency;
    private final int divLatency;
    private final int integerLatency;
    private final int loadLatency;
    private final int storeLatency;
    private final int branchLatency;
    private final Map<Opcode, Integer> opcodeLatencies = new EnumMap<>(Opcode.class);

    /** All seven latencies, as entered by the user. */
    public PipelineConfig(int addSubLatency, int mulLatency, int divLatency, int integerLatency,
                          int loadLatency, int storeLatency, int branchLatency) {
        if (addSubLatency < 1 || mulLatency < 1 || divLatency < 1 || integerLatency < 1
                || loadLatency < 1 || storeLatency < 1 || branchLatency < 1) {
            throw new IllegalArgumentException("Every latency must be at least 1 cycle");
        }
        this.addSubLatency = addSubLatency;
        this.mulLatency = mulLatency;
        this.divLatency = divLatency;
        this.integerLatency = integerLatency;
        this.loadLatency = loadLatency;
        this.storeLatency = storeLatency;
        this.branchLatency = branchLatency;
    }

    /**
     * No latencies yet: every instruction the code uses must then be given its own latency
     * with setLatency (this is what Main does with the values the user types). Running an
     * instruction that has no latency is an error, never a hidden default.
     */
    public static PipelineConfig userEntered() {
        return new PipelineConfig();
    }

    private PipelineConfig() {
        this.addSubLatency = 0;
        this.mulLatency = 0;
        this.divLatency = 0;
        this.integerLatency = 0;
        this.loadLatency = 0;
        this.storeLatency = 0;
        this.branchLatency = 0;
    }

    /** Short form: loads, stores and branches take 1 EX cycle, as in the lecture's integer unit. */
    public PipelineConfig(int addSubLatency, int mulLatency, int divLatency, int integerLatency) {
        this(addSubLatency, mulLatency, divLatency, integerLatency, 1, 1, 1);
    }

    public int getAddSubLatency() {
        return addSubLatency;
    }

    public int getMulLatency() {
        return mulLatency;
    }

    public int getDivLatency() {
        return divLatency;
    }

    public int getIntegerLatency() {
        return integerLatency;
    }

    public int getLoadLatency() {
        return loadLatency;
    }

    public int getStoreLatency() {
        return storeLatency;
    }

    public int getBranchLatency() {
        return branchLatency;
    }

    /** Sets the EX latency of one instruction (opcode); it wins over the group value. */
    public PipelineConfig setLatency(Opcode opcode, int cycles) {
        if (cycles < 1) {
            throw new IllegalArgumentException("Every latency must be at least 1 cycle");
        }
        opcodeLatencies.put(opcode, cycles);
        return this;
    }

    /** True if a latency was set for this exact opcode with setLatency. */
    public boolean hasLatency(Opcode opcode) {
        return opcodeLatencies.containsKey(opcode);
    }

    /** The latency set for this exact opcode with setLatency (only valid if hasLatency is true). */
    public int getLatency(Opcode opcode) {
        return opcodeLatencies.get(opcode);
    }
}
