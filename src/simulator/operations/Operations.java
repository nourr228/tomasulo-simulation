package simulator.operations;

import java.util.Objects;

import simulator.memory.MemoryValue;
import simulator.model.Instruction;
import simulator.model.Opcode;
import simulator.model.Register;

/** Pure instruction calculations shared by the Tomasulo and in-order engines. */
public final class Operations {
    private Operations() { }

    /**
     * Calculates an arithmetic instruction from the captured source values.
     * Floating-point single precision is rounded as a float at each operation.
     */
    public static MemoryValue execute(Instruction instruction, long source1, long source2) {
        Objects.requireNonNull(instruction, "instruction");
        Opcode opcode = instruction.getOpcode();
        return switch (opcode) {
            // Integer with a constant
            case ADDI -> MemoryValue.ofLong(source1 + instruction.getImmediate());
            case SUBI -> MemoryValue.ofLong(source1 - instruction.getImmediate());
            case ANDI -> MemoryValue.ofLong(source1 & instruction.getImmediate());
            case ORI -> MemoryValue.ofLong(source1 | instruction.getImmediate());
            case XORI -> MemoryValue.ofLong(source1 ^ instruction.getImmediate());
            case SLTI -> MemoryValue.ofLong(source1 < instruction.getImmediate() ? 1 : 0);
            case SLTIU -> MemoryValue.ofLong(Long.compareUnsigned(source1, instruction.getImmediate()) < 0 ? 1 : 0);
            case DSLL -> MemoryValue.ofLong(source1 << instruction.getImmediate());
            case DSRL -> MemoryValue.ofLong(source1 >>> instruction.getImmediate());
            case DSRA -> MemoryValue.ofLong(source1 >> instruction.getImmediate());
            case LUI -> MemoryValue.ofLong(instruction.getImmediate() << 16);
            // Integer with two registers (shift amounts use only the low 6 bits, 0-63)
            case DADD -> MemoryValue.ofLong(source1 + source2);
            case DSUB -> MemoryValue.ofLong(source1 - source2);
            case DMUL -> MemoryValue.ofLong(source1 * source2);
            case DDIV -> MemoryValue.ofLong(source2 == 0 ? 0 : source1 / source2);   // divide by 0 gives 0
            case AND -> MemoryValue.ofLong(source1 & source2);
            case OR -> MemoryValue.ofLong(source1 | source2);
            case XOR -> MemoryValue.ofLong(source1 ^ source2);
            case NOR -> MemoryValue.ofLong(~(source1 | source2));
            case SLT -> MemoryValue.ofLong(source1 < source2 ? 1 : 0);
            case SLTU -> MemoryValue.ofLong(Long.compareUnsigned(source1, source2) < 0 ? 1 : 0);
            case DSLLV -> MemoryValue.ofLong(source1 << (source2 & 63));
            case DSRLV -> MemoryValue.ofLong(source1 >>> (source2 & 63));
            case DSRAV -> MemoryValue.ofLong(source1 >> (source2 & 63));
            // Floating point
            case ADD_S -> MemoryValue.ofFloat(Float.intBitsToFloat((int) source1)
                    + Float.intBitsToFloat((int) source2));
            case SUB_S -> MemoryValue.ofFloat(Float.intBitsToFloat((int) source1)
                    - Float.intBitsToFloat((int) source2));
            case MUL_S -> MemoryValue.ofFloat(Float.intBitsToFloat((int) source1)
                    * Float.intBitsToFloat((int) source2));
            case DIV_S -> MemoryValue.ofFloat(Float.intBitsToFloat((int) source1)
                    / Float.intBitsToFloat((int) source2));
            case ADD_D -> MemoryValue.ofDouble(Double.longBitsToDouble(source1)
                    + Double.longBitsToDouble(source2));
            case SUB_D -> MemoryValue.ofDouble(Double.longBitsToDouble(source1)
                    - Double.longBitsToDouble(source2));
            case MUL_D -> MemoryValue.ofDouble(Double.longBitsToDouble(source1)
                    * Double.longBitsToDouble(source2));
            case DIV_D -> MemoryValue.ofDouble(Double.longBitsToDouble(source1)
                    / Double.longBitsToDouble(source2));
            default -> throw new IllegalArgumentException(opcode + " is not an arithmetic instruction");
        };
    }

    /** Calculates an arithmetic instruction from typed register values. */
    public static MemoryValue execute(Instruction instruction, MemoryValue source1, MemoryValue source2) {
        Objects.requireNonNull(instruction, "instruction");
        Objects.requireNonNull(source1, "source1");
        Opcode opcode = instruction.getOpcode();
        if (opcode.format() == Opcode.Format.INTEGER_UPPER) {
            return execute(instruction, 0, 0);   // LUI reads no register
        }
        if (opcode.isIntegerImmediate()) {
            requireType(source1, Register.Type.INTEGER, "source1");
            return execute(instruction, source1.asLong(), 0);
        }
        if (opcode.isIntegerArithmetic()) {   // DADD, DMUL, AND, SLT, ... use two integer registers
            Objects.requireNonNull(source2, "source2");
            requireType(source1, Register.Type.INTEGER, "source1");
            requireType(source2, Register.Type.INTEGER, "source2");
            return execute(instruction, source1.asLong(), source2.asLong());
        }
        if (!opcode.isFpArithmetic()) {
            throw new IllegalArgumentException(opcode + " is not an arithmetic instruction");
        }
        Objects.requireNonNull(source2, "source2");
        requireType(source1, Register.Type.FLOATING, "source1");
        requireType(source2, Register.Type.FLOATING, "source2");
        if (opcode.isSinglePrecision()) {
            long bits1 = Float.floatToRawIntBits((float) source1.asDouble());
            long bits2 = Float.floatToRawIntBits((float) source2.asDouble());
            return execute(instruction, bits1, bits2);
        }
        return execute(instruction, Double.doubleToRawLongBits(source1.asDouble()),
                Double.doubleToRawLongBits(source2.asDouble()));
    }

    /** Evaluates BEQ, BNE, BEQZ or BNEZ using integer register values. */
    public static boolean evaluateBranch(Instruction instruction, long source1, long source2) {
        Objects.requireNonNull(instruction, "instruction");
        return switch (instruction.getOpcode()) {
            case BEQ -> source1 == source2;
            case BNE -> source1 != source2;
            case BEQZ -> source1 == 0;
            case BNEZ -> source1 != 0;
            default -> throw new IllegalArgumentException(instruction.getOpcode() + " is not a branch");
        };
    }

    /** Evaluates an integer branch from typed register values. */
    public static boolean evaluateBranch(Instruction instruction, MemoryValue source1, MemoryValue source2) {
        Objects.requireNonNull(instruction, "instruction");
        Objects.requireNonNull(source1, "source1");
        requireType(source1, Register.Type.INTEGER, "source1");
        long second = 0;
        switch (instruction.getOpcode()) {
            case BEQ, BNE -> {
                Objects.requireNonNull(source2, "source2");
                requireType(source2, Register.Type.INTEGER, "source2");
                second = source2.asLong();
            }
            case BEQZ, BNEZ -> { }
            default -> throw new IllegalArgumentException(instruction.getOpcode() + " is not a branch");
        }
        return evaluateBranch(instruction, source1.asLong(), second);
    }

    private static void requireType(MemoryValue value, Register.Type expected, String operand) {
        if (value.registerType() != expected) {
            throw new IllegalArgumentException(operand + " must be " + expected.description());
        }
    }
}
