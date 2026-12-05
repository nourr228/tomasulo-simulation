package simulator.memory;

import java.util.Arrays;
import java.util.Objects;

/**
 * Byte-addressed backing memory. Address 0 refers to the first byte, not the first word.
 * The cache owns accesses during execution; this class also supports preloading and inspection.
 */
public final class Memory {
    private final byte[] bytes;

    public Memory(int sizeBytes) {
        if (sizeBytes <= 0) {
            throw new IllegalArgumentException("Memory size must be positive");
        }
        bytes = new byte[sizeBytes]; // Java initializes every byte to zero.
    }

    public int size() {
        return bytes.length;
    }

    /** Returns a copy so a GUI cannot accidentally change simulated memory. */
    public byte[] readBytes(int address, int length) {
        checkRange(address, length);
        return Arrays.copyOfRange(bytes, address, address + length);
    }

    public void writeBytes(int address, byte[] data) {
        Objects.requireNonNull(data, "data");
        checkRange(address, data.length);
        System.arraycopy(data, 0, bytes, address, data.length);
    }

    public void clear() {
        Arrays.fill(bytes, (byte) 0);
    }

    /** Check the entire access before copying anything, including accesses crossing a block. */
    public void checkRange(int address, int length) {
        // Subtraction avoids overflowing address + length for very large input addresses.
        if (address < 0 || length <= 0 || length > bytes.length || address > bytes.length - length) {
            throw new IllegalArgumentException("Memory access [" + address + ", "
                    + ((long) address + length) + ") is outside [0, " + bytes.length + ")");
        }
    }
}
