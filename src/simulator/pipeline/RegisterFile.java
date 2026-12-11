package simulator.pipeline;

import simulator.memory.MemoryValue;
import simulator.model.Register;

public class RegisterFile {

    private final long[] intRegisters = new long[Register.Type.COUNT];
    private final double[] fpRegisters = new double[Register.Type.COUNT];

    public long getInt(int number) {
        return intRegisters[number];
    }

    public void setInt(int number, long value) {
        if (number != 0) {
            intRegisters[number] = value;
        }
    }

    public double getFloat(int number) {
        return fpRegisters[number];
    }

    public void setFloat(int number, double value) {
        fpRegisters[number] = value;
    }

    public MemoryValue getValue(Register register) {
        if (register.isInteger()) {
            return MemoryValue.ofLong(intRegisters[register.number()]);
        }
        return MemoryValue.ofDouble(fpRegisters[register.number()]);
    }

    public void setValue(Register register, MemoryValue value) {
        if (register.isInteger()) {
            setInt(register.number(), value.asLong());
        } else {
            setFloat(register.number(), value.asDouble());
        }
    }

    public void clear() {
        for (int i = 0; i < Register.Type.COUNT; i++) {
            intRegisters[i] = 0;
            fpRegisters[i] = 0;
        }
    }
}
