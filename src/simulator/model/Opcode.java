package simulator.model;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public enum Opcode {
    ADD_D("ADD.D", Format.FP_ARITHMETIC, Register.Type.FLOATING, 0),
    ADD_S("ADD.S", Format.FP_ARITHMETIC, Register.Type.FLOATING, 0),
    SUB_D("SUB.D", Format.FP_ARITHMETIC, Register.Type.FLOATING, 0),
    SUB_S("SUB.S", Format.FP_ARITHMETIC, Register.Type.FLOATING, 0),
    MUL_D("MUL.D", Format.FP_ARITHMETIC, Register.Type.FLOATING, 0),
    MUL_S("MUL.S", Format.FP_ARITHMETIC, Register.Type.FLOATING, 0),
    DIV_D("DIV.D", Format.FP_ARITHMETIC, Register.Type.FLOATING, 0),
    DIV_S("DIV.S", Format.FP_ARITHMETIC, Register.Type.FLOATING, 0),

    ADDI("ADDI", Format.INTEGER_IMMEDIATE, Register.Type.INTEGER, 0),
    SUBI("SUBI", Format.INTEGER_IMMEDIATE, Register.Type.INTEGER, 0),
    ANDI("ANDI", Format.INTEGER_IMMEDIATE, Register.Type.INTEGER, 0),
    ORI("ORI", Format.INTEGER_IMMEDIATE, Register.Type.INTEGER, 0),
    XORI("XORI", Format.INTEGER_IMMEDIATE, Register.Type.INTEGER, 0),
    SLTI("SLTI", Format.INTEGER_IMMEDIATE, Register.Type.INTEGER, 0),
    SLTIU("SLTIU", Format.INTEGER_IMMEDIATE, Register.Type.INTEGER, 0),
    DSLL("DSLL", Format.INTEGER_IMMEDIATE, Register.Type.INTEGER, 0),
    DSRL("DSRL", Format.INTEGER_IMMEDIATE, Register.Type.INTEGER, 0),
    DSRA("DSRA", Format.INTEGER_IMMEDIATE, Register.Type.INTEGER, 0),

    LUI("LUI", Format.INTEGER_UPPER, Register.Type.INTEGER, 0),

    DADD("DADD", Format.INTEGER_REGISTER, Register.Type.INTEGER, 0),
    DSUB("DSUB", Format.INTEGER_REGISTER, Register.Type.INTEGER, 0),
    DMUL("DMUL", Format.INTEGER_REGISTER, Register.Type.INTEGER, 0),
    DDIV("DDIV", Format.INTEGER_REGISTER, Register.Type.INTEGER, 0),
    AND("AND", Format.INTEGER_REGISTER, Register.Type.INTEGER, 0),
    OR("OR", Format.INTEGER_REGISTER, Register.Type.INTEGER, 0),
    XOR("XOR", Format.INTEGER_REGISTER, Register.Type.INTEGER, 0),
    NOR("NOR", Format.INTEGER_REGISTER, Register.Type.INTEGER, 0),
    SLT("SLT", Format.INTEGER_REGISTER, Register.Type.INTEGER, 0),
    SLTU("SLTU", Format.INTEGER_REGISTER, Register.Type.INTEGER, 0),
    DSLLV("DSLLV", Format.INTEGER_REGISTER, Register.Type.INTEGER, 0),
    DSRLV("DSRLV", Format.INTEGER_REGISTER, Register.Type.INTEGER, 0),
    DSRAV("DSRAV", Format.INTEGER_REGISTER, Register.Type.INTEGER, 0),

    LW("LW", Format.LOAD, Register.Type.INTEGER, 4),
    LD("LD", Format.LOAD, Register.Type.INTEGER, 8),
    L_S("L.S", Format.LOAD, Register.Type.FLOATING, 4),
    L_D("L.D", Format.LOAD, Register.Type.FLOATING, 8),

    SW("SW", Format.STORE, Register.Type.INTEGER, 4),
    SD("SD", Format.STORE, Register.Type.INTEGER, 8),
    S_S("S.S", Format.STORE, Register.Type.FLOATING, 4),
    S_D("S.D", Format.STORE, Register.Type.FLOATING, 8),

    BEQ("BEQ", Format.BRANCH_COMPARE, Register.Type.INTEGER, 0),
    BNE("BNE", Format.BRANCH_COMPARE, Register.Type.INTEGER, 0),
    BEQZ("BEQZ", Format.BRANCH_ZERO, Register.Type.INTEGER, 0),
    BNEZ("BNEZ", Format.BRANCH_ZERO, Register.Type.INTEGER, 0);

    public enum Format {
        FP_ARITHMETIC(3),
        INTEGER_IMMEDIATE(3),
        INTEGER_REGISTER(3),
        INTEGER_UPPER(2),
        LOAD(2),
        STORE(2),
        BRANCH_COMPARE(3),
        BRANCH_ZERO(2);

        private final int operandCount;

        Format(int operandCount) {
            this.operandCount = operandCount;
        }

        public int operandCount() {
            return operandCount;
        }
    }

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

    public static Opcode fromMnemonic(String mnemonic) {
        if (mnemonic == null) {
            return null;
        }
        return BY_NAME.get(mnemonic.trim().toUpperCase(Locale.ROOT));
    }

    public String mnemonic() {
        return mnemonic;
    }

    public Format format() {
        return format;
    }

    public Register.Type dataRegisterType() {
        return dataRegisterType;
    }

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

    public boolean isIntegerArithmetic() {
        return format == Format.INTEGER_IMMEDIATE || format == Format.INTEGER_REGISTER
                || format == Format.INTEGER_UPPER;
    }

    public boolean isIntegerImmediate() {
        return format == Format.INTEGER_IMMEDIATE || format == Format.INTEGER_UPPER;
    }

    public boolean isShiftImmediate() {
        return this == DSLL || this == DSRL || this == DSRA;
    }

    public boolean isSinglePrecision() {
        return mnemonic.endsWith(".S");
    }

    public boolean writesRegister() {
        return !isStore() && !isBranch();
    }

    @Override
    public String toString() {
        return mnemonic;
    }
}
