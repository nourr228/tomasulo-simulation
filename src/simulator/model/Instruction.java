package simulator.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * One instruction from the code file, after parsing. It never changes once created.
 *
 * Which fields are filled depends on the instruction type:
 *
 *   Type            Example             destination  source1     source2      extra
 *   FP arithmetic   ADD.D F2, F0, F6    F2           F0          F6
 *   ADDI, ANDI, ... ADDI R1, R1, #8     R1           R1          -            immediate = 8
 *   LUI             LUI R1, #42         R1           -           -            immediate = 42
 *   DADD, AND, ...  DSUB R4, R3, R2     R4           R3          R2
 *   Load            L.D F0, 8(R1)       F0           R1 (base)   -            offset = 8
 *   Store           S.D F2, 0(R1)       -            R1 (base)   F2 (value)   offset = 0
 *   BEQ / BNE       BNE R1, R2, LOOP    -            R1          R2           branch target
 *   BEQZ / BNEZ     BEQZ R4, END        -            R4          -            branch target
 *
 * Empty register fields are null. For loads AND stores, source1 is always the base register,
 * so the memory address is worked out the same way for both: value of source1 + offset.
 *
 * If you ask for something an instruction doesn't have (like the immediate of a load), you get
 * an IllegalStateException straight away instead of a silent wrong value.
 *
 * Two instructions are only "equal" if they are the same object. Two identical lines in the
 * file are still two different instructions (they have different positions).
 */
public final class Instruction {

    private final Opcode opcode;
    private final Register destination;
    private final Register source1;
    private final Register source2;
    private final long immediate;
    private final int offset;
    private final String branchLabel;
    private final int branchTarget;   // -1 until the parser finds where the label is

    private final int index;          // position in the program, starting from 0
    private final int lineNumber;     // line in the file, starting from 1
    private final String sourceText;  // the line as written, without label and comment
    private final String mnemonic;    // the name as written, in upper case, e.g. "DADDIU" (opcode is ADDI)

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

    // ---------- Creating instructions (one method per type; each checks its registers) ----------

    /** ADD.D Fd, Fs, Ft (and SUB, MUL, DIV, in .D or .S). */
    public static Instruction fpArithmetic(Opcode op, Register fd, Register fs, Register ft,
                                           int index, int lineNumber, String sourceText) {
        requireFormat(op, Opcode.Format.FP_ARITHMETIC);
        requireType(op, fd, Register.Type.FLOATING, "destination");
        requireType(op, fs, Register.Type.FLOATING, "first source");
        requireType(op, ft, Register.Type.FLOATING, "second source");
        return new Instruction(op, fd, fs, ft, 0, 0, null, -1, index, lineNumber, sourceText);
    }

    /** Integer with a constant: ADDI Rd, Rs, #imm (also SUBI, ANDI, ORI, XORI, SLTI, SLTIU, DSLL, ...). */
    public static Instruction integerImmediate(Opcode op, Register rd, Register rs, long immediate,
                                               int index, int lineNumber, String sourceText) {
        requireFormat(op, Opcode.Format.INTEGER_IMMEDIATE);
        requireType(op, rd, Register.Type.INTEGER, "destination");
        requireType(op, rs, Register.Type.INTEGER, "source");
        return new Instruction(op, rd, rs, null, immediate, 0, null, -1, index, lineNumber, sourceText);
    }

    /** LUI Rd, #imm: loads the constant into the upper bits (Rd = imm << 16). */
    public static Instruction upperImmediate(Opcode op, Register rd, long immediate,
                                             int index, int lineNumber, String sourceText) {
        requireFormat(op, Opcode.Format.INTEGER_UPPER);
        requireType(op, rd, Register.Type.INTEGER, "destination");
        return new Instruction(op, rd, null, null, immediate, 0, null, -1, index, lineNumber, sourceText);
    }

    /** Integer with two registers: DADD Rd, Rs, Rt (also DSUB, DMUL, DDIV, AND, OR, XOR, NOR, SLT, ...). */
    public static Instruction integerRegister(Opcode op, Register rd, Register rs, Register rt,
                                              int index, int lineNumber, String sourceText) {
        requireFormat(op, Opcode.Format.INTEGER_REGISTER);
        requireType(op, rd, Register.Type.INTEGER, "destination");
        requireType(op, rs, Register.Type.INTEGER, "first source");
        requireType(op, rt, Register.Type.INTEGER, "second source");
        return new Instruction(op, rd, rs, rt, 0, 0, null, -1, index, lineNumber, sourceText);
    }

    /** Loads: L.D Ft, offset(Rbase), and LW, LD, L.S. */
    public static Instruction load(Opcode op, Register destination, int offset, Register base,
                                   int index, int lineNumber, String sourceText) {
        requireFormat(op, Opcode.Format.LOAD);
        requireType(op, destination, op.dataRegisterType(), "destination");
        requireType(op, base, Register.Type.INTEGER, "base");
        return new Instruction(op, destination, base, null, 0, offset, null, -1, index, lineNumber, sourceText);
    }

