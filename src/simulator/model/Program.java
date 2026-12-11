package simulator.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class Program {

    private final String sourceName;
    private final List<Instruction> instructions;
    private final Map<String, Integer> labels;
    private final Map<String, String> upperCaseLabels;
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

    public String getSourceName() {
        return sourceName;
    }

    public List<Instruction> getInstructions() {
        return instructions;
    }

    public Instruction get(int index) {
        return instructions.get(index);
    }

    public int size() {
        return instructions.size();
    }

    public boolean hasInstructionAt(int index) {
        return index >= 0 && index < instructions.size();
    }

    public Map<String, Integer> getLabels() {
        return labels;
    }

    public Integer getLabelIndex(String label) {
        if (label == null) {
            return null;
        }
        String written = upperCaseLabels.get(label.trim().toUpperCase(Locale.ROOT));
        return written == null ? null : labels.get(written);
    }

    public List<String> getLabelsAt(int index) {
        List<String> result = new ArrayList<>();
        for (Map.Entry<String, Integer> e : labels.entrySet()) {
            if (e.getValue() == index) {
                result.add(e.getKey());
            }
        }
        return result;
    }

    public List<String> getWarnings() {
        return warnings;
    }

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
