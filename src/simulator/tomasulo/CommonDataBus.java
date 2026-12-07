package simulator.tomasulo;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import simulator.memory.MemoryValue;
import simulator.model.SimulationState;

final class CommonDataBus {
    record Result(DynamicInstruction task, MemoryValue value, long readyCycle, boolean load) {}
    private final List<Result> pending = new ArrayList<>();
    SimulationState.BroadcastView last;
    void enqueue(Result result) { pending.add(result); }
    Result select(long cycle) {
        last = null;
        Result selected = pending.stream().filter(r -> r.readyCycle() < cycle)
                .min(Comparator.comparingLong(r -> r.task().id)).orElse(null);
        if (selected != null) {
            pending.remove(selected);
            last = new SimulationState.BroadcastView(selected.task().id, selected.task().station, selected.value());
        }
        return selected;
    }
    void flushAfter(long id) { pending.removeIf(r -> r.task().id > id); }
    boolean empty() { return pending.isEmpty(); }
}
