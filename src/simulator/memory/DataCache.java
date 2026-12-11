package simulator.memory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class DataCache {
    public record AccessTiming(int blockHits, int blockMisses, long cycles) {
        public boolean isHit() {
            return blockMisses == 0;
        }
    }

    public record ReadResult(byte[] data, AccessTiming timing) {
        public ReadResult {
            data = data.clone();
        }

        @Override
        public byte[] data() {
            return data.clone();
        }
    }

    public record CacheLine(int blockNumber, int startAddress, List<Integer> bytes) {
        public CacheLine {
            bytes = List.copyOf(bytes);
        }
    }

    public record Statistics(long accesses, long hits, long misses) {
        public double hitRate() {
            return accesses == 0 ? 0.0 : (double) hits / accesses;
        }
    }

    private final Memory memory;
    private final MemoryConfig config;
    private final LinkedHashMap<Integer, byte[]> blocks = new LinkedHashMap<>(16, 0.75f, true);
    private long accesses;
    private long hits;
    private long misses;

    public DataCache(Memory memory, MemoryConfig config) {
        this.memory = Objects.requireNonNull(memory, "memory");
        this.config = Objects.requireNonNull(config, "config");
        if (memory.size() != config.memorySizeBytes()) {
            throw new IllegalArgumentException("Memory size does not match the cache configuration");
        }
    }

    public AccessTiming preview(int address, int length) {
        memory.checkRange(address, length);
        List<Integer> order = new ArrayList<>(blocks.keySet());
        int hits = 0;
        int misses = 0;
        int first = address / config.blockSizeBytes();
        int last = (address + length - 1) / config.blockSizeBytes();
        for (int block = first; block <= last; block++) {
            if (order.remove(Integer.valueOf(block))) {
                hits++;
            } else {
                misses++;
                if (order.size() == config.cacheLineCount()) {
                    order.remove(0);
                }
            }
            order.add(block);
        }
        return timing(hits, misses);
    }

    public ReadResult readBytes(int address, int length) {
        AccessTiming timing = preview(address, length);
        return completeRead(address, length, timing);
    }

    ReadResult completeRead(int address, int length, AccessTiming timing) {
        memory.checkRange(address, length);
        byte[] result = new byte[length];
        transfer(address, result, false);
        recordAccess(timing);
        return new ReadResult(result, timing);
    }

    public AccessTiming writeBytes(int address, byte[] data) {
        Objects.requireNonNull(data, "data");
        AccessTiming timing = preview(address, data.length);
        return completeWrite(address, data, timing);
    }

    AccessTiming completeWrite(int address, byte[] data, AccessTiming timing) {
        memory.checkRange(address, data.length);
        transfer(address, data, true);
        memory.writeBytes(address, data);
        recordAccess(timing);
        return timing;
    }

    private AccessTiming timing(int hits, int misses) {
        long cycles = config.hitLatency() + (misses > 0 ? (long) config.missPenalty() : 0L);
        return new AccessTiming(hits, misses, cycles);
    }

    private void transfer(int address, byte[] data, boolean write) {
        int copied = 0;
        while (copied < data.length) {
            int current = address + copied;
            int blockNumber = current / config.blockSizeBytes();
            int offset = current % config.blockSizeBytes();
            byte[] block = getOrFillBlock(blockNumber);
            int count = Math.min(data.length - copied, block.length - offset);
            if (write) {
                System.arraycopy(data, copied, block, offset, count);
            } else {
                System.arraycopy(block, offset, data, copied, count);
            }
            copied += count;
        }
    }

    private byte[] getOrFillBlock(int blockNumber) {
        byte[] existing = blocks.get(blockNumber);
        if (existing != null) {
            return existing;
        }
        if (blocks.size() == config.cacheLineCount()) {
            blocks.remove(blocks.keySet().iterator().next());
        }
        int start = blockNumber * config.blockSizeBytes();
        int length = Math.min(config.blockSizeBytes(), memory.size() - start);
        byte[] block = memory.readBytes(start, length);
        blocks.put(blockNumber, block);
        return block;
    }

    private void recordAccess(AccessTiming timing) {
        accesses++;
        if (timing.isHit()) {
            hits++;
        } else {
            misses++;
        }
    }

    public Statistics getStatistics() {
        return new Statistics(accesses, hits, misses);
    }

    public List<CacheLine> getLines() {
        List<CacheLine> lines = new ArrayList<>();
        for (Map.Entry<Integer, byte[]> entry : blocks.entrySet()) {
            List<Integer> values = new ArrayList<>(entry.getValue().length);
            for (byte value : entry.getValue()) {
                values.add(Byte.toUnsignedInt(value));
            }
            lines.add(new CacheLine(entry.getKey(), entry.getKey() * config.blockSizeBytes(), values));
        }
        return List.copyOf(lines);
    }

    public void clear() {
        blocks.clear();
        accesses = 0;
        hits = 0;
        misses = 0;
    }
}
