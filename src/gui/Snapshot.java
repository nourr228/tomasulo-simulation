package gui;

import java.awt.Color;
import java.util.List;
import java.util.Map;
import java.util.function.IntFunction;
import simulator.memory.DataCache;
import simulator.model.SimulationState;

/**
 * Everything the GUI shows for one clock cycle, recorded once while the simulation runs.
 * Keeping one snapshot per cycle is what lets the user move backwards and forwards freely.
 *
 * Shared by both architectures; the Tomasulo-only part is {@link #tomasulo} (null for the
 * regular pipeline) and the pipeline-only part is {@link #lanes} / {@link #predictorBits}.
 */
public final class Snapshot {

    /** One row of the timing diagram: a dynamic instruction and what it did in each cycle. */
    public record Row(String id, String instruction, String unit, IntFunction<String> cells,
                      String status, String note, boolean flushed, Color execColor) {}

    public int cycle;
    public boolean finished;
    public List<String> events;

    // Register files (Qi = producing station, Tomasulo only)
    public long[] intValues = new long[32];
    public double[] fpValues = new double[32];
    public String[] intQi = new String[32];
    public String[] fpQi = new String[32];

    // Memory and cache
    public byte[] memory;
    public List<DataCache.CacheLine> cacheLines;
    public DataCache.Statistics cacheStats;

    // Timing diagram
    public List<Row> rows;

    // Branch prediction
    public String predictorBits = "11";
    public int branchesResolved, correctPredictions, mispredictions, flushedInstructions;

    // Progress
    public int completed;

    // Tomasulo only
    public SimulationState tomasulo;

    // Regular pipeline only: which instructions are in each stage this cycle (IF, ID, EX, MEM, WB)
    public Map<String, List<String>> lanes;

    public double cpi() { return completed == 0 ? 0 : (double) cycle / completed; }
}
