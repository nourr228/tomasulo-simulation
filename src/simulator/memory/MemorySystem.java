package simulator.memory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import simulator.model.Instruction;

public final class MemorySystem {
    public enum State {
        WAITING, EXECUTING, READY
    }

    public record BufferEntry(String slot, long sequence, Instruction instruction, State state,
                              Integer address, MemoryValue storeValue, MemoryValue loadResult,
                              boolean storeAuthorized, long issuedCycle, long startedCycle,
                              long completedCycle, long remainingCycles,
                              DataCache.AccessTiming timing, String waitingReason) {
    }

    public record Completion(long sequence, Instruction instruction, int address, MemoryValue value,
                             long cycle, DataCache.AccessTiming timing) {
    }

    private static final class Entry {
        private final String slot;
        private final long sequence;
        private final Instruction instruction;
        private final long issuedCycle;
        private final int extraExecutionCycles;
        private State state = State.WAITING;
        private Integer address;
        private MemoryValue storeValue;
        private MemoryValue loadResult;
        private boolean storeAuthorized;
        private long startedCycle = -1;
        private long completedCycle = -1;
        private long remainingCycles;
        private DataCache.AccessTiming timing;

        private Entry(String slot, long sequence, Instruction instruction, long issuedCycle, int extraExecutionCycles) {
            this.slot = slot;
            this.sequence = sequence;
            this.instruction = instruction;
            this.issuedCycle = issuedCycle;
            this.extraExecutionCycles = extraExecutionCycles;
        }
    }

    private final MemoryConfig config;
    private final Memory memory;
    private final DataCache cache;
    private final boolean lectureIssuePolicy;
    private final Map<Long, Entry> entries = new LinkedHashMap<>();
    private final List<Entry> activeRequests = new ArrayList<>();
    private final int maxConcurrentOperations;
    private long cycle;
    private long lastIssuedSequence = -1;
    private record Released(long sequence, boolean load, int address, int bytes) {}
    private final List<Released> releasedThisCycle = new ArrayList<>();

    public MemorySystem(MemoryConfig config) {
        this(config, false);
    }

    public MemorySystem(MemoryConfig config, boolean lectureIssuePolicy) {
        this.lectureIssuePolicy = lectureIssuePolicy;
        this.maxConcurrentOperations = lectureIssuePolicy ? 2 : 1;
        this.config = Objects.requireNonNull(config, "config");
        memory = new Memory(config.memorySizeBytes());
        cache = new DataCache(memory, config);
    }

    public boolean issue(long sequence, Instruction instruction) {
        return issue(sequence, instruction, 0);
    }

    public boolean issue(long sequence, Instruction instruction, int extraExecutionCycles) {
        if (extraExecutionCycles < 0) throw new IllegalArgumentException("Negative execution delay");
        Objects.requireNonNull(instruction, "instruction");
        if (!instruction.isMemory()) {
            throw new IllegalArgumentException("Only loads and stores can enter memory buffers");
        }
        if (sequence < 0 || sequence <= lastIssuedSequence) {
            throw new IllegalArgumentException("Dynamic instruction IDs must increase in issue order");
        }
        String slot = findFreeSlot(instruction.isLoad());
        if (slot == null) {
            return false;
        }
        entries.put(sequence, new Entry(slot, sequence, instruction, cycle, extraExecutionCycles));
        lastIssuedSequence = sequence;
        return true;
    }

    private String findFreeSlot(boolean load) {
        int capacity = load ? config.loadBufferCount() : config.storeBufferCount();
        String prefix = load ? "L" : "S";
        for (int slot = 1; slot <= capacity; slot++) {
            String name = prefix + slot;
            boolean occupied = entries.values().stream().anyMatch(entry -> entry.slot.equals(name));
            if (!occupied) {
                return name;
            }
        }
        return null;
    }

    public void resolveAddress(long sequence, long baseValue) {
        Entry entry = requireWaiting(sequence);
        if (entry.address != null) {
            throw new IllegalStateException("Address is already resolved for instruction " + sequence);
        }
        int address = effectiveAddress(entry.instruction, baseValue);
        entry.address = address;
    }

    public int effectiveAddress(Instruction instruction, long baseValue) {
        long effective;
        try {
            effective = Math.addExact(baseValue, instruction.getOffset());
        } catch (ArithmeticException exception) {
            throw new IllegalArgumentException("Effective address overflows a 64-bit integer", exception);
        }
        if (effective < 0 || effective > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Effective address is outside simulated memory: " + effective);
        }
        int address = (int) effective;
        memory.checkRange(address, instruction.getOpcode().memoryBytes());
        return address;
    }

