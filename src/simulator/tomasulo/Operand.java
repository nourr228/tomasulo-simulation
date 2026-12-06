package simulator.tomasulo;

import simulator.memory.MemoryValue;

final class Operand {
    MemoryValue value;
    Long producerId;
    Operand(MemoryValue value, Long producerId) {
        this.value = value;
        this.producerId = producerId;
    }
    boolean ready() { return producerId == null; }
    void receive(long id, MemoryValue result) {
        if (producerId != null && producerId == id) {
            value = result;
            producerId = null;
        }
    }
}
