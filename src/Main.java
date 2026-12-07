import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Scanner;
import java.util.Set;

import simulator.memory.DataCache;
import simulator.memory.MemoryConfig;
import simulator.memory.MemorySystem;
import simulator.memory.MemoryValue;
import simulator.model.Instruction;
import simulator.model.Opcode;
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
 * When it starts, it asks in the terminal for the latency of every instruction in the code
 * (and, if the code uses memory, for the total cache size, the cache block size, the cache hit
 * latency and the miss penalty). There are no default latencies: every value comes from what
 * the user types.
 */
public class Main {

    // ---------- Settings (entered by the user later through the GUI) ----------
    static final String CODE_FILE = "instructions.txt";
    static final String REGISTERS_FILE = "registers.txt";

    // Memory and cache (sizes in bytes)
    static final int MEMORY_SIZE = 1024;
    // Cache sizes used only when the code has no loads or stores (the cache is never accessed then).
    // Otherwise the user enters the total cache size and the block size.
    static final int UNUSED_CACHE_SIZE = 64;
    static final int UNUSED_BLOCK_SIZE = 8;

    static final int MAX_CYCLES = 10000;      // stops an infinite loop

    // Branch prediction. PREDICT_NOT_TAKEN: every branch is predicted not taken (static).
    // TWO_BIT_DYNAMIC: 2-bit predictor starting at 11 (the project clarifications).
    // Either way, the branch outcome is known at the end of ID.
    static final RegularPipeline.BranchPrediction BRANCH_PREDICTION = RegularPipeline.BranchPrediction.TWO_BIT_DYNAMIC;

    public static void main(String[] args) {
        // 1) Read and parse the code. Another code file can be given on the command line:
        //        java -cp build Main parser-test.txt
        String codeFile = args.length > 0 ? args[0] : CODE_FILE;
        InstructionParser parser = new InstructionParser();
        Program program;
        try {
            program = parser.parseFile(Path.of(codeFile));
        } catch (IllegalArgumentException e) {
            System.out.println("The file " + codeFile + " has mistakes:");
            for (String error : parser.getErrors()) {
                System.out.println("   " + error);
            }
            return;
        } catch (IOException e) {
            System.out.println("Could not read " + codeFile + ": " + e.getMessage());
            return;
        }

        // 2) Ask the user for the latency of each instruction in the code, one question per
        //    instruction, in the order they appear in the file. Every value must be typed.
        Map<Opcode, Set<String>> used = instructionsUsed(program);
        Scanner input = new Scanner(System.in);
        System.out.println("=== Latencies (EX cycles) for the instructions in " + codeFile + " ===");
        PipelineConfig config = PipelineConfig.userEntered();
        StringBuilder summary = new StringBuilder("Using:");
        boolean usesMemory = false;
        for (Map.Entry<Opcode, Set<String>> entry : used.entrySet()) {
            Opcode op = entry.getKey();
            String name = String.join(" / ", entry.getValue());   // e.g. "DADDI" or "ADDI / DADDI"
            int value = askNumber(input, name, 1);
            config.setLatency(op, value);
            summary.append(' ').append(name).append('=').append(value).append(',');
            usesMemory = usesMemory || op.isLoad() || op.isStore();
        }
        // The cache only matters if the code reads or writes memory. Without loads and stores
        // the cache is never used, so its latencies are not asked (and never affect the result).
        int cacheSize = UNUSED_CACHE_SIZE;
        int blockSize = UNUSED_BLOCK_SIZE;
        int hitLatency = 1;
        int missPenalty = 0;
        if (usesMemory) {
            System.out.println("=== Cache ===");
            cacheSize = askNumber(input, "Total cache size (bytes)", 1);
            blockSize = askBlockSize(input, cacheSize);
            hitLatency = askNumber(input, "Cache hit latency", 1);
            missPenalty = askNumber(input, "Cache miss penalty", 0);
            summary.append(" cache size=").append(cacheSize).append(" bytes, block size=").append(blockSize)
                    .append(" bytes (").append(cacheSize / blockSize).append(" lines), cache hit=")
                    .append(hitLatency).append(", miss penalty=").append(missPenalty);
        }
        System.out.println();
        System.out.println(summary.toString().replaceAll(",$", ""));
        System.out.println();

        System.out.println("=== Code (" + program.size() + " instructions) ===");
        System.out.println(program);
        printParserReport(program);

        // 2) Registers: all 0, then the values from registers.txt (if the file exists)
        RegisterFile registers = new RegisterFile();
        if (!loadRegisters(registers)) {
            return;
        }

        // 3) Memory filled with random values 1-10; the cache starts empty
        MemoryConfig memoryConfig = new MemoryConfig(MEMORY_SIZE, cacheSize, blockSize,
                hitLatency, missPenalty, 1, 1);
        MemorySystem memory = new MemorySystem(memoryConfig);
        fillMemoryWithRandomValues(memory, onlyIntegerLoads(program));

        // 4) Run the pipeline
        RegularPipeline pipeline = new RegularPipeline(program, config, registers, memory, BRANCH_PREDICTION);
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
        System.out.println("Branch prediction: " + (BRANCH_PREDICTION == RegularPipeline.BranchPrediction.PREDICT_NOT_TAKEN
                ? "always not taken (static)" : "2-bit dynamic, starting at 11"));
        System.out.println("Branch mispredictions: " + pipeline.getMispredictions());
        if (BRANCH_PREDICTION == RegularPipeline.BranchPrediction.TWO_BIT_DYNAMIC) {
            System.out.println("Final prediction bits: " + pipeline.getPredictionBits());
        }
        System.out.println();
        printRegisters(registers);
        printCache(memory);
        printMemory(memory, 0, 64);
    }