    public String issueConflict(long sequence, Instruction instruction, int address) {
        for (Entry older : entries.values()) {
            if (older.sequence >= sequence) break;
            if (instruction.isLoad() && older.instruction.isLoad()) continue;
            if (older.address == null) return "Waiting for older address " + older.sequence;
            if (rangesOverlap(address, instruction.getOpcode().memoryBytes(),
                    older.address, older.instruction.getOpcode().memoryBytes())) {
                return "Address clash with older instruction " + older.sequence;
            }
        }
        if (lectureIssuePolicy) {
            for (Released older : releasedThisCycle) {
                if (older.sequence >= sequence) continue;
                if (instruction.isLoad() && older.load) continue;
                if (rangesOverlap(address, instruction.getOpcode().memoryBytes(), older.address, older.bytes)) {
                    return "Address clash with older instruction " + older.sequence + " (write-back this cycle)";
                }
            }
        }
        return "";
    }

    public void resolveStoreValue(long sequence, MemoryValue value) {
        Entry entry = requireWaiting(sequence);
        requireStore(entry);
        Objects.requireNonNull(value, "value");
        if (entry.storeValue != null) {
            throw new IllegalStateException("Store data is already resolved for instruction " + sequence);
        }
        if (!value.matches(entry.instruction.getOpcode())) {
            throw new IllegalArgumentException("Store data type/width does not match "
                    + entry.instruction.getOpcode());
        }
        entry.storeValue = value;
    }

    public void authorizeStore(long sequence) {
        Entry entry = requireWaiting(sequence);
        requireStore(entry);
        entry.storeAuthorized = true;
    }

    public List<Completion> tick() {
        cycle++;
        releasedThisCycle.clear();
        for (Entry entry : entries.values()) {
            if (activeRequests.size() >= maxConcurrentOperations) break;
            if (entry.state != State.WAITING || !blockingReason(entry).isEmpty()) continue;
            entry.state = State.EXECUTING;
            entry.startedCycle = cycle;
            entry.timing = cache.preview(entry.address, entry.instruction.getOpcode().memoryBytes());
            entry.remainingCycles = Math.addExact(entry.timing.cycles(), entry.extraExecutionCycles);
            activeRequests.add(entry);
        }
        List<Entry> finished = new ArrayList<>();
        for (Entry entry : activeRequests) {
            if (--entry.remainingCycles == 0) finished.add(entry);
        }
        finished.sort(java.util.Comparator.comparingLong(entry -> entry.sequence));
        List<Completion> results = new ArrayList<>();
        for (Entry completed : finished) {
            MemoryValue value;
            if (completed.instruction.isLoad()) {
                DataCache.ReadResult read = cache.completeRead(completed.address,
                        completed.instruction.getOpcode().memoryBytes(), completed.timing);
                value = MemoryValue.fromBytes(completed.instruction.getOpcode(), read.data());
                completed.loadResult = value;
                completed.state = State.READY;
            } else {
                value = completed.storeValue;
                cache.completeWrite(completed.address, value.toBytes(), completed.timing);
                if (lectureIssuePolicy) {
                    completed.state = State.READY;
                } else {
                    entries.remove(completed.sequence);
                }
            }
            completed.completedCycle = cycle;
            activeRequests.remove(completed);
            results.add(new Completion(completed.sequence, completed.instruction,
                    completed.address, value, cycle, completed.timing));
        }
        return List.copyOf(results);
    }

    public void releaseStore(long sequence) {
        Entry entry = requireEntry(sequence);
        if (!entry.instruction.isStore() || entry.state != State.READY) {
            throw new IllegalStateException("Only a completed store can be released");
        }
        releasedThisCycle.add(new Released(sequence, false, entry.address, entry.instruction.getOpcode().memoryBytes()));
        entries.remove(sequence);
    }

    public void releaseLoad(long sequence) {
        Entry entry = requireEntry(sequence);
        if (!entry.instruction.isLoad() || entry.state != State.READY) {
            throw new IllegalStateException("Only a completed load can be released");
        }
        releasedThisCycle.add(new Released(sequence, true, entry.address, entry.instruction.getOpcode().memoryBytes()));
        entries.remove(sequence);
    }

    public int flushAfter(long sequence) {
        activeRequests.removeIf(entry -> entry.sequence > sequence);
        int before = entries.size();
        entries.entrySet().removeIf(entry -> entry.getKey() > sequence);
        return before - entries.size();
    }

