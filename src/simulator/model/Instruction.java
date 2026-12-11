package simulator.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

public final class Instruction {

    private final Opcode opcode;
    private final Register destination;
    private final Register source1;
    private final Register source2;
    private final long immediate;
    private final int offset;
    private final String branchLabel;
    private final int branchTarget;

    private final int index;
    private final int lineNumber;
    private final String sourceText;
    private final String mnemonic;

    private Instruction(Opcode opcode, Register destination, Register source1, Register source2,
                        long immediate, int offset, String branchLabel, int branchTarget,
                        int index, int lineNumber, String sourceText) {
        this(opcode, destination, source1, source2, immediate, offset, branchLabel, branchTarget,
                index, lineNumber, sourceText, opcode.mnemonic());
    }

    private Instruction(Opcode opcode, Register destination, Register source1, Register source2,
                        long immediate, int offset, String branchLabel, int branchTarget,
                        int index, int lineNumber, String sourceText, String mnemonic) {
        this.mnemonic = mnemonic;
        this.opcode = Objects.requireNonNull(opcode, "opcode");
        this.destination = destination;
        this.source1 = source1;
        this.source2 = source2;
        this.immediate = immediate;
        this.offset = offset;
        this.branchLabel = branchLabel;
        this.branchTarget = branchTarget;
        this.index = index;
        this.lineNumber = lineNumber;
        this.sourceText = sourceText == null ? "" : sourceText;
    }

    public static Instruction fpArithmetic(Opcode op, Register fd, Register fs, Register ft,
                                           int index, int lineNumber, String sourceText) {
        requireFormat(op, Opcode.Format.FP_ARITHMETIC);
        requireType(op, fd, Register.Type.FLOATING, "destination");
        requireType(op, fs, Register.Type.FLOATING, "first source");
        requireType(op, ft, Register.Type.FLOATING, "second source");
        return new Instruction(op, fd, fs, ft, 0, 0, null, -1, index, lineNumber, sourceText);
    }

    public static Instruction integerImmediate(Opcode op, Register rd, Register rs, long immediate,
                                               int index, int lineNumber, String sourceText) {
        requireFormat(op, Opcode.Format.INTEGER_IMMEDIATE);
        requireType(op, rd, Register.Type.INTEGER, "destination");
        requireType(op, rs, Register.Type.INTEGER, "source");
        return new Instruction(op, rd, rs, null, immediate, 0, null, -1, index, lineNumber, sourceText);
    }

    public static Instruction upperImmediate(Opcode op, Register rd, long immediate,
                                             int index, int lineNumber, String sourceText) {
        requireFormat(op, Opcode.Format.INTEGER_UPPER);
        requireType(op, rd, Register.Type.INTEGER, "destination");
        return new Instruction(op, rd, null, null, immediate, 0, null, -1, index, lineNumber, sourceText);
    }

    public static Instruction integerRegister(Opcode op, Register rd, Register rs, Register rt,
                                              int index, int lineNumber, String sourceText) {
        requireFormat(op, Opcode.Format.INTEGER_REGISTER);
        requireType(op, rd, Register.Type.INTEGER, "destination");
        requireType(op, rs, Register.Type.INTEGER, "first source");
        requireType(op, rt, Register.Type.INTEGER, "second source");
        return new Instruction(op, rd, rs, rt, 0, 0, null, -1, index, lineNumber, sourceText);
    }

    public static Instruction load(Opcode op, Register destination, int offset, Register base,
                                   int index, int lineNumber, String sourceText) {
        requireFormat(op, Opcode.Format.LOAD);
        requireType(op, destination, op.dataRegisterType(), "destination");
        requireType(op, base, Register.Type.INTEGER, "base");
        return new Instruction(op, destination, base, null, 0, offset, null, -1, index, lineNumber, sourceText);
    }

    public static Instruction store(Opcode op, Register value, int offset, Register base,
                                    int index, int lineNumber, String sourceText) {
        requireFormat(op, Opcode.Format.STORE);
        requireType(op, value, op.dataRegisterType(), "value");
        requireType(op, base, Register.Type.INTEGER, "base");
        return new Instruction(op, null, base, value, 0, offset, null, -1, index, lineNumber, sourceText);
    }

    public static Instruction branchCompare(Opcode op, Register rs, Register rt, String label,
                                            int index, int lineNumber, String sourceText) {
        requireFormat(op, Opcode.Format.BRANCH_COMPARE);
        requireType(op, rs, Register.Type.INTEGER, "first source");
        requireType(op, rt, Register.Type.INTEGER, "second source");
        return new Instruction(op, null, rs, rt, 0, 0, requireLabel(label), -1, index, lineNumber, sourceText);
    }

    public static Instruction branchZero(Opcode op, Register rs, String label,
                                         int index, int lineNumber, String sourceText) {
        requireFormat(op, Opcode.Format.BRANCH_ZERO);
        requireType(op, rs, Register.Type.INTEGER, "source");
        return new Instruction(op, null, rs, null, 0, 0, requireLabel(label), -1, index, lineNumber, sourceText);
    }

