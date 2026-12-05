package simulator.memory;

/** User-selected sizes and latencies for the data-memory module. All sizes are in bytes. */
public record MemoryConfig(int memorySizeBytes, int cacheSizeBytes, int blockSizeBytes,
                           int hitLatency, int missPenalty,
                           int loadBufferCount, int storeBufferCount) {
    public MemoryConfig {
        if (memorySizeBytes <= 0) {
            throw new IllegalArgumentException("Memory size must be positive");
        }
        if (blockSizeBytes <= 0 || blockSizeBytes > memorySizeBytes) {
            throw new IllegalArgumentException("Block size must be positive and fit in memory");
        }
        if (cacheSizeBytes < blockSizeBytes || cacheSizeBytes % blockSizeBytes != 0) {
            throw new IllegalArgumentException("Cache size must be a positive multiple of block size");
        }
        if (hitLatency < 1 || missPenalty < 0) {
            throw new IllegalArgumentException("Hit latency must be >= 1 and miss penalty must be >= 0");
        }
        if (loadBufferCount < 1 || storeBufferCount < 1) {
            throw new IllegalArgumentException("There must be at least one load and one store buffer");
        }
    }

    public int cacheLineCount() {
        return cacheSizeBytes / blockSizeBytes;
    }
}
