package gui;

import java.awt.Color;
import java.util.List;
import java.util.Map;
import java.util.function.IntFunction;
import simulator.memory.DataCache;
import simulator.model.SimulationState;

public final class Snapshot {

    public record Row(String id, String instruction, String unit, IntFunction<String> cells,
                      String status, String note, boolean flushed, Color execColor) {}

    public int cycle;
    public boolean finished;
    public List<String> events;

    public long[] intValues = new long[32];
    public double[] fpValues = new double[32];
    public String[] intQi = new String[32];
    public String[] fpQi = new String[32];

    public byte[] memory;
    public List<DataCache.CacheLine> cacheLines;
    public DataCache.Statistics cacheStats;

    public List<Row> rows;

    public String predictorBits = "11";
    public int branchesResolved, correctPredictions, mispredictions, flushedInstructions;

    public int completed;

    public SimulationState tomasulo;

    public Map<String, List<String>> lanes;

    public double cpi() { return completed == 0 ? 0 : (double) cycle / completed; }
}
