package simulator.memory;

import simulator.model.Program;
import simulator.parser.InstructionParser;

/** A small M2 demonstration; the real engines will supply register operands and handle the CDB. */
public final class MemoryDemo {
    private MemoryDemo() {
    }

    public static void main(String[] args) {
        MemoryConfig config = new MemoryConfig(128, 16, 8, 2, 3, 2, 1);
        MemorySystem memory = new MemorySystem(config);
        memory.preload(0, MemoryValue.ofInt(7));
        Program program = new InstructionParser().parse("""
                LW R1, 0(R0)
                SW R2, 0(R0)
                LW R3, 0(R0)
                """, "memory-demo");

        // Issue all three in order. The younger load must not overtake the overlapping store.
        for (int i = 0; i < program.size(); i++) {
            if (!memory.issue(i, program.get(i))) {
                throw new IllegalStateException("Demo configuration needs more memory buffers");
            }
            memory.resolveAddress(i, 0); // R0 contains zero; the parser supplies each byte offset.
        }
        memory.resolveStoreValue(1, MemoryValue.ofInt(42));
        // In this example no branches precede the store, so it is safe to authorize it now.
        memory.authorizeStore(1);

        System.out.println("Initial memory[0] = 7; the store will replace it with 42.");
        System.out.println("Miss = 2 hit cycles + 3 penalty cycles; hit = 2 cycles.\n");
        while (memory.hasPendingRequests()) {
            for (MemorySystem.Completion completion : memory.tick()) {
                System.out.println("Cycle " + completion.cycle() + ": " + completion.instruction()
                        + " -> " + completion.value() + ", "
                        + (completion.timing().isHit() ? "HIT" : "MISS")
                        + " (" + completion.timing().cycles() + " cycles)");
                if (completion.instruction().isLoad()) {
                    // A real engine releases only after this load wins register write-back / CDB.
                    memory.releaseLoad(completion.sequence());
                }
            }
        }
        System.out.println("\nFinal memory[0] = "
                + MemoryValue.fromBytes(program.get(0).getOpcode(), memory.getMemoryBytes(0, 4)));
        System.out.println("Cache statistics: " + memory.getCacheStatistics());
    }
}
