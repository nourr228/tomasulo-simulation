package simulator.pipeline;

import simulator.memory.MemoryValue;
import simulator.model.Register;

/**
 * The two register files: 32 integer registers (R0-R31) and 32 floating-point registers (F0-F31).
 * Integer registers hold a long. Floating-point registers hold a double.
 * R0 is always 0; writing to it does nothing.
 */
public class RegisterFile {

    private final long[] intRegisters = new long[Register.Type.COUNT];
    private final double[] fpRegisters = new double[Register.Type.COUNT];

    // ---------- Simple access by number (handy for the GUI and for preloading) ----------

    public long getInt(int number) {
        return intRegisters[number];
    }

    public void setInt(int number, long value) {
        if (number != 0) { // R0 always stays 0
            intRegisters[number] = value;
        }
    }

    public double getFloat(int number) {
        return fpRegisters[number];
    }

    public void setFloat(int number, double value) {
        fpRegisters[number] = value;
    }

    // ---------- Access with a Register object (used by the pipeline) ----------

    /** Returns the register value as a MemoryValue, the type used by Operations (M4). */
    public MemoryValue getValue(Register register) {
        if (register.isInteger()) {
            return MemoryValue.ofLong(intRegisters[register.number()]);
        }
        return MemoryValue.ofDouble(fpRegisters[register.number()]);
    }

    /** Writes a result into the register (used in the WB stage). */
    public void setValue(Register register, MemoryValue value) {
        if (register.isInteger()) {
            setInt(register.number(), value.asLong());
        } else {
            setFloat(register.number(), value.asDouble());
        }
    }

    /** Clears all registers back to 0. */
    public void clear() {
        for (int i = 0; i < Register.Type.COUNT; i++) {
            intRegisters[i] = 0;
            fpRegisters[i] = 0;
        }
    }
}
