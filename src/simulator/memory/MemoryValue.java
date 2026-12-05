package simulator.memory;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Objects;

import simulator.model.Opcode;
import simulator.model.Register;

/**
 * A typed 4- or 8-byte value. Keeping raw bits preserves all 64 integer bits and IEEE-754 values.
 * All memory values use big-endian order: the most significant byte is at the smallest address.
 */
public record MemoryValue(long rawBits, int byteCount, Register.Type registerType) {
    public MemoryValue {
        Objects.requireNonNull(registerType, "registerType");
        if (byteCount != 4 && byteCount != 8) {
            throw new IllegalArgumentException("A memory value must contain 4 or 8 bytes");
        }
        if (byteCount == 4) {
            rawBits &= 0xffff_ffffL;
        }
    }

    public static MemoryValue ofInt(int value) {
        return new MemoryValue(value, 4, Register.Type.INTEGER);
    }

    public static MemoryValue ofLong(long value) {
        return new MemoryValue(value, 8, Register.Type.INTEGER);
    }

    public static MemoryValue ofFloat(float value) {
        return new MemoryValue(Float.floatToRawIntBits(value), 4, Register.Type.FLOATING);
    }

    public static MemoryValue ofDouble(double value) {
        return new MemoryValue(Double.doubleToRawLongBits(value), 8, Register.Type.FLOATING);
    }

    /** Decode LW/LD/L.S/L.D (or the corresponding store's byte representation). */
    public static MemoryValue fromBytes(Opcode opcode, byte[] bytes) {
        Objects.requireNonNull(opcode, "opcode");
        Objects.requireNonNull(bytes, "bytes");
        if (!opcode.isMemory() || bytes.length != opcode.memoryBytes()) {
            throw new IllegalArgumentException("Byte count does not match memory opcode " + opcode);
        }
        ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN);
        long bits = bytes.length == 4 ? buffer.getInt() : buffer.getLong();
        return new MemoryValue(bits, bytes.length, opcode.dataRegisterType());
    }

    public byte[] toBytes() {
        ByteBuffer buffer = ByteBuffer.allocate(byteCount).order(ByteOrder.BIG_ENDIAN);
        if (byteCount == 4) {
            buffer.putInt((int) rawBits);
        } else {
            buffer.putLong(rawBits);
        }
        return buffer.array();
    }

    /** LW sign-extends its 32-bit word; LD returns the full 64-bit integer. */
    public long asLong() {
        if (registerType != Register.Type.INTEGER) {
            throw new IllegalStateException("This value belongs to a floating-point register");
        }
        return byteCount == 4 ? (int) rawBits : rawBits;
    }

    /** A single-precision load is rounded as a float before it is widened to double. */
    public double asDouble() {
        if (registerType != Register.Type.FLOATING) {
            throw new IllegalStateException("This value belongs to an integer register");
        }
        return byteCount == 4 ? Float.intBitsToFloat((int) rawBits) : Double.longBitsToDouble(rawBits);
    }

    /** Prevent accidentally saving a floating-point value with an integer store, or vice versa. */
    public boolean matches(Opcode opcode) {
        return opcode != null && opcode.isMemory() && opcode.memoryBytes() == byteCount
                && opcode.dataRegisterType() == registerType;
    }

    @Override
    public String toString() {
        return registerType == Register.Type.INTEGER ? Long.toString(asLong()) : Double.toString(asDouble());
    }
}