    /**
     * The instructions (opcodes) the code uses, in the order they first appear in the file,
     * each with the name(s) it was written with (DADDI and ADDI are the same instruction).
     */
    static Map<Opcode, Set<String>> instructionsUsed(Program program) {
        Map<Opcode, Set<String>> used = new LinkedHashMap<>();
        for (Instruction in : program.getInstructions()) {
            used.computeIfAbsent(in.getOpcode(), op -> new LinkedHashSet<>()).add(in.getMnemonic());
        }
        return used;
    }

    /**
     * Asks for one whole number in the terminal and keeps asking until a valid one is typed
     * (there is no default: an empty answer, text, or a number below the minimum is refused).
     * Stops the program if the input ends before a value is given.
     */
    static int askNumber(Scanner input, String label, int minimum) {
        while (true) {
            System.out.print(String.format("  %-26s: ", label));
            if (!input.hasNextLine()) {
                System.out.println();
                System.out.println("No value was entered for " + label + ". Stopping.");
                System.exit(1);
            }
            String answer = input.nextLine().trim();
            try {
                int value = Integer.parseInt(answer);
                if (value >= minimum) {
                    return value;
                }
            } catch (NumberFormatException e) {
                // fall through to the message below
            }
            System.out.println("    Please enter a whole number of at least " + minimum + ".");
        }
    }

    /**
     * Asks for the cache block size and asks again until it fits the cache and the memory
     * (MemoryConfig checks that the cache size is a whole number of blocks).
     */
    static int askBlockSize(Scanner input, int cacheSize) {
        while (true) {
            int blockSize = askNumber(input, "Cache block size (bytes)", 1);
            try {
                new MemoryConfig(MEMORY_SIZE, cacheSize, blockSize, 1, 0, 1, 1);   // only to validate the sizes
                return blockSize;
            } catch (IllegalArgumentException e) {
                System.out.println("    " + e.getMessage() + ". Please enter another block size.");
            }
        }
    }

    /**
     * Prints what the parser (M3) understood about every instruction: its type, the unit that
     * executes it, its registers, its immediate/offset, its memory size and its branch target.
     */
    static void printParserReport(Program program) {
        System.out.println("=== Parser report (how each instruction was understood) ===");
        String format = "%-3s %-5s %-24s %-7s %-18s %-8s %-5s %-10s %-10s %-11s %s%n";
        System.out.printf(format, "#", "Line", "Instruction", "Opcode", "Type", "Unit", "Dest",
                "Sources", "Imm/Offset", "Memory", "Branch to");
        int fp = 0, integer = 0, loads = 0, stores = 0, branches = 0;
        for (Instruction in : program.getInstructions()) {
            Opcode op = in.getOpcode();
            String type;
            if (op.isFpArithmetic()) {
                type = "FP arithmetic";
                fp++;
            } else if (op.isIntegerArithmetic()) {
                type = op.isIntegerImmediate() ? "Integer (constant)" : "Integer (regs)";
                integer++;
            } else if (op.isLoad()) {
                type = "Load";
                loads++;
            } else if (op.isStore()) {
                type = "Store";
                stores++;
            } else {
                type = "Branch";
                branches++;
            }

            String immOrOffset = "-";
            if (op.isIntegerImmediate()) {
                immOrOffset = "#" + in.getImmediate();
            } else if (op.isMemory()) {
                immOrOffset = "offset " + in.getOffset();
            }
            String memory = "-";
            if (op.isMemory()) {
                memory = op.memoryBytes() + " bytes " + (op.dataRegisterType() == Register.Type.FLOATING ? "F" : "R");
            }
            String target = "-";
            if (in.isBranch()) {
                target = in.getBranchLabel() + " (#" + in.getBranchTarget() + ")";
            }
            String dest = in.getDestination() == null ? "-" : in.getDestination().toString();
            String sources = in.getSourceRegisters().isEmpty() ? "-"
                    : in.getSourceRegisters().toString().replace(" ", "");

            System.out.printf(format, in.getIndex(), in.getLineNumber(), in, op, type, unitOf(op), dest,
                    sources, immOrOffset, memory, target);
        }
        System.out.println();
        System.out.println("Totals: " + fp + " FP arithmetic, " + integer + " integer arithmetic, "
                + loads + " loads, " + stores + " stores, " + branches + " branches");
        System.out.println("Labels: " + (program.getLabels().isEmpty() ? "none" : program.getLabels()));
        for (String warning : program.getWarnings()) {
            System.out.println("Warning: " + warning);
        }
        System.out.println();
    }

    /** The functional unit / reservation station type of an instruction (lecture slide 81). */
    static String unitOf(Opcode op) {
        if (op == Opcode.ADD_D || op == Opcode.SUB_D || op == Opcode.ADD_S || op == Opcode.SUB_S) {
            return "FP ADD";
        }
        if (op == Opcode.MUL_D || op == Opcode.MUL_S || op == Opcode.DMUL) {
            return "MUL";
        }
        if (op == Opcode.DIV_D || op == Opcode.DIV_S || op == Opcode.DDIV) {
            return "DIV";
        }
        if (op.isLoad()) {
            return "LOAD";
        }
        if (op.isStore()) {
            return "STORE";
        }
        return "INT";   // other integer instructions and branches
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
        MemoryConfig config = memory.getConfig();
        System.out.println("=== Cache (" + config.cacheSizeBytes() + " bytes: " + config.cacheLineCount()
                + " lines of " + config.blockSizeBytes() + " bytes) ===");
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
