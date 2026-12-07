package simulator.model;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * All instructions the simulator supports: the ones in the project description, plus the
 * integer arithmetic and logical instructions from Lectures 1-2-3 (DADD, DMUL, AND, DSLL, ...).
 *
 * For each instruction we keep:
 *  - how it is written in the code file, e.g. "L.D"
 *  - its operand layout (see Format below)
 *  - which register file its main register belongs to (R or F)
 *  - how many bytes it reads or writes in memory (4 or 8 for loads/stores, 0 for the rest)
 */
public enum Opcode {
    // Floating-point arithmetic, e.g. ADD.D F2, F0, F6
    ADD_D("ADD.D", Format.FP_ARITHMETIC, Register.Type.FLOATING, 0),
    ADD_S("ADD.S", Format.FP_ARITHMETIC, Register.Type.FLOATING, 0),
    SUB_D("SUB.D", Format.FP_ARITHMETIC, Register.Type.FLOATING, 0),
    SUB_S("SUB.S", Format.FP_ARITHMETIC, Register.Type.FLOATING, 0),
    MUL_D("MUL.D", Format.FP_ARITHMETIC, Register.Type.FLOATING, 0),
    MUL_S("MUL.S", Format.FP_ARITHMETIC, Register.Type.FLOATING, 0),
    DIV_D("DIV.D", Format.FP_ARITHMETIC, Register.Type.FLOATING, 0),
    DIV_S("DIV.S", Format.FP_ARITHMETIC, Register.Type.FLOATING, 0),

    // Integer instructions with a constant, e.g. ADDI R1, R1, #8 (used for loop counters)
    ADDI("ADDI", Format.INTEGER_IMMEDIATE, Register.Type.INTEGER, 0),    // R1 = R2 + 8
    SUBI("SUBI", Format.INTEGER_IMMEDIATE, Register.Type.INTEGER, 0),    // R1 = R2 - 8
    ANDI("ANDI", Format.INTEGER_IMMEDIATE, Register.Type.INTEGER, 0),    // R1 = R2 & 8
    ORI("ORI", Format.INTEGER_IMMEDIATE, Register.Type.INTEGER, 0),      // R1 = R2 | 8
    XORI("XORI", Format.INTEGER_IMMEDIATE, Register.Type.INTEGER, 0),    // R1 = R2 ^ 8
    SLTI("SLTI", Format.INTEGER_IMMEDIATE, Register.Type.INTEGER, 0),    // R1 = (R2 < 8) ? 1 : 0
    SLTIU("SLTIU", Format.INTEGER_IMMEDIATE, Register.Type.INTEGER, 0),  // same, unsigned compare
    DSLL("DSLL", Format.INTEGER_IMMEDIATE, Register.Type.INTEGER, 0),    // R1 = R2 << 5
    DSRL("DSRL", Format.INTEGER_IMMEDIATE, Register.Type.INTEGER, 0),    // R1 = R2 >>> 5 (logical)
    DSRA("DSRA", Format.INTEGER_IMMEDIATE, Register.Type.INTEGER, 0),    // R1 = R2 >> 5 (arithmetic)

    // Load upper immediate, e.g. LUI R1, #42  (R1 = 42 << 16)
    LUI("LUI", Format.INTEGER_UPPER, Register.Type.INTEGER, 0),