    private String blockingReason(Entry candidate) {
        if (candidate.state == State.READY) {
            return candidate.instruction.isLoad() ? "Waiting for load write-back / CDB" : "Waiting for store write result";
        }
        if (candidate.state == State.EXECUTING) {
            return "";
        }
        if (candidate.address == null) {
            return "Waiting for base register / effective address";
        }
        if (candidate.instruction.isStore()) {
            if (candidate.storeValue == null) {
                return "Waiting for store data";
            }
            if (!candidate.storeAuthorized) {
                return "Waiting for safe store authorization";
            }
        }
        for (Entry older : entries.values()) {
            if (older.sequence >= candidate.sequence) {
                break;
            }
            if (older.state == State.READY) {
                continue;
            }
            if (candidate.instruction.isLoad() && older.instruction.isLoad()) {
                continue;
            }
            if (!lectureIssuePolicy && candidate.instruction.isStore() && older.instruction.isStore()) {
                return "Waiting for older store " + older.sequence;
            }
            if (older.address == null) {
                return "Waiting for older address " + older.sequence;
            }
            if (overlaps(candidate, older)) {
                return "Address clash with older instruction " + older.sequence;
            }
        }
        if (activeRequests.size() >= maxConcurrentOperations) return "Waiting for data-cache port";
        return "";
    }

    private static boolean overlaps(Entry first, Entry second) {
        return rangesOverlap(first.address, first.instruction.getOpcode().memoryBytes(),
                second.address, second.instruction.getOpcode().memoryBytes());
    }

    private static boolean rangesOverlap(int a, int aBytes, int b, int bBytes) {
        return a < (long) b + bBytes && b < (long) a + aBytes;
    }

    private Entry requireEntry(long sequence) {
        Entry entry = entries.get(sequence);
        if (entry == null) {
            throw new IllegalArgumentException("No memory buffer for instruction " + sequence);
        }
        return entry;
    }

    private Entry requireWaiting(long sequence) {
        Entry entry = requireEntry(sequence);
        if (entry.state != State.WAITING) {
            throw new IllegalStateException("Instruction " + sequence + " has already started");
        }
        return entry;
    }

    private static void requireStore(Entry entry) {
        if (!entry.instruction.isStore()) {
            throw new IllegalArgumentException("Instruction " + entry.sequence + " is not a store");
        }
    }

    public MemoryConfig getConfig() {
        return config;
    }

    public long getCycle() {
        return cycle;
    }

    public boolean hasPendingRequests() {
        return !entries.isEmpty();
    }

    public BufferEntry getBuffer(long sequence) {
        return snapshot(requireEntry(sequence));
    }

    public List<BufferEntry> getLoadBuffers() {
        return snapshots(true);
    }

    public List<BufferEntry> getStoreBuffers() {
        return snapshots(false);
    }

    private List<BufferEntry> snapshots(boolean loads) {
        List<BufferEntry> result = new ArrayList<>();
        for (Entry entry : entries.values()) {
            if (entry.instruction.isLoad() == loads) {
                result.add(snapshot(entry));
            }
        }
        return List.copyOf(result);
    }

    private BufferEntry snapshot(Entry entry) {
        return new BufferEntry(entry.slot, entry.sequence, entry.instruction, entry.state, entry.address,
                entry.storeValue, entry.loadResult, entry.storeAuthorized, entry.issuedCycle,
                entry.startedCycle, entry.completedCycle, entry.remainingCycles, entry.timing,
                blockingReason(entry));
    }

    public List<DataCache.CacheLine> getCacheLines() {
        return cache.getLines();
    }

    public DataCache.Statistics getCacheStatistics() {
        return cache.getStatistics();
    }

    public byte[] getMemoryBytes(int address, int length) {
        return memory.readBytes(address, length);
    }

    public void preloadBytes(int address, byte[] bytes) {
        if (cycle != 0 || !entries.isEmpty()) {
            throw new IllegalStateException("Preload memory before issuing or ticking the simulation");
        }
        memory.writeBytes(address, bytes);
        cache.clear();
    }

    public void preload(int address, MemoryValue value) {
        preloadBytes(address, Objects.requireNonNull(value, "value").toBytes());
    }

    public void reset() {
        entries.clear();
        activeRequests.clear();
        cache.clear();
        memory.clear();
        cycle = 0;
        lastIssuedSequence = -1;
    }
}
