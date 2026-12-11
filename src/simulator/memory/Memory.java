package simulator.memory;

import java.util.Arrays;
import java.util.Objects;

public final class Memory {
    private final byte[] bytes;

    public Memory(int sizeBytes) {
        if (sizeBytes <= 0) {
            throw new IllegalArgumentException("Memory size must be positive");
        }
        bytes = new byte[sizeBytes];
    }

    public int size() {
        return bytes.length;
    }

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

    public void checkRange(int address, int length) {
        if (address < 0 || length <= 0 || length > bytes.length || address > bytes.length - length) {
            throw new IllegalArgumentException("Memory access [" + address + ", "
                    + ((long) address + length) + ") is outside [0, " + bytes.length + ")");
        }
    }
}