    // Integer instructions with two registers, e.g. DSUB R4, R3, R2  (R4 = R3 - R2)
    DADD("DADD", Format.INTEGER_REGISTER, Register.Type.INTEGER, 0),     // R1 = R2 + R3
    DSUB("DSUB", Format.INTEGER_REGISTER, Register.Type.INTEGER, 0),     // R1 = R2 - R3
    DMUL("DMUL", Format.INTEGER_REGISTER, Register.Type.INTEGER, 0),     // R1 = R2 * R3
    DDIV("DDIV", Format.INTEGER_REGISTER, Register.Type.INTEGER, 0),     // R1 = R2 / R3 (0 if R3 = 0)
    AND("AND", Format.INTEGER_REGISTER, Register.Type.INTEGER, 0),       // R1 = R2 & R3
    OR("OR", Format.INTEGER_REGISTER, Register.Type.INTEGER, 0),         // R1 = R2 | R3
    XOR("XOR", Format.INTEGER_REGISTER, Register.Type.INTEGER, 0),       // R1 = R2 ^ R3
    NOR("NOR", Format.INTEGER_REGISTER, Register.Type.INTEGER, 0),       // R1 = ~(R2 | R3)
    SLT("SLT", Format.INTEGER_REGISTER, Register.Type.INTEGER, 0),       // R1 = (R2 < R3) ? 1 : 0
    SLTU("SLTU", Format.INTEGER_REGISTER, Register.Type.INTEGER, 0),     // same, unsigned compare
    DSLLV("DSLLV", Format.INTEGER_REGISTER, Register.Type.INTEGER, 0),   // R1 = R2 << R3
    DSRLV("DSRLV", Format.INTEGER_REGISTER, Register.Type.INTEGER, 0),   // R1 = R2 >>> R3
    DSRAV("DSRAV", Format.INTEGER_REGISTER, Register.Type.INTEGER, 0),   // R1 = R2 >> R3

    // Loads, e.g. L.D F0, 8(R1). LW/L.S read 4 bytes, LD/L.D read 8 bytes.
    LW("LW", Format.LOAD, Register.Type.INTEGER, 4),
    LD("LD", Format.LOAD, Register.Type.INTEGER, 8),
    L_S("L.S", Format.LOAD, Register.Type.FLOATING, 4),
    L_D("L.D", Format.LOAD, Register.Type.FLOATING, 8),

    // Stores, e.g. S.D F2, 0(R1). SW/S.S write 4 bytes, SD/S.D write 8 bytes.
    SW("SW", Format.STORE, Register.Type.INTEGER, 4),
    SD("SD", Format.STORE, Register.Type.INTEGER, 8),
    S_S("S.S", Format.STORE, Register.Type.FLOATING, 4),
    S_D("S.D", Format.STORE, Register.Type.FLOATING, 8),

    // Branches compare integer registers only, e.g. BNE R1, R2, LOOP or BEQZ R4, END
    BEQ("BEQ", Format.BRANCH_COMPARE, Register.Type.INTEGER, 0),
    BNE("BNE", Format.BRANCH_COMPARE, Register.Type.INTEGER, 0),
    BEQZ("BEQZ", Format.BRANCH_ZERO, Register.Type.INTEGER, 0),
    BNEZ("BNEZ", Format.BRANCH_ZERO, Register.Type.INTEGER, 0);

    /** How the operands of an instruction are laid out, and how many there are. */
    public enum Format {
        FP_ARITHMETIC(3),      // ADD.D F2, F0, F6
        INTEGER_IMMEDIATE(3),  // ADDI R1, R1, #8
        INTEGER_REGISTER(3),   // DADD R1, R2, R3
        INTEGER_UPPER(2),      // LUI R1, #42
        LOAD(2),               // L.D F0, 8(R1)
        STORE(2),              // S.D F2, 0(R1)
        BRANCH_COMPARE(3),     // BNE R1, R2, LOOP
        BRANCH_ZERO(2);        // BEQZ R4, END

        private final int operandCount;

        Format(int operandCount) {
            this.operandCount = operandCount;
        }

        public int operandCount() {
            return operandCount;
        }
    }

