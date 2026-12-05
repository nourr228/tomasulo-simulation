package simulator.operations;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import simulator.memory.MemoryValue;
import simulator.model.Instruction;
import simulator.model.Program;

/** Fetch queue, predicted path, and branch recovery state for one engine run. */
public final class BranchControl {
    public record FetchedInstruction(Instruction instruction, boolean predictedTaken) {
        public FetchedInstruction { Objects.requireNonNull(instruction, "instruction"); }
    }

    public record Resolution(boolean mispredicted, int nextFetchIndex, List<FetchedInstruction> flushed,
                             int correctPredictions, int incorrectPredictions, int totalBranches) {
        public Resolution { flushed = List.copyOf(flushed); }
        public int flushedInstructionCount() { return flushed.size(); }
        public double accuracy() {
            return totalBranches == 0 ? 0.0 : (double) correctPredictions / totalBranches;
        }
    }

    public record Statistics(int totalBranches, int correctPredictions, int incorrectPredictions,
                             double accuracy, int flushedInstructions) { }

    private final Program program;
    private final BranchPredictor predictor;
    private final List<FetchedInstruction> inFlight = new ArrayList<>();
    // Actual outcomes stay tentative until safe retirement; identity is dynamic-fetch identity.
    private final Map<FetchedInstruction, Boolean> pendingOutcomes = new IdentityHashMap<>();
    private int nextIndex;
    private int correct;
    private int incorrect;
    private int flushedCount;

    public BranchControl(Program program) { this(program, new BranchPredictor()); }

    public BranchControl(Program program, BranchPredictor predictor) {
        this.program = Objects.requireNonNull(program, "program");
        this.predictor = Objects.requireNonNull(predictor, "predictor");
    }

    /** Fetches along the predicted path and records the exact prediction for later resolution. */
    public FetchedInstruction fetch() {
        if (!program.hasInstructionAt(nextIndex)) return null;
        Instruction instruction = program.get(nextIndex++);
        boolean predictedTaken = instruction.isBranch() && predictor.predict(instruction.getIndex());
        FetchedInstruction fetched = new FetchedInstruction(instruction, predictedTaken);
        inFlight.add(fetched);
        if (predictedTaken) nextIndex = instruction.getBranchTarget();
        return fetched;
    }

    /** Resolves a branch and returns younger queue entries that the engine must flush. */
    public Resolution resolve(FetchedInstruction fetchedBranch, boolean taken) {
        Objects.requireNonNull(fetchedBranch, "fetchedBranch");
        Instruction branch = fetchedBranch.instruction();
        if (!branch.isBranch()) throw new IllegalArgumentException("instruction is not a branch");
        int position = identityIndexOf(fetchedBranch);
        if (position < 0) throw new IllegalStateException("branch is not in this fetch queue");
        if (pendingOutcomes.containsKey(fetchedBranch)) {
            throw new IllegalStateException("branch was already resolved");
        }

        boolean miss = fetchedBranch.predictedTaken() != taken;
        pendingOutcomes.put(fetchedBranch, taken);
        if (miss) {
            List<FetchedInstruction> flushed = List.copyOf(inFlight.subList(position + 1, inFlight.size()));
            inFlight.subList(position + 1, inFlight.size()).clear();
            flushed.forEach(pendingOutcomes::remove);
            flushedCount += flushed.size();
            nextIndex = taken ? branch.getBranchTarget() : branch.getIndex() + 1;
            return snapshot(true, flushed);
        }
        return snapshot(false, List.of());
    }

    /** Evaluates an integer branch and resolves its prediction in one call. */
    public Resolution resolve(FetchedInstruction fetchedBranch, MemoryValue source1, MemoryValue source2) {
        Objects.requireNonNull(fetchedBranch, "fetchedBranch");
        boolean taken = Operations.evaluateBranch(fetchedBranch.instruction(), source1, source2);
        return resolve(fetchedBranch, taken);
    }

    /**
     * Safely retires a tracked instruction. Branch training and statistics are committed here,
     * after no older unresolved branch can invalidate this dynamic instruction.
     */
    public void retire(FetchedInstruction instruction) {
        Objects.requireNonNull(instruction, "instruction");
        int position = identityIndexOf(instruction);
        if (position < 0) throw new IllegalStateException("instruction is not in this fetch queue");

        for (int i = 0; i < position; i++) {
            FetchedInstruction older = inFlight.get(i);
            if (older.instruction().isBranch()
                    && (!pendingOutcomes.containsKey(older) || instruction.instruction().isBranch())) {
                throw new IllegalStateException("cannot safely retire past older branch "
                        + older.instruction().getIndex());
            }
        }

        if (instruction.instruction().isBranch()) {
            Boolean taken = pendingOutcomes.remove(instruction);
            if (taken == null) throw new IllegalStateException("cannot retire an unresolved branch");
            predictor.update(instruction.instruction().getIndex(), taken);
            if (instruction.predictedTaken() == taken) correct++;
            else incorrect++;
        }
        inFlight.remove(position);
    }

    public List<FetchedInstruction> getInFlight() { return List.copyOf(inFlight); }
    public int getNextInstructionIndex() { return nextIndex; }
    public int getFlushedInstructionCount() { return flushedCount; }
    public Statistics getStatistics() {
        int total = correct + incorrect;
        double accuracy = total == 0 ? 0.0 : (double) correct / total;
        return new Statistics(total, correct, incorrect, accuracy, flushedCount);
    }
    public BranchPredictor getPredictor() { return predictor; }

    public void reset() {
        nextIndex = 0;
        correct = incorrect = flushedCount = 0;
        inFlight.clear();
        pendingOutcomes.clear();
        predictor.reset();
    }

    private int identityIndexOf(FetchedInstruction target) {
        for (int i = 0; i < inFlight.size(); i++) if (inFlight.get(i) == target) return i;
        return -1;
    }

    private Resolution snapshot(boolean miss, List<FetchedInstruction> flushed) {
        return new Resolution(miss, nextIndex, flushed, correct, incorrect, correct + incorrect);
    }
}
