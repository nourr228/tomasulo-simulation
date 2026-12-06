package simulator.tomasulo;

import simulator.memory.MemoryValue;

final class PendingMemoryOperands {
    final DynamicInstruction task;
    final Operand base, storeData;
    int preparationRemaining;
    boolean addressResolved, dataResolved, authorized;
    PendingMemoryOperands(DynamicInstruction task, Operand base, Operand storeData, int latency) {
        this.task = task; this.base = base; this.storeData = storeData; preparationRemaining = latency;
    }
    void receive(long id, MemoryValue value) {
        base.receive(id, value);
        if (storeData != null) storeData.receive(id, value);
    }
}
