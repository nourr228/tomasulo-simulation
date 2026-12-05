package simulator.operations;

import java.util.Objects;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.Map;

import simulator.model.Instruction;
import simulator.model.Program;

/**
 * Lightweight fetch-position helper for one simulation run. Use {@link BranchControl}
 * when the engine also needs a tracked fetch queue, flush lists, and branch statistics;
 * do not keep both objects as independent PC state in the same run.
 */
public final class ProgramCounter {
    private final Program program;
    private final BranchPredictor predictor;
    private int nextInstruction;
    private final Deque<FetchedInstruction> pendingBranches = new ArrayDeque<>();
    private final Map<FetchedInstruction, Boolean> resolvedOutcomes = new IdentityHashMap<>();

    /** Dynamic fetch token preserves the prediction even across repeated loop iterations. */
    public record FetchedInstruction(Instruction instruction, boolean predictedTaken) {
        public FetchedInstruction { Objects.requireNonNull(instruction, "instruction"); }
    }

    public ProgramCounter(Program program) {
        this(program, new BranchPredictor());
    }

    public ProgramCounter(Program program, BranchPredictor predictor) {
        this.program = Objects.requireNonNull(program, "program");
        this.predictor = Objects.requireNonNull(predictor, "predictor");
    }

    public int getNextInstructionIndex() { return nextInstruction; }
    public boolean hasNext() { return program.hasInstructionAt(nextInstruction); }

    /** Fetches the next instruction and advances along its predicted path. */
    public Instruction fetch() {
        FetchedInstruction fetched = fetchDynamic();
        return fetched == null ? null : fetched.instruction();
    }

    /** Fetches with a token that callers should retain for unambiguous branch resolution. */
    public FetchedInstruction fetchDynamic() {
        if (!hasNext()) return null;
        Instruction instruction = program.get(nextInstruction++);
        boolean predictedTaken = false;
        if (instruction.isBranch()) {
            predictedTaken = predictor.predict(instruction.getIndex());
            FetchedInstruction fetched = new FetchedInstruction(instruction, predictedTaken);
            pendingBranches.addLast(fetched);
            if (predictedTaken) nextInstruction = instruction.getBranchTarget();
            return fetched;
        }
        return new FetchedInstruction(instruction, predictedTaken);
    }

    /**
     * Resolves a fetched branch. Returns true on a prediction miss and redirects the
     * fetch position; callers use that signal to flush younger queued instructions.
     */
    public boolean resolve(Instruction branch, boolean taken) {
        Objects.requireNonNull(branch, "branch");
        if (!branch.isBranch()) throw new IllegalArgumentException("instruction is not a branch");
        FetchedInstruction pending = null;
        for (FetchedInstruction candidate : pendingBranches) {
            if (candidate.instruction() == branch && !resolvedOutcomes.containsKey(candidate)) {
                pending = candidate;
                break;
            }
        }
        if (pending == null) throw new IllegalStateException("branch was not fetched or already resolved");
        return resolve(pending, taken);
    }

    /** Resolves the exact dynamic branch represented by its fetch token. */
    public boolean resolve(FetchedInstruction fetched, boolean taken) {
        Objects.requireNonNull(fetched, "fetched");
        Instruction branch = fetched.instruction();
        if (!branch.isBranch()) throw new IllegalArgumentException("instruction is not a branch");
        if (!containsPendingIdentity(fetched)) {
            throw new IllegalStateException("branch was not fetched or already resolved");
        }
        if (resolvedOutcomes.containsKey(fetched)) {
            throw new IllegalStateException("branch was already resolved");
        }
        boolean predictedTaken = fetched.predictedTaken();
        resolvedOutcomes.put(fetched, taken);
        boolean mispredicted = predictedTaken != taken;
        if (mispredicted) {
            nextInstruction = taken ? branch.getBranchTarget() : branch.getIndex() + 1;
        }
        return mispredicted;
    }

    /** Commits predictor training once this branch is safe from older mispredictions. */
    public void retire(FetchedInstruction fetched) {
        Objects.requireNonNull(fetched, "fetched");
        int position = pendingIndexOf(fetched);
        if (position < 0) throw new IllegalStateException("branch is not pending retirement");
        for (int i = 0; i < position; i++) {
            FetchedInstruction older = pendingBranches.stream().skip(i).findFirst().orElseThrow();
            if (!resolvedOutcomes.containsKey(older) || older.instruction().isBranch()) {
                throw new IllegalStateException("cannot safely retire past older branch "
                        + older.instruction().getIndex());
            }
        }
        Boolean taken = resolvedOutcomes.remove(fetched);
        if (taken == null) throw new IllegalStateException("cannot retire an unresolved branch");
        predictor.update(fetched.instruction().getIndex(), taken);
        removePendingIdentity(fetched);
    }

    /** Legacy companion for callers that fetched and resolved by static Instruction only. */
    public void retire(Instruction branch) {
        Objects.requireNonNull(branch, "branch");
        FetchedInstruction resolved = null;
        for (FetchedInstruction candidate : pendingBranches) {
            if (candidate.instruction() == branch && resolvedOutcomes.containsKey(candidate)) {
                resolved = candidate;
                break;
            }
        }
        if (resolved == null) throw new IllegalStateException("branch has no resolved dynamic fetch");
        retire(resolved);
    }

    /** Drops a wrong-path dynamic branch token without training its predictor. */
    public void discard(FetchedInstruction fetched) {
        Objects.requireNonNull(fetched, "fetched");
        if (!removePendingIdentity(fetched)) {
            throw new IllegalStateException("branch is not pending or was already discarded");
        }
        resolvedOutcomes.remove(fetched);
    }

    public BranchPredictor getPredictor() { return predictor; }

    public void reset() {
        nextInstruction = 0;
        pendingBranches.clear();
        resolvedOutcomes.clear();
        predictor.reset();
    }

    private int pendingIndexOf(FetchedInstruction target) {
        int index = 0;
        for (FetchedInstruction candidate : pendingBranches) {
            if (candidate == target) return index;
            index++;
        }
        return -1;
    }

    private boolean containsPendingIdentity(FetchedInstruction target) {
        return pendingIndexOf(target) >= 0;
    }

    private boolean removePendingIdentity(FetchedInstruction target) {
        for (int i = 0; i < pendingBranches.size(); i++) {
            FetchedInstruction candidate = pendingBranches.removeFirst();
            if (candidate == target) return true;
            pendingBranches.addLast(candidate);
        }
        return false;
    }
}
