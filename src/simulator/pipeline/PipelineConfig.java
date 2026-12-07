package simulator.pipeline;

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
 * A branch is still resolved in ID (lecture), so its latency only sets how long it uses the
 * integer unit in EX.
 */
public class PipelineConfig {

    private final int addSubLatency;
    private final int mulLatency;
    private final int divLatency;
    private final int integerLatency;
    private final int loadLatency;
    private final int storeLatency;
    private final int branchLatency;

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
}
