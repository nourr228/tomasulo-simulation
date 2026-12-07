package simulator.operations;

/** Single two-bit saturating counter predictor, initially strongly taken (11). */
public final class BranchPredictor {
    private static final int INITIAL_STATE = 3;
    private int state = INITIAL_STATE;

    /** Predicts taken in states 10 and 11. The index is retained for API compatibility. */
    public boolean predict(int instructionIndex) {
        validateIndex(instructionIndex);
        return state >= 2;
    }

    /** Updates the shared counter using the standard saturating transition. */
    public void update(int instructionIndex, boolean taken) {
        validateIndex(instructionIndex);
        state = taken ? Math.min(3, state + 1) : Math.max(0, state - 1);
    }

    /** Returns the shared two-bit state (0=strongly not taken, 3=strongly taken). */
    public int getState(int instructionIndex) {
        validateIndex(instructionIndex);
        return state;
    }

    public void reset() {
        state = INITIAL_STATE;
    }

    private static void validateIndex(int index) {
        if (index < 0) throw new IllegalArgumentException("instruction index must be non-negative");
    }
}
