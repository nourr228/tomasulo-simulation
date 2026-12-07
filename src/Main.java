import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;

import simulator.memory.DataCache;
import simulator.memory.MemoryConfig;
import simulator.memory.MemorySystem;
import simulator.memory.MemoryValue;
import simulator.model.Instruction;
import simulator.model.Program;
import simulator.model.Register;
import simulator.parser.InstructionParser;
import simulator.pipeline.PipelineConfig;
import simulator.pipeline.RegisterFile;
import simulator.pipeline.RegularPipeline;

/**
 * Runs the code in instructions.txt on the regular pipeline (M5) and prints the timing table,
 * the register files, the cache and the memory.
 *
 * Starting register values can be written in registers.txt (optional), one per line:
 *     R3 = 396
 *     F4 = 2.5
 *
 * Change the settings below to try other latencies and cache sizes.
 */
public class Main {

    // ---------- Settings (entered by the user later through the GUI) ----------
    static final String CODE_FILE = "instructions.txt";
    static final String REGISTERS_FILE = "registers.txt";

    // Execution latencies (EX cycles)
    static final int ADD_SUB_LATENCY = 2;     // ADD.D, SUB.D
    static final int MUL_LATENCY = 4;         // MUL.D and integer DMUL / MUL
    static final int DIV_LATENCY = 10;        // DIV.D and integer DDIV / DIV
    static final int INTEGER_LATENCY = 1;     // all other integer instructions (ADDI, DADD, AND, ...)

    // Memory and cache (sizes in bytes)
    static final int MEMORY_SIZE = 1024;
    static final int CACHE_SIZE = 64;
    static final int BLOCK_SIZE = 8;
    static final int HIT_LATENCY = 1;
    static final int MISS_PENALTY = 3;

    static final int MAX_CYCLES = 10000;      // stops an infinite loop

    public static void main(String[] args) {
        // 1) Read and parse the code
        InstructionParser parser = new InstructionParser();
        Program program;
        try {
            program = parser.parseFile(Path.of(CODE_FILE));
        } catch (IllegalArgumentException e) {
            System.out.println("The file " + CODE_FILE + " has mistakes:");
            for (String error : parser.getErrors()) {
                System.out.println("   " + error);
            }
            return;
        } catch (IOException e) {
            System.out.println("Could not read " + CODE_FILE + ": " + e.getMessage());
            return;
        }
        System.out.println("=== Code (" + program.size() + " instructions) ===");
        System.out.println(program);

        // 2) Registers: all 0, then the values from registers.txt (if the file exists)
        RegisterFile registers = new RegisterFile();
        if (!loadRegisters(registers)) {
            return;
        }

        // 3) Memory filled with random values 1-10; the cache starts empty
        MemoryConfig memoryConfig = new MemoryConfig(MEMORY_SIZE, CACHE_SIZE, BLOCK_SIZE,
                HIT_LATENCY, MISS_PENALTY, 1, 1);
        MemorySystem memory = new MemorySystem(memoryConfig);
        fillMemoryWithRandomValues(memory, onlyIntegerLoads(program));

        // 4) Run the pipeline
        PipelineConfig config = new PipelineConfig(ADD_SUB_LATENCY, MUL_LATENCY, DIV_LATENCY, INTEGER_LATENCY);
        RegularPipeline pipeline = new RegularPipeline(program, config, registers, memory);
        try {
            pipeline.run(MAX_CYCLES);
        } catch (RuntimeException e) {
            // e.g. an infinite loop or an address outside memory: still show what happened so far
            System.out.println("Simulation stopped: " + e.getMessage());
            System.out.println();
        }

        // 5) Results
        System.out.println("=== Timing table ===");
        System.out.println(pipeline.getTimingTableText());
        System.out.println("Total cycles: " + pipeline.getCycle());
        System.out.println("Completed instructions: " + pipeline.getCompletedCount());
        System.out.println("Branch mispredictions: " + pipeline.getMispredictions());
        System.out.println("Final prediction bits: " + pipeline.getPredictionBits());
        System.out.println();
        printRegisters(registers);
        printCache(memory);
        printMemory(memory, 0, 64);
    }

