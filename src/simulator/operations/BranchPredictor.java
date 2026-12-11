package simulator.operations;

public final class BranchPredictor {
    private static final int INITIAL_STATE = 3;
    private int state = INITIAL_STATE;

    public boolean predict(int instructionIndex) {
        validateIndex(instructionIndex);
        return state >= 2;
    }

    public void update(int instructionIndex, boolean taken) {
        validateIndex(instructionIndex);
        state = next(state, taken);
    }

    public static int next(int state, boolean taken) {
        return switch (state) {
            case 3 -> taken ? 3 : 2;
            case 2 -> taken ? 3 : 0;
            case 1 -> taken ? 3 : 0;
            case 0 -> taken ? 1 : 0;
            default -> throw new IllegalArgumentException("prediction bits must be 0-3, got " + state);
        };
    }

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
