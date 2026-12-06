package simulator.model;

import java.util.List;
import java.util.Map;
import simulator.memory.DataCache;
import simulator.memory.MemorySystem;
import simulator.memory.MemoryValue;
import simulator.operations.BranchControl;

/** Read-only, engine-independent view. Pipeline can leave Tomasulo-specific lists empty. */
public record SimulationState(long cycle, boolean finished,
                              List<RegisterView> integerRegisters, List<RegisterView> floatingRegisters,
                              List<StationView> stations, List<InstructionView> instructions,
                              List<MemorySystem.BufferEntry> loadBuffers, List<MemorySystem.BufferEntry> storeBuffers,
                              List<MemoryDependencyView> memoryDependencies, List<DataCache.CacheLine> cacheLines,
                              DataCache.Statistics cacheStatistics, List<Instruction> instructionQueue,
                              int nextFetchIndex, BranchControl.Statistics branchStatistics,
                              Map<Integer, Integer> branchCounters, BroadcastView broadcast,
                              List<PipelineStageView> pipelineStages, List<String> events) {
    public SimulationState {
        integerRegisters = List.copyOf(integerRegisters);
        floatingRegisters = List.copyOf(floatingRegisters);
        stations = List.copyOf(stations);
        instructions = List.copyOf(instructions);
        loadBuffers = List.copyOf(loadBuffers);
        storeBuffers = List.copyOf(storeBuffers);
        memoryDependencies = List.copyOf(memoryDependencies);
        cacheLines = List.copyOf(cacheLines);
        instructionQueue = List.copyOf(instructionQueue);
        branchCounters = Map.copyOf(branchCounters);
        pipelineStages = List.copyOf(pipelineStages);
        events = List.copyOf(events);
    }
    public record RegisterView(Register register, MemoryValue value, Long producerId, String qi) {}
    public record OperandView(MemoryValue value, Long producerId, String tag) {}
    public record StationView(String name, String type, String status, Long instructionId,
                              Instruction instruction, OperandView first, OperandView second, int remainingCycles) {}
    public record InstructionView(long id, Instruction instruction, String station, String status,
                                  long issueCycle, long executionStart, long executionEnd, long writeResultCycle,
                                  long completionCycle, Boolean predictedTaken, Boolean actualTaken) {}
    public record MemoryDependencyView(long id, OperandView base, OperandView storeData,
                                       int preparationRemaining, boolean blockedByBranch) {}
    public record BroadcastView(long id, String station, MemoryValue value) {}
    public record PipelineStageView(String stage, Long instructionId, Instruction instruction, String status) {}
    public long completedInstructions() {
        return instructions.stream().filter(i -> i.status().equals("COMPLETED")).count();
    }
    public double cpi() { return completedInstructions() == 0 ? 0 : (double) cycle / completedInstructions(); }
}
