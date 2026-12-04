import java.io.IOException;
import java.nio.file.Path;

import simulator.model.Instruction;
import simulator.model.Program;
import simulator.parser.InstructionParser;

void main() {
    printInstructions("instructions.txt");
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