    /** Reads lines like "R3 = 396" or "F4 = 2.5" from registers.txt. Returns false if the file has a mistake. */
    static boolean loadRegisters(RegisterFile registers) {
        Path path = Path.of(REGISTERS_FILE);
        if (!Files.exists(path)) {
            return true;   // the file is optional
        }
        try {
            List<String> lines = Files.readAllLines(path);
            for (int i = 0; i < lines.size(); i++) {
                String line = lines.get(i);
                int comment = line.indexOf('#');
                if (comment >= 0) {
                    line = line.substring(0, comment);   // remove comments
                }
                line = line.trim();
                if (line.isEmpty()) {
                    continue;
                }
                String[] parts = line.split("=");
                if (parts.length != 2) {
                    throw new IllegalArgumentException("expected something like R3 = 396");
                }
                Register register = Register.parse(parts[0].trim());
                String value = parts[1].trim();
                if (register.isInteger()) {
                    registers.setInt(register.number(), Long.parseLong(value));
                } else {
                    registers.setFloat(register.number(), Double.parseDouble(value));
                }
            }
            return true;
        } catch (IOException e) {
            System.out.println("Could not read " + REGISTERS_FILE + ": " + e.getMessage());
        } catch (IllegalArgumentException e) {   // also catches NumberFormatException
            System.out.println("The file " + REGISTERS_FILE + " has a mistake: " + e.getMessage());
        }
        return false;
    }

    /** True if the code has loads and all of them are integer loads (LW / LD). */
    static boolean onlyIntegerLoads(Program program) {
        boolean hasLoad = false;
        for (Instruction in : program.getInstructions()) {
            if (in.isLoad()) {
                hasLoad = true;
                if (in.getOpcode().dataRegisterType() == Register.Type.FLOATING) {
                    return false;
                }
            }
        }
        return hasLoad;
    }

    /**
     * Puts a random value from 1 to 10 at every 8-byte address.
     * The values are integers if the code only uses LW / LD, otherwise doubles (for L.D).
     */
    static void fillMemoryWithRandomValues(MemorySystem memory, boolean integers) {
        Random random = new Random();
        for (int address = 0; address + 8 <= MEMORY_SIZE; address += 8) {
            int value = 1 + random.nextInt(10);
            if (integers) {
                memory.preload(address, MemoryValue.ofLong(value));
            } else {
                memory.preload(address, MemoryValue.ofDouble(value));
            }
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

    /** Prints the blocks in the cache, as bytes (least recently used first). */
    static void printCache(MemorySystem memory) {
        System.out.println("=== Cache (" + CACHE_SIZE / BLOCK_SIZE + " lines of " + BLOCK_SIZE + " bytes) ===");
        for (DataCache.CacheLine line : memory.getCacheLines()) {
            System.out.println("Block " + line.blockNumber() + " (address " + line.startAddress() + "): "
                    + line.bytes());
        }
        DataCache.Statistics stats = memory.getCacheStatistics();
        System.out.println("Hits: " + stats.blockHits() + ", misses: " + stats.blockMisses());
        System.out.println();
    }

    /** Prints memory bytes, 8 per row. */
    static void printMemory(MemorySystem memory, int from, int to) {
        System.out.println("=== Memory (bytes " + from + " to " + (to - 1) + ") ===");
        for (int address = from; address < to; address += 8) {
            byte[] bytes = memory.getMemoryBytes(address, 8);
            StringBuilder row = new StringBuilder();
            for (byte b : bytes) {
                row.append(String.format("%4d", Byte.toUnsignedInt(b)));
            }
            System.out.println(String.format("Address %4d:", address) + row);
        }
    }
}
