package simulator.tomasulo;

import java.util.Map;
import java.util.TreeMap;
import simulator.model.Register;
import simulator.memory.MemoryValue;

final class RegisterFile {
    private final Map<Register, RegisterEntry> entries = new TreeMap<>();
    RegisterFile(Map<Register, MemoryValue> initial) {
        for (int i = 0; i < 32; i++) {
            entries.put(Register.integer(i), new RegisterEntry(MemoryValue.ofLong(0), null));
            entries.put(Register.floating(i), new RegisterEntry(MemoryValue.ofDouble(0), null));
        }
        initial.forEach((r, v) -> entries.put(r, new RegisterEntry(v, null)));
    }
    Operand capture(Register r) {
        if (r == null) return null;
        RegisterEntry entry = entries.get(r);
        return entry.producerId() == null ? new Operand(entry.value(), null)
                : new Operand(null, entry.producerId());
    }
    void rename(Register r, long id) {
        if (r != null && !r.isZeroRegister()) entries.put(r, new RegisterEntry(entries.get(r).value(), id));
    }
    void broadcast(long id, MemoryValue value) { applyBroadcast(entries, id, value); }
    static void applyBroadcast(Map<Register, RegisterEntry> map, long id, MemoryValue value) {
        map.replaceAll((r, entry) -> entry.producerId() != null && entry.producerId() == id
                ? new RegisterEntry(value, null) : entry);
    }
    Map<Register, RegisterEntry> snapshot() { return new TreeMap<>(entries); }
    void restore(Map<Register, RegisterEntry> saved) { entries.clear(); entries.putAll(saved); }
    MemoryValue value(Register r) { return entries.get(r).value(); }
}
