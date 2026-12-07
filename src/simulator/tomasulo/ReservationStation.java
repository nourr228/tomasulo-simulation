package simulator.tomasulo;

final class ReservationStation {
    final String name;
    final StationType type;
    StationStatus status = StationStatus.FREE;
    DynamicInstruction task;
    Operand first, second;
    int remaining;
    ReservationStation(String name, StationType type) { this.name = name; this.type = type; }
    void allocate(DynamicInstruction task, Operand first, Operand second, int latency) {
        this.task = task;
        this.first = first;
        this.second = second;
        remaining = latency;
        status = StationStatus.BUSY;
    }
    boolean ready() { return first.ready() && (second == null || second.ready()); }
    void receive(long id, simulator.memory.MemoryValue value) {
        if (first != null) first.receive(id, value);
        if (second != null) second.receive(id, value);
    }
    void clear() {
        task = null; first = second = null; remaining = 0; status = StationStatus.FREE;
    }
}
