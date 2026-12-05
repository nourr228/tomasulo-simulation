package simulator.operations;

import java.util.HashMap;
import java.util.Map;

/** Per-static-branch two-bit saturating counter predictor, initially weakly not taken. */
public final class BranchPredictor {
    private static final int INITIAL_STATE = 1;
    private final Map<Integer, Integer> counters = new HashMap<>();

    /** Predicts taken when the branch's counter is in either taken state. */
    public boolean predict(int instructionIndex) {
        return counter(instructionIndex) >= 2;
    }

    /** Updates the branch counter after its actual outcome is known. */
    public void update(int instructionIndex, boolean taken) {
        int state = counter(instructionIndex);
        counters.put(instructionIndex, taken ? Math.min(3, state + 1) : Math.max(0, state - 1));
    }

    /** Returns the current two-bit state (0=strongly not taken, 3=strongly taken). */
    public int getState(int instructionIndex) {
        return counter(instructionIndex);
    }

    public void reset() {
        counters.clear();
    }

    private int counter(int index) {
        if (index < 0) throw new IllegalArgumentException("instruction index must be non-negative");
        return counters.getOrDefault(index, INITIAL_STATE);
    }
}
