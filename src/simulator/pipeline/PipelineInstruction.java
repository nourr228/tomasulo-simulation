package simulator.pipeline;

import java.util.HashMap;
import java.util.Map;

import simulator.memory.MemoryValue;
import simulator.model.Instruction;

public class PipelineInstruction {

    public static final String IF = "IF";
    public static final String ID = "ID";
    public static final String EX = "EX";
    public static final String MEM = "MEM";
    public static final String WB = "WB";
    public static final String DONE = "DONE";
    public static final String FLUSHED = "FLUSHED";

    public static final String STALL = "Stall";

    final long sequence;
    final Instruction instruction;
    final String unit;
    final int exLatency;

    String stage = IF;
    int exCyclesDone = 0;
    int memDoneCycle = -1;

    MemoryValue operand1;
    MemoryValue operand2;
    MemoryValue result;
    int resultReadyCycle = -1;

    boolean predictedTaken;
    boolean actualTaken;

    private final Map<Integer, String> timeline = new HashMap<>();
    private String note = "";

    PipelineInstruction(long sequence, Instruction instruction, String unit, int exLatency) {
        this.sequence = sequence;
        this.instruction = instruction;
        this.unit = unit;
        this.exLatency = exLatency;
    }

    void mark(int cycle, String label) {
        timeline.put(cycle, label);
    }

    void setNote(String note) {
        this.note = note;
    }

    public String getLabel(int cycle) {
        String label = timeline.get(cycle);
        return label == null ? "" : label;
    }

    public Instruction getInstruction() {
        return instruction;
    }

    public long getSequence() {
        return sequence;
    }

    public String getStage() {
        return stage;
    }

    public boolean isFlushed() {
        return stage.equals(FLUSHED);
    }

    public String getNote() {
        return note;
    }

    @Override
    public String toString() {
        return instruction.toString();
    }
}
