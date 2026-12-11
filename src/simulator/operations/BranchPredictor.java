package simulator.operations;

/**
 * Single 2-bit predictor, initially 11 (predict taken), following the lecture's state diagram:
 *
 *   11 (predict taken)     : taken -> 11, not taken -> 10
 *   10 (predict taken)     : taken -> 11, not taken -> 00
 *   01 (predict not taken) : taken -> 11, not taken -> 00
 *   00 (predict not taken) : taken -> 01, not taken -> 00
 *
 * It is not a plain saturating counter: 10 goes straight to 00 and 01 straight to 11.
 * Both engines (Tomasulo and the regular pipeline) use {@link #next(int, boolean)}.
 */
public final class BranchPredictor {
    private static final int INITIAL_STATE = 3;
    private int state = INITIAL_STATE;

    /** Predicts taken in states 10 and 11. The index is retained for API compatibility. */
    public boolean predict(int instructionIndex) {
        validateIndex(instructionIndex);
        return state >= 2;
    }

    /** Updates the shared bits using the lecture's state diagram. */
    public void update(int instructionIndex, boolean taken) {
        validateIndex(instructionIndex);
        state = next(state, taken);
    }

    /** The next state (0 = 00 ... 3 = 11) after a branch outcome, per the lecture's state diagram. */
    public static int next(int state, boolean taken) {
        return switch (state) {
            case 3 -> taken ? 3 : 2;
            case 2 -> taken ? 3 : 0;
            case 1 -> taken ? 3 : 0;
            case 0 -> taken ? 1 : 0;
            default -> throw new IllegalArgumentException("prediction bits must be 0-3, got " + state);
        };
    }

    /** Returns the shared two-bit state (0 = 00 ... 3 = 11). */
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
