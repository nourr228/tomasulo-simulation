import java.io.IOException;
import java.nio.file.Path;
import java.util.NoSuchElementException;
import java.util.Scanner;

import simulator.memory.MemoryConfig;
import simulator.memory.MemorySystem;
import simulator.model.Instruction;
import simulator.model.Program;
import simulator.parser.InstructionParser;

// The application's memory module keeps the sizes entered during setup.
MemorySystem memorySystem;

void main() {
    try (Scanner input = new Scanner(System.in)) {
        memorySystem = new MemorySystem(readMemoryConfig(input));
        MemoryConfig config = memorySystem.getConfig();
        IO.println("Total cache size: " + config.cacheSizeBytes() + " bytes");
        IO.println("Cache block size: " + config.blockSizeBytes() + " bytes");
        IO.println("Cache lines: " + config.cacheLineCount());
        IO.println("");
        printInstructions("instructions.txt");
    } catch (NoSuchElementException exception) {
        // Do not start the application with guessed settings when console input ends.
        IO.println("Input ended. Application setup cancelled.");
    }
}

// Collect cache settings before initializing the application's memory module.
MemoryConfig readMemoryConfig(Scanner input) {
    int cacheSizeBytes = readPositiveInt(input, "Enter total cache size in bytes: ");
    while (true) {
        int blockSizeBytes = readPositiveInt(input, "Enter cache block size in bytes: ");
        try {
            // Other module settings retain their current values. MemoryConfig validates that
            // blocks fit in memory/cache and that cache size is a whole number of blocks.
            return new MemoryConfig(128, cacheSizeBytes, blockSizeBytes, 2, 3, 2, 1);
        } catch (IllegalArgumentException exception) {
            IO.println(exception.getMessage() + ". Please enter another block size.");
        }
    }
}

// Reading whole lines lets the user retry text, decimals, zero, and overflowing integers.
int readPositiveInt(Scanner input, String prompt) {
    while (true) {
        System.out.print(prompt);
        System.out.flush();
        if (!input.hasNextLine()) {
            throw new NoSuchElementException("Cache configuration input ended");
        }
        try {
            int value = Integer.parseInt(input.nextLine().trim());
            if (value > 0) {
                return value;
            }
        } catch (NumberFormatException exception) {
            // Invalid text uses the same retry message as a non-positive number.
        }
        IO.println("Enter a whole number from 1 to " + Integer.MAX_VALUE + ".");
    }
}

// Reads the code file with the parser and prints every instruction in simple words.
void printInstructions(String fileName) {
    InstructionParser parser = new InstructionParser();
    try {
        Program program = parser.parseFile(Path.of(fileName));
        IO.println("Read " + program.size() + " instructions from " + fileName);
        IO.println("Labels: " + program.getLabels());
        IO.println("");

        for (Instruction in : program.getInstructions()) {
            IO.println("Instruction " + in.getIndex() + " (line " + in.getLineNumber() + "):  " + in);
            IO.println("   Opcode:       " + in.getOpcode());

            if (in.isLoad()) {
                IO.println("   Destination:  " + in.getDestination());
                IO.println("   Base:         " + in.getBaseRegister());
                IO.println("   Offset:       " + in.getOffset());
                IO.println("   Reads " + in.getOpcode().memoryBytes() + " bytes from memory");
            } else if (in.isStore()) {
                IO.println("   Value:        " + in.getStoreValueRegister());
                IO.println("   Base:         " + in.getBaseRegister());
                IO.println("   Offset:       " + in.getOffset());
                IO.println("   Writes " + in.getOpcode().memoryBytes() + " bytes to memory");
            } else if (in.isBranch()) {
                IO.println("   Source 1:     " + in.getSource1());
                if (in.getSource2() != null) {
                    IO.println("   Source 2:     " + in.getSource2());
                }
                String target = program.hasInstructionAt(in.getBranchTarget())
                        ? "instruction " + in.getBranchTarget()
                        : "end of program";
                IO.println("   Jumps to:     " + in.getBranchLabel() + " (" + target + ")");
            } else if (in.getOpcode().isIntegerArithmetic()) {
                IO.println("   Destination:  " + in.getDestination());
                IO.println("   Source:       " + in.getSource1());
                IO.println("   Immediate:    " + in.getImmediate());
            } else {
                IO.println("   Destination:  " + in.getDestination());
                IO.println("   Source 1:     " + in.getSource1());
                IO.println("   Source 2:     " + in.getSource2());
            }
            IO.println("");
        }

        for (String warning : program.getWarnings()) {
            IO.println("Warning: " + warning);
        }
    } catch (IllegalArgumentException e) {
        // The file has mistakes: show every one of them.
        IO.println("The file " + fileName + " has mistakes:");
        for (String error : parser.getErrors()) {
            IO.println("   " + error);
        }
    } catch (IOException e) {
        IO.println("Could not read " + fileName + ": " + e.getMessage());
    }
}
