package simulator.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The whole parsed code file: the list of instructions, the labels, and any warnings.
 * It never changes once created.
 *
 * Instruction number i is at position i (starting from 0), and every branch already knows
 * where it jumps to.
 */
public final class Program {

    private final String sourceName;
    private final List<Instruction> instructions;
    private final Map<String, Integer> labels;          // label as written -> instruction index
    private final Map<String, String> upperCaseLabels;  // "LOOP" -> label as written ("Loop"), for case-insensitive lookup
    private final List<String> warnings;

    public Program(String sourceName, List<Instruction> instructions,
                   Map<String, Integer> labels, List<String> warnings) {
        this.sourceName = sourceName == null ? "" : sourceName;
        this.instructions = List.copyOf(instructions);
        this.labels = Collections.unmodifiableMap(new LinkedHashMap<>(labels));
        Map<String, String> upper = new LinkedHashMap<>();
        for (String label : labels.keySet()) {
            upper.put(label.toUpperCase(Locale.ROOT), label);
        }
        this.upperCaseLabels = Collections.unmodifiableMap(upper);
        this.warnings = List.copyOf(warnings);

        // Safety check: positions must match, and every branch must have a valid target.
        for (int i = 0; i < this.instructions.size(); i++) {
            Instruction in = this.instructions.get(i);
            if (in.getIndex() != i) {
                throw new IllegalArgumentException("instruction '" + in + "' has index " + in.getIndex()
                        + " but is at position " + i);
            }
            if (in.isBranch() && (!in.hasBranchTarget() || in.getBranchTarget() > this.instructions.size())) {
                throw new IllegalArgumentException("branch '" + in + "' has no valid target");
            }
        }
    }

    /** The file name the code came from, e.g. "loop.txt". */
    public String getSourceName() {
        return sourceName;
    }

    /** All instructions in order. This list can't be changed. */
    public List<Instruction> getInstructions() {
        return instructions;
    }

    /** The instruction at a position (starting from 0). */
    public Instruction get(int index) {
        return instructions.get(index);
    }

    /** Number of instructions. */
    public int size() {
        return instructions.size();
    }

    /** False once the index is past the last instruction, i.e. the program has ended. */
    public boolean hasInstructionAt(int index) {
        return index >= 0 && index < instructions.size();
    }

    /** Every label and the instruction index it points to, in the order they appear in the file. */
    public Map<String, Integer> getLabels() {
        return labels;
    }

    /** Where a label points (upper/lower case doesn't matter), or null if there's no such label. */
    public Integer getLabelIndex(String label) {
        if (label == null) {
            return null;
        }
        String written = upperCaseLabels.get(label.trim().toUpperCase(Locale.ROOT));
        return written == null ? null : labels.get(written);
    }

    /** The labels sitting on a given instruction, so the GUI can show "LOOP:" next to it. */
    public List<String> getLabelsAt(int index) {
        List<String> result = new ArrayList<>();
        for (Map.Entry<String, Integer> e : labels.entrySet()) {
            if (e.getValue() == index) {
                result.add(e.getKey());
            }
        }
        return result;
    }

    /** Things that look like mistakes but aren't errors, e.g. writing to R0 (it always stays 0). */
    public List<String> getWarnings() {
        return warnings;
    }

    /** The program in a clean form: each label on its own line, then the instructions indented. */
    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i <= instructions.size(); i++) {
            for (String label : getLabelsAt(i)) {
                sb.append(label).append(':').append(System.lineSeparator());
            }
            if (i < instructions.size()) {
                sb.append("    ").append(instructions.get(i)).append(System.lineSeparator());
            }
        }
        return sb.toString();
    }
}
