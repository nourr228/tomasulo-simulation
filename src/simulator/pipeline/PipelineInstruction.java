package simulator.pipeline;

import java.util.HashMap;
import java.util.Map;

import simulator.memory.MemoryValue;
import simulator.model.Instruction;

/**
 * One instruction while it flows through the pipeline (a "dynamic" instruction).
 *
 * The same line of code can be fetched many times in a loop, so every fetch gets a new
 * PipelineInstruction with its own sequence number. Each one is also one row of the
 * timing table: for every cycle we remember what it was doing (IF, ID, EX1, MEM, WB or "-").
 */
public class PipelineInstruction {

    // Stage names
    public static final String IF = "IF";
    public static final String ID = "ID";
    public static final String EX = "EX";
    public static final String MEM = "MEM";
    public static final String WB = "WB";
    public static final String DONE = "DONE";
    public static final String FLUSHED = "FLUSHED";

    /** Label used in the timing table when the instruction is stalled (as in the lecture tables). */
    public static final String STALL = "Stall";

    // ---------- Fixed information ----------
    final long sequence;            // 0, 1, 2, ... in fetch order (unique per fetch)
    final Instruction instruction;  // the parsed instruction (from M3)
    final String unit;              // functional unit used in EX: INT, ADD, MUL or DIV
    final int exLatency;            // number of EX cycles

    // ---------- Progress in the pipeline ----------
    String stage = IF;
    int exCyclesDone = 0;           // how many EX cycles are finished
    int memDoneCycle = -1;          // cycle in which the data cache finished this load/store

    // ---------- Values ----------
    MemoryValue operand1;           // source1 value (or base register of a load/store)
    MemoryValue operand2;           // source2 value (or the value a store writes)
    MemoryValue result;             // the value this instruction will write to its register
    int resultReadyCycle = -1;      // cycle at whose end the result can be forwarded

    // ---------- Branch information ----------
    boolean predictedTaken;
    boolean actualTaken;

    // ---------- Timing table row ----------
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

    // ---------- Getters used by the GUI ----------

    /** What the instruction did in this cycle ("IF", "EX", "M3", "A1", "Stall", ...) or "" if it was not in the pipeline. */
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

    /** Extra information such as "flushed (branch mispredicted)" or "MEM miss". */
    public String getNote() {
        return note;
    }

    @Override
    public String toString() {
        return instruction.toString();
    }
}
