package simulator.pipeline;

import java.util.Random;

import simulator.memory.DataCache;
import simulator.memory.MemoryConfig;
import simulator.memory.MemorySystem;
import simulator.memory.MemoryValue;
import simulator.model.Opcode;
import simulator.model.Program;
import simulator.parser.InstructionParser;

/**
 * Runs the example loop from the project description on the regular pipeline and prints
 * the timing table, the register files, the cache and the memory.
 *
 * Run with: java -cp build simulator.pipeline.PipelineDemo
 */
public class PipelineDemo {

    public static void main(String[] args) {
        String code = """
                ADDI R1, R0, #0
                ADDI R2, R0, #32
                LOOP:
                L.D F0, 0(R1)
                MUL.D F2, F0, F4
                ADD.D F2, F2, F6
                S.D F2, 0(R1)
                ADDI R1, R1, #8
                BNE R1, R2, LOOP
                """;
        Program program = new InstructionParser().parse(code, "project-example");

        // Latencies: ADD/SUB = 2, MUL = 4, DIV = 10, ADDI/SUBI = 1
        PipelineConfig config = new PipelineConfig(2, 4, 10, 1);

        // Memory 256 bytes, cache 32 bytes, block 8 bytes, hit 1 cycle, miss penalty 3 cycles,
        // 1 load buffer and 1 store buffer (the pipeline uses one at a time).
        MemoryConfig memoryConfig = new MemoryConfig(256, 32, 8, 1, 3, 1, 1);
        MemorySystem memory = new MemorySystem(memoryConfig);
        fillMemoryWithRandomValues(memory, memoryConfig.memorySizeBytes());

        RegisterFile registers = new RegisterFile();
        registers.setFloat(4, 2.0);
        registers.setFloat(6, 1.5);

        RegularPipeline pipeline = new RegularPipeline(program, config, registers, memory);
        pipeline.run(1000);

        System.out.println("=== Timing table ===");
        System.out.println(pipeline.getTimingTableText());
        System.out.println("Total cycles: " + pipeline.getCycle());
        System.out.println("Completed instructions: " + pipeline.getCompletedCount());
        System.out.println("Branch mispredictions: " + pipeline.getMispredictions());
        System.out.println("Final prediction bits: " + pipeline.getPredictionBits());
        System.out.println();

        printRegisters(registers);
        printCache(memory);
        printMemory(memory, 0, 48);
    }

    /** Fills memory with random doubles from 1 to 10 (one value every 8 bytes). The cache stays empty. */
    public static void fillMemoryWithRandomValues(MemorySystem memory, int sizeBytes) {
        Random random = new Random(7);   // fixed seed so every run gives the same values
        for (int address = 0; address + 8 <= sizeBytes; address += 8) {
            int value = 1 + random.nextInt(10);
            memory.preload(address, MemoryValue.ofDouble(value));
        }
    }

    /** Prints only the registers that are not zero. */
    static void printRegisters(RegisterFile registers) {
        System.out.println("=== Integer registers (non-zero) ===");
        for (int i = 0; i < 32; i++) {
            if (registers.getInt(i) != 0) {
                System.out.println("R" + i + " = " + registers.getInt(i));
            }
        }
        System.out.println("=== Floating-point registers (non-zero) ===");
        for (int i = 0; i < 32; i++) {
            if (registers.getFloat(i) != 0) {
                System.out.println("F" + i + " = " + registers.getFloat(i));
            }
        }
        System.out.println();
    }

    static void printCache(MemorySystem memory) {
        System.out.println("=== Cache (least recently used first) ===");
        for (DataCache.CacheLine line : memory.getCacheLines()) {
            System.out.println("Block " + line.blockNumber() + " (address " + line.startAddress() + "): " + line.bytes());
        }
        System.out.println("Statistics: " + memory.getCacheStatistics());
        System.out.println();
    }

    /** Prints memory as doubles, 8 bytes at a time. */
    static void printMemory(MemorySystem memory, int from, int to) {
        System.out.println("=== Memory (as doubles) ===");
        for (int address = from; address < to; address += 8) {
            byte[] bytes = memory.getMemoryBytes(address, 8);
            MemoryValue value = MemoryValue.fromBytes(Opcode.L_D, bytes);
            System.out.println("Address " + address + ": " + value.asDouble());
        }
    }
}