    // Other spellings used in the lectures and tutorials, and what they mean here.
    // (U = unsigned; on 64-bit values we treat it the same as the signed version.)
    private static final Map<String, Opcode> ALIASES = Map.ofEntries(
            Map.entry("DADDI", ADDI), Map.entry("DADDIU", ADDI), Map.entry("DADDUI", ADDI),
            Map.entry("ADDIU", ADDI), Map.entry("DSUBI", SUBI), Map.entry("DSUBUI", SUBI),
            Map.entry("ADD", DADD), Map.entry("ADDU", DADD), Map.entry("DADDU", DADD),
            Map.entry("SUB", DSUB), Map.entry("SUBU", DSUB), Map.entry("DSUBU", DSUB),
            Map.entry("MUL", DMUL), Map.entry("MULU", DMUL), Map.entry("DMULU", DMUL),
            Map.entry("DIV", DDIV), Map.entry("DIVU", DDIV), Map.entry("DDIVU", DDIV),
            Map.entry("SLL", DSLL), Map.entry("SRL", DSRL), Map.entry("SRA", DSRA),
            Map.entry("SLLV", DSLLV), Map.entry("SRLV", DSRLV), Map.entry("SRAV", DSRAV));

    private static final Map<String, Opcode> BY_NAME = new HashMap<>();

    static {
        for (Opcode op : values()) {
            BY_NAME.put(op.mnemonic, op);
        }
        BY_NAME.putAll(ALIASES);
    }

    private final String mnemonic;
    private final Format format;
    private final Register.Type dataRegisterType;
    private final int memoryBytes;

    Opcode(String mnemonic, Format format, Register.Type dataRegisterType, int memoryBytes) {
        this.mnemonic = mnemonic;
        this.format = format;
        this.dataRegisterType = dataRegisterType;
        this.memoryBytes = memoryBytes;
    }

    /** Finds an instruction by how it is written ("l.d" and "L.D" both work). Returns null if unknown. */
    public static Opcode fromMnemonic(String mnemonic) {
        if (mnemonic == null) {
            return null;
        }
        return BY_NAME.get(mnemonic.trim().toUpperCase(Locale.ROOT));
    }

    /** How the instruction is written, e.g. "L.D". */
    public String mnemonic() {
        return mnemonic;
    }

    public Format format() {
        return format;
    }

    /**
     * Whether the instruction's main register is an R or an F register: the destination of
     * arithmetic and loads, the value saved by stores, or the registers a branch compares.
     * (The base register of a load/store, like R1 in 8(R1), is always an R register.)
     */
    public Register.Type dataRegisterType() {
        return dataRegisterType;
    }

    /** Bytes read or written in memory: 4 or 8 for loads/stores, 0 for everything else. */
    public int memoryBytes() {
        return memoryBytes;
    }

    public boolean isLoad() {
        return format == Format.LOAD;
    }

    public boolean isStore() {
        return format == Format.STORE;
    }

    public boolean isMemory() {
        return isLoad() || isStore();
    }

    public boolean isBranch() {
        return format == Format.BRANCH_COMPARE || format == Format.BRANCH_ZERO;
    }

    public boolean isFpArithmetic() {
        return format == Format.FP_ARITHMETIC;
    }

    /** True for all integer ALU instructions (ADDI, DADD, AND, DSLL, LUI, ...). */
    public boolean isIntegerArithmetic() {
        return format == Format.INTEGER_IMMEDIATE || format == Format.INTEGER_REGISTER
                || format == Format.INTEGER_UPPER;
    }

    /** True for the integer instructions that have a constant (ADDI, ANDI, DSLL, LUI, ...). */
    public boolean isIntegerImmediate() {
        return format == Format.INTEGER_IMMEDIATE || format == Format.INTEGER_UPPER;
    }

    /** True for the shifts by a constant: DSLL, DSRL, DSRA. Their constant must be 0-63. */
    public boolean isShiftImmediate() {
        return this == DSLL || this == DSRL || this == DSRA;
    }

    /** True for the single-precision ones: ADD.S, SUB.S, MUL.S, DIV.S, L.S, S.S. */
    public boolean isSinglePrecision() {
        return mnemonic.endsWith(".S");
    }

    /** True if the instruction writes a register (arithmetic and loads do; stores and branches don't). */
    public boolean writesRegister() {
        return !isStore() && !isBranch();
    }

    @Override
    public String toString() {
        return mnemonic;
    }
}
