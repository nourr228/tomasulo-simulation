package simulator.pipeline;

/**
 * Execution latencies (in cycles) entered by the user for the regular pipeline.
 *
 * Each value is the number of EX cycles of that instruction type:
 *   - addSubLatency : ADD.D, SUB.D (and .S)
 *   - mulLatency    : MUL.D (and .S) and integer DMUL (they share the multiplier)
 *   - divLatency    : DIV.D (and .S) and integer DDIV (they share the divider)
 *   - integerLatency: all other integer instructions (ADDI, DADD, AND, SLT, DSLL, ...)
 *
 * Loads, stores and branches always spend 1 cycle in EX (address calculation).
 * The time a load/store spends in MEM comes from the cache (hit latency + miss penalty).
 */
public class PipelineConfig {

    private final int addSubLatency;
    private final int mulLatency;
    private final int divLatency;
    private final int integerLatency;

    public PipelineConfig(int addSubLatency, int mulLatency, int divLatency, int integerLatency) {
        if (addSubLatency < 1 || mulLatency < 1 || divLatency < 1 || integerLatency < 1) {
            throw new IllegalArgumentException("Every latency must be at least 1 cycle");
        }
        this.addSubLatency = addSubLatency;
        this.mulLatency = mulLatency;
        this.divLatency = divLatency;
        this.integerLatency = integerLatency;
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
}
