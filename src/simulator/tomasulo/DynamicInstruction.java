package simulator.tomasulo;

import simulator.model.Instruction;
import simulator.operations.BranchControl;
import simulator.model.SimulationState;

final class DynamicInstruction {
    final long id;
    final BranchControl.FetchedInstruction token;
    String station;
    String status = "QUEUED";
    long issue = -1, start = -1, end = -1, write = -1, completion = -1;
    Boolean actualTaken;
    DynamicInstruction(long id, BranchControl.FetchedInstruction token) {
        this.id = id;
        this.token = token;
    }
    Instruction instruction() { return token.instruction(); }
    SimulationState.InstructionView view() {
        return new SimulationState.InstructionView(id, instruction(), station, status, issue, start,
                end, write, completion, instruction().isBranch() ? token.predictedTaken() : null, actualTaken);
    }
}
