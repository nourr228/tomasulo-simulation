package simulator.model;

import simulator.memory.MemoryConfig;
import simulator.memory.MemoryValue;
import java.util.Map;
import java.util.EnumMap;
import java.util.Objects;

/** Shared, immutable inputs. branchStationCount is retained for source compatibility;
 * Tomasulo now uses integerStationCount for the shared integer/branch pool. */
public record SimulationConfig(int addStationCount, int mulStationCount,
                               int integerStationCount, int branchStationCount,
                               Map<Opcode, Integer> latencies, MemoryConfig memoryConfig,
                               Map<Register, MemoryValue> initialRegisters,
                               Map<Integer, MemoryValue> initialMemory) {
    public SimulationConfig {
        if (addStationCount < 0 || mulStationCount < 0 || integerStationCount < 0 || branchStationCount < 0)
            throw new IllegalArgumentException("Station counts cannot be negative");
        latencies = Map.copyOf(latencies);
        for (Opcode op : Opcode.values()) {
            if (!latencies.containsKey(op) || latencies.get(op) < 1)
                throw new IllegalArgumentException("Missing or invalid latency for " + op);
        }
        Objects.requireNonNull(memoryConfig);
        initialRegisters = Map.copyOf(initialRegisters);
        initialMemory = Map.copyOf(initialMemory);
        initialRegisters.forEach((r, v) -> {
            if (r.type() != v.registerType()) throw new IllegalArgumentException("Wrong register type: " + r);
            if (r.isZeroRegister() && v.asLong() != 0) throw new IllegalArgumentException("R0 must be zero");
        });
        // Reject overlapping initial values so initialization is deterministic.
        var addresses = initialMemory.keySet().stream().sorted().toList();
        long end = 0;
        for (int address : addresses) {
            if (address < end || (long) address + initialMemory.get(address).byteCount() > memoryConfig.memorySizeBytes())
                throw new IllegalArgumentException("Invalid or overlapping initial memory at " + address);
            end = (long) address + initialMemory.get(address).byteCount();
        }
    }
    public int latency(Opcode opcode) { return latencies.get(opcode); }
    public static SimulationConfig defaults() {
        var times = new EnumMap<Opcode, Integer>(Opcode.class);
        for (Opcode op : Opcode.values()) times.put(op, switch (op) {
            case ADD_S, ADD_D, SUB_S, SUB_D -> 4;
            case MUL_S, MUL_D -> 6;
            case DIV_S, DIV_D -> 10;
            default -> 1;
        });
        return new SimulationConfig(3, 2, 2, 1, times,
                new MemoryConfig(1024, 64, 16, 1, 8, 3, 3), Map.of(), Map.of());
    }
}