    public Instruction withBranchTarget(int target) {
        if (!opcode.isBranch()) {
            throw new IllegalStateException(opcode + " is not a branch");
        }
        if (target < 0) {
            throw new IllegalArgumentException("branch target must be >= 0, got " + target);
        }
        return new Instruction(opcode, destination, source1, source2, immediate, offset,
                branchLabel, target, index, lineNumber, sourceText, mnemonic);
    }

    public Instruction withWrittenMnemonic(String written) {
        String name = written == null ? "" : written.trim().toUpperCase(Locale.ROOT);
        if (Opcode.fromMnemonic(name) != opcode && Opcode.fromMnemonic(name + ".D") != opcode) {
            throw new IllegalArgumentException("'" + written + "' is not a name for " + opcode);
        }
        return new Instruction(opcode, destination, source1, source2, immediate, offset,
                branchLabel, branchTarget, index, lineNumber, sourceText, name);
    }

    private static void requireFormat(Opcode op, Opcode.Format expected) {
        Objects.requireNonNull(op, "opcode");
        if (op.format() != expected) {
            throw new IllegalArgumentException(op + " is not a " + expected + " instruction");
        }
    }

    private static void requireType(Opcode op, Register r, Register.Type type, String role) {
        if (r == null) {
            throw new IllegalArgumentException(op + ": " + role + " register must not be null");
        }
        if (r.type() != type) {
            throw new IllegalArgumentException(op + ": " + role + " must be " + type.description() + ", got " + r);
        }
    }

    private static String requireLabel(String label) {
        if (label == null || label.isBlank()) {
            throw new IllegalArgumentException("branch label must not be empty");
        }
        return label;
    }

    public Opcode getOpcode() {
        return opcode;
    }

    public String getMnemonic() {
        return mnemonic;
    }

    public Opcode.Format getFormat() {
        return opcode.format();
    }

    public Register getDestination() {
        return destination;
    }

    public Register getSource1() {
        return source1;
    }

    public Register getSource2() {
        return source2;
    }

    public Register getBaseRegister() {
        requireMemory("getBaseRegister");
        return source1;
    }

    public Register getStoreValueRegister() {
        if (!opcode.isStore()) {
            throw new IllegalStateException(opcode + " is not a store; getStoreValueRegister() is for stores only");
        }
        return source2;
    }

    public long getImmediate() {
        if (!opcode.isIntegerImmediate()) {
            throw new IllegalStateException(opcode + " has no immediate");
        }
        return immediate;
    }

    public int getOffset() {
        requireMemory("getOffset");
        return offset;
    }

    public String getBranchLabel() {
        requireBranch("getBranchLabel");
        return branchLabel;
    }

    public int getBranchTarget() {
        requireBranch("getBranchTarget");
        if (branchTarget < 0) {
            throw new IllegalStateException("branch target of '" + this + "' has not been resolved");
        }
        return branchTarget;
    }

    public boolean hasBranchTarget() {
        return branchTarget >= 0;
    }

    public int getIndex() {
        return index;
    }

    public int getLineNumber() {
        return lineNumber;
    }

    public String getSourceText() {
        return sourceText;
    }

    public List<Register> getSourceRegisters() {
        List<Register> sources = new ArrayList<>(2);
        if (source1 != null) {
            sources.add(source1);
        }
        if (source2 != null) {
            sources.add(source2);
        }
        return Collections.unmodifiableList(sources);
    }

    public boolean isLoad() {
        return opcode.isLoad();
    }

    public boolean isStore() {
        return opcode.isStore();
    }

    public boolean isMemory() {
        return opcode.isMemory();
    }

    public boolean isBranch() {
        return opcode.isBranch();
    }

    public boolean writesRegister() {
        return destination != null;
    }

    private void requireMemory(String method) {
        if (!opcode.isMemory()) {
            throw new IllegalStateException(opcode + " is not a load/store; " + method + "() is for loads and stores only");
        }
    }

    private void requireBranch(String method) {
        if (!opcode.isBranch()) {
            throw new IllegalStateException(opcode + " is not a branch; " + method + "() is for branches only");
        }
    }

    @Override
    public String toString() {
        String m = mnemonic;
        return switch (opcode.format()) {
            case FP_ARITHMETIC -> m + " " + destination + ", " + source1 + ", " + source2;
            case INTEGER_IMMEDIATE -> m + " " + destination + ", " + source1 + ", #" + immediate;
            case INTEGER_REGISTER -> m + " " + destination + ", " + source1 + ", " + source2;
            case INTEGER_UPPER -> m + " " + destination + ", #" + immediate;
            case LOAD -> m + " " + destination + ", " + offset + "(" + source1 + ")";
            case STORE -> m + " " + source2 + ", " + offset + "(" + source1 + ")";
            case BRANCH_COMPARE -> m + " " + source1 + ", " + source2 + ", " + branchLabel;
            case BRANCH_ZERO -> m + " " + source1 + ", " + branchLabel;
        };
    }
}