    /** Stores: S.D Ft, offset(Rbase), and SW, SD, S.S. */
    public static Instruction store(Opcode op, Register value, int offset, Register base,
                                    int index, int lineNumber, String sourceText) {
        requireFormat(op, Opcode.Format.STORE);
        requireType(op, value, op.dataRegisterType(), "value");
        requireType(op, base, Register.Type.INTEGER, "base");
        return new Instruction(op, null, base, value, 0, offset, null, -1, index, lineNumber, sourceText);
    }

    /** BEQ Rs, Rt, label or BNE Rs, Rt, label. The target is filled in later by the parser. */
    public static Instruction branchCompare(Opcode op, Register rs, Register rt, String label,
                                            int index, int lineNumber, String sourceText) {
        requireFormat(op, Opcode.Format.BRANCH_COMPARE);
        requireType(op, rs, Register.Type.INTEGER, "first source");
        requireType(op, rt, Register.Type.INTEGER, "second source");
        return new Instruction(op, null, rs, rt, 0, 0, requireLabel(label), -1, index, lineNumber, sourceText);
    }

    /** BEQZ Rs, label or BNEZ Rs, label. The target is filled in later by the parser. */
    public static Instruction branchZero(Opcode op, Register rs, String label,
                                         int index, int lineNumber, String sourceText) {
        requireFormat(op, Opcode.Format.BRANCH_ZERO);
        requireType(op, rs, Register.Type.INTEGER, "source");
        return new Instruction(op, null, rs, null, 0, 0, requireLabel(label), -1, index, lineNumber, sourceText);
    }

    /** Returns a copy of this branch that knows which instruction it jumps to. */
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

    /**
     * Returns a copy that shows the instruction name as the user wrote it, e.g. "DADDIU" instead of
     * "ADDI", or "ADD" instead of "ADD.D". The name must mean this same instruction.
     */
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

    // ---------- Reading the fields ----------

    public Opcode getOpcode() {
        return opcode;
    }

    /**
     * The instruction name as the user wrote it, in upper case (e.g. "DADDIU", "ADD").
     * Use getOpcode() for what the instruction does; this is only for display.
     */
    public String getMnemonic() {
        return mnemonic;
    }

    public Opcode.Format getFormat() {
        return opcode.format();
    }

    /** The register this instruction writes, or null for stores and branches. */
    public Register getDestination() {
        return destination;
    }

    /** First register read. For loads and stores this is the base register (R1 in 8(R1)). */
    public Register getSource1() {
        return source1;
    }

    /** Second register read: Ft, the value a store saves, or the 2nd register of BEQ/BNE. Otherwise null. */
    public Register getSource2() {
        return source2;
    }

    /** The base register of a load or store (R1 in 8(R1)). Same as getSource1(). */
    public Register getBaseRegister() {
        requireMemory("getBaseRegister");
        return source1;
    }

    /** The register whose value a store writes to memory (F2 in S.D F2, 0(R1)). Same as getSource2(). */
    public Register getStoreValueRegister() {
        if (!opcode.isStore()) {
            throw new IllegalStateException(opcode + " is not a store; getStoreValueRegister() is for stores only");
        }
        return source2;
    }

    /** The constant of ADDI, ANDI, DSLL, LUI, ..., with its sign (#-8 gives -8). */
    public long getImmediate() {
        if (!opcode.isIntegerImmediate()) {
            throw new IllegalStateException(opcode + " has no immediate");
        }
        return immediate;
    }

    /** The byte offset of a load/store (8 in 8(R1)). Can be negative. */
    public int getOffset() {
        requireMemory("getOffset");
        return offset;
    }

    /** The label a branch jumps to, as written in the file, e.g. "LOOP". */
    public String getBranchLabel() {
        requireBranch("getBranchLabel");
        return branchLabel;
    }

    /**
     * The position (index) of the instruction the branch jumps to if taken.
     * If the label is after the last instruction, this equals program.size(),
     * which means "jump to the end", so the program finishes.
     */
    public int getBranchTarget() {
        requireBranch("getBranchTarget");
        if (branchTarget < 0) {
            throw new IllegalStateException("branch target of '" + this + "' has not been resolved");
        }
        return branchTarget;
    }

    /** True once the branch knows its target. Always true for branches inside a parsed Program. */
    public boolean hasBranchTarget() {
        return branchTarget >= 0;
    }

    /** Position of this instruction in the program, starting from 0. Use it as the instruction's PC. */
    public int getIndex() {
        return index;
    }

    /** The line in the code file this instruction came from, starting from 1. */
    public int getLineNumber() {
        return lineNumber;
    }

    /** The line exactly as the user wrote it, without the label and comment. */
    public String getSourceText() {
        return sourceText;
    }

    /** All registers this instruction reads, in order. Useful for finding RAW hazards. */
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

    /**
     * The instruction in a clean, standard form, e.g. "L.D F0, 8(R1)". Handy for the GUI.
     * The name is the one the user wrote (e.g. "DADDIU R1, R2, #3" stays DADDIU).
     */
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
