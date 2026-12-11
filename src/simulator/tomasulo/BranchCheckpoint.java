package simulator.tomasulo;

import java.util.Map;
import simulator.model.Register;
import simulator.memory.MemoryValue;

final class BranchCheckpoint {
    final long branchId;
    final Map<Register, RegisterEntry> registers;
    BranchCheckpoint(long branchId, RegisterFile file) {
        this.branchId = branchId;
        registers = file.snapshot();
    }
    void receive(long id, MemoryValue value) {
        if (id < branchId) RegisterFile.applyBroadcast(registers, id, value);
    }
    void restore(RegisterFile file) { file.restore(registers); }
}
