package simulator.tomasulo;

import simulator.memory.MemoryValue;

final class PendingMemoryOperands {
    final DynamicInstruction task;
    final Operand base, storeData;
    boolean addressResolved, dataResolved, authorized;
    PendingMemoryOperands(DynamicInstruction task, Operand base, Operand storeData) {
        this.task = task; this.base = base; this.storeData = storeData;
    }
    void receive(long id, MemoryValue value) {
        base.receive(id, value);
        if (storeData != null) storeData.receive(id, value);
    }
}
