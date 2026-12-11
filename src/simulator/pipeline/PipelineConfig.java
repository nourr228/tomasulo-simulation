package simulator.pipeline;

import java.util.EnumMap;
import java.util.Map;

import simulator.model.Opcode;

public class PipelineConfig {

    private final int addSubLatency;
    private final int mulLatency;
    private final int divLatency;
    private final int integerLatency;
    private final int loadLatency;
    private final int storeLatency;
    private final int branchLatency;
    private final Map<Opcode, Integer> opcodeLatencies = new EnumMap<>(Opcode.class);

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

    public PipelineConfig setLatency(Opcode opcode, int cycles) {
        if (cycles < 1) {
            throw new IllegalArgumentException("Every latency must be at least 1 cycle");
        }
        opcodeLatencies.put(opcode, cycles);
        return this;
    }

    public boolean hasLatency(Opcode opcode) {
        return opcodeLatencies.containsKey(opcode);
    }

    public int getLatency(Opcode opcode) {
        return opcodeLatencies.get(opcode);
    }
}
