package simulator.parser;

import java.util.List;

import simulator.model.Instruction;
import simulator.model.Opcode;
import simulator.model.Program;
import simulator.model.Register;

/**
 * Checks for Module 3 (parser and shared models); run with simulator.parser.ParserModuleTest.
 * The cases follow the project description, the clarifications, and the instruction tables
 * in Lectures 1-2-3 (Figures A.23, A.24, A.25 and the FP operations).
 */
public final class ParserModuleTest {
    private static int checks;

    public static void main(String[] args) {
        projectExample();
        loadsAndStores();
        integerOperations();
        floatingPointOperations();
        branchesAndLabels();
        lectureExamples();
        formatting();
        comments();
        immediatesAndOffsets();
        registers();
        writtenNamesAreKept();
        errorsAreReported();
        System.out.println("PASS Module 3: " + checks + " checks");
    }

    // ---------------------------------------------------------------------------------------

    private static void projectExample() {
        Program p = parse("""
                ADDI R1, R0, #0
                ADDI R2, R0, #32
                LOOP:
                L.D F0, 0(R1)
                MUL.D F2, F0, F4
                ADD.D F2, F2, F6
                S.D F2, 0(R1)
                ADDI R1, R1, #8
                BNE R1, R2, LOOP
                """);
        equal(8, p.size());
        equal(2, p.getLabelIndex("LOOP"));
        equal(2, p.get(7).getBranchTarget());
        equal(Opcode.L_D, p.get(2).getOpcode());
        equal(Register.floating(0), p.get(2).getDestination());
        equal(Register.integer(1), p.get(2).getBaseRegister());
        equal(Register.floating(2), p.get(5).getStoreValueRegister());
        equal(32L, p.get(1).getImmediate());
        equal(List.of(Register.floating(0), Register.floating(4)), p.get(3).getSourceRegisters());
        equal(9, p.get(7).getLineNumber());
    }

    /** Figure A.23: double word (LD/SD), word (LW/SW), single (L.S/S.S) and double (L.D/S.D). */
    private static void loadsAndStores() {
        Instruction ld = one("LD R1,30(R2)");
        equal(Opcode.LD, ld.getOpcode());
        equal(8, ld.getOpcode().memoryBytes());
        equal(Register.Type.INTEGER, ld.getOpcode().dataRegisterType());
        equal(30, ld.getOffset());

        equal(1000, one("LD R1,1000(R0)").getOffset());
        equal(4, one("LW R1,60(R2)").getOpcode().memoryBytes());
        equal(4, one("L.S F0,50(R3)").getOpcode().memoryBytes());

        Instruction lDouble = one("L.D F0,50(R2)");
        equal(8, lDouble.getOpcode().memoryBytes());
        equal(Register.Type.FLOATING, lDouble.getOpcode().dataRegisterType());

        Instruction sd = one("SD R3,500(R4)");
        equal(8, sd.getOpcode().memoryBytes());
        equal(null, sd.getDestination());
        equal(Register.integer(3), sd.getStoreValueRegister());
        equal(Register.integer(4), sd.getBaseRegister());

        equal(4, one("SW R3,500(R4)").getOpcode().memoryBytes());
        equal(4, one("S.S F0,40(R3)").getOpcode().memoryBytes());
        equal(8, one("S.D F0,40(R3)").getOpcode().memoryBytes());

        // LD/SD need R registers, L.D/S.D need F registers.
        fails("LD F0, 0(R1)", "did you mean L.D?");
        fails("L.D R1, 0(R2)", "did you mean LD?");
        fails("SD F0, 0(R1)", "did you mean S.D?");
        fails("S.D R1, 0(R2)", "did you mean SD?");
        fails("SW F0, 0(R1)", "did you mean S.S?");
        fails("L.S R1, 0(R2)", "did you mean LW?");
    }

    /** Figure A.24, plus ADDI/SUBI from the project description. */
    private static void integerOperations() {
        String[] immediates = {"ADDI", "SUBI", "DADDI", "DADDIU", "ANDI", "ORI", "XORI", "SLTI", "SLTIU",
                "DSLL", "DSRL", "DSRA"};
        for (String name : immediates) {
            Instruction in = one(name + " R1, R2, #3");
            check(in.getOpcode().isIntegerArithmetic(), name + " is integer arithmetic");
            equal(3L, in.getImmediate());
            equal(Register.integer(1), in.getDestination());
            equal(List.of(Register.integer(2)), in.getSourceRegisters());
        }
        String[] registers = {"DADD", "DADDU", "DSUB", "DSUBU", "DMUL", "DMULU", "DDIV", "DDIVU",
                "AND", "OR", "XOR", "NOR", "SLT", "SLTU", "DSLLV", "DSRLV", "DSRAV"};
        for (String name : registers) {
            Instruction in = one(name + " R1, R2, R3");
            check(in.getOpcode().isIntegerArithmetic(), name + " is integer arithmetic");
            equal(List.of(Register.integer(2), Register.integer(3)), in.getSourceRegisters());
        }
        equal(Opcode.ADDI, one("DADDIU R1, R2, #3").getOpcode());
        equal(Opcode.DADD, one("DADDU R1, R2, R3").getOpcode());
        equal(Opcode.DADD, one("ADD R1, R2, R3").getOpcode());

        Instruction lui = one("LUI R1, #42");
        equal(Opcode.LUI, lui.getOpcode());
        equal(42L, lui.getImmediate());
        equal(List.of(), lui.getSourceRegisters());

        one("DSLL R1, R2, #63");
        fails("DSLL R1, R2, #64", "shift amount must be between 0 and 63");
        fails("ADDI F1, F1, #8", "expected an integer register");
        fails("DADD F1, F2, F3", "expected an integer register");
        fails("LUI R1, R2", "expected an immediate value");
        fails("ADDI R1, R1, R2", "expected an immediate value");
    }

    private static void floatingPointOperations() {
        for (String name : new String[] {"ADD.D", "SUB.D", "MUL.D", "DIV.D", "ADD.S", "SUB.S", "MUL.S", "DIV.S"}) {
            Instruction in = one(name + " F2, F0, F6");
            check(in.getOpcode().isFpArithmetic(), name + " is FP arithmetic");
            equal(Register.floating(2), in.getDestination());
            equal(List.of(Register.floating(0), Register.floating(6)), in.getSourceRegisters());
        }
        // ADD/SUB/MUL/DIV written with F registers mean the .D instruction.
        equal(Opcode.ADD_D, one("ADD F1, F2, F3").getOpcode());
        equal(Opcode.SUB_D, one("SUB F1, F2, F3").getOpcode());
        equal(Opcode.MUL_D, one("MUL F1, F2, F3").getOpcode());
        equal(Opcode.DIV_D, one("DIV F1, F2, F3").getOpcode());

        fails("ADD.D F1, R1, F2", "expected a floating-point register");
        fails("MUL.D F2, F0", "too few operands for MUL.D");
        fails("ADD.PS F2, F0, F6", "unsupported instruction 'ADD.PS'");
    }

    /** Figure A.25 branches and the label rules. */
    private static void branchesAndLabels() {
        Program p = parse("L: BEQZ R4, L\nBNEZ R4, L\nBEQ R3, R4, L\nBNE R3, R4, L");
        for (Instruction in : p.getInstructions()) {
            check(in.isBranch(), in + " is a branch");
            equal(0, in.getBranchTarget());
        }
        equal(List.of(Register.integer(4)), p.get(0).getSourceRegisters());

        // Labels on their own line, in front of an instruction, without a space, and in any case.
        equal(0, parse("loop:ADDI R1, R1, #1\nBNE R1, R2, LOOP").get(1).getBranchTarget());
        // Two labels on one instruction.
        Program two = parse("A: B: ADDI R1, R1, #1\nBNE R1, R2, A\nBNE R1, R2, B");
        equal(0, two.get(1).getBranchTarget());
        equal(0, two.get(2).getBranchTarget());
        // Forward label, and a label after the last instruction (jump to the end).
        equal(2, parse("BEQ R1, R2, SKIP\nADDI R1, R1, #1\nSKIP: ADDI R2, R2, #1").get(0).getBranchTarget());
        Program exit = parse("BEQZ R1, END\nADDI R1, R1, #1\nEND:");
        equal(exit.size(), exit.get(0).getBranchTarget());
        // A label line with a comment.
        equal(0, parse("LOOP: ; start\nADDI R1, R1, #1\nBNE R1, R2, LOOP").get(1).getBranchTarget());

        fails("L: ADDI R1, R1, #1\nl: ADDI R1, R1, #1", "duplicate label 'l'");
        fails("BNE R1, R2, NOWHERE", "branch to undefined label 'NOWHERE'");
        fails("LOOP L.D F0, 0(R1)", "add a colon: LOOP:");
        fails("BNE R1, R2, -3", "expected a label name");
        fails("L: BNE F1, F2, L", "expected an integer register");
    }

    /** The code examples on the lecture slides. */
    private static void lectureExamples() {
        equal(5, parse("DADD R1,R2,R3\nDSUB R4,R1,R5\nAND R6,R1,R7\nOR R8,R1,R9\nXOR R10,R1,R11").size());
        equal(4, parse("LD R1,0(R2)\nDSUB R4,R1,R5\nAND R6,R1,R7\nOR R8,R1,R9").size());
        equal(4, parse("L.D F4,0(R2)\nMUL.D F0,F4,F6\nADD.D F2,F0,F8\nS.D F2,0(R2)").size());
        // Slides 22-23 style: immediates without #, negative immediates, "#" comments.
        Program p = parse("""
                bne R1, R2, ELSE   # branch if !(i == j)
                addi R1, R1, 1     # i++
                ELSE: addi R2, R2, -1 # j--
                NEXT: add R2, R2, R1  # j += i
                """);
        equal(4, p.size());
        equal(2, p.get(0).getBranchTarget());
        equal(-1L, p.get(2).getImmediate());
    }

    private static void formatting() {
        Program p = parse("l.d\tf0 ,\t0( r1 )\n  add.d   f2 ,f0,  f4");
        equal(Opcode.L_D, p.get(0).getOpcode());
        equal(Register.integer(1), p.get(0).getBaseRegister());
        equal(Opcode.ADD_D, p.get(1).getOpcode());
        equal("L.D F0, 8(R1)", one("L.D F0, 8 ( R1 )").toString());
        equal("ADD.D F2, F0, F4", one("ADD.D F2 F0 F4").toString());
        equal(2, parse("ADDI R1, R0, #0\r\nADDI R2, R0, #1\r\n").size());
        equal(1, parse("\uFEFFADDI R1, R0, #0").size());   // a file saved with a BOM

        fails("ADDI R1,R1,#8,", "empty operand");
        fails("ADD.D F2,,F4", "empty operand");
        fails("ADDI R1, R1, #8, #9", "too many operands for ADDI");
    }

    private static void comments() {
        equal(8L, one("ADDI R1, R1, #8 ; add 8").getImmediate());
        equal(8L, one("ADDI R1, R1, #8 // add 8").getImmediate());
        equal(8L, one("ADDI R1, R1, #8 # add 8").getImmediate());
        equal(8L, one("ADDI R1, R1, #8 #8 times").getImmediate());   // "#8 times" is a comment
        equal(8L, one("ADDI R1, R1, #8 #").getImmediate());
        equal(8L, one("ADDI R1 R1 #8").getImmediate());              // operands separated by spaces
        equal(1, parse("# a whole-line comment\nADDI R1, R1, #8").size());
        fails("ADDI R1, R1, #abc", "expected an immediate value like #8 but found '#abc'");
    }

    private static void immediatesAndOffsets() {
        equal(32767L, one("ADDI R1, R1, #32767").getImmediate());
        equal(-32768L, one("ADDI R1, R1, #-32768").getImmediate());
        equal(16L, one("ADDI R1, R1, #0x10").getImmediate());
        equal(8L, one("ADDI R1, R1, #+8").getImmediate());
        equal(8L, one("ADDI R1, R1, # 8").getImmediate());          // space after #
        equal(8L, one("ADDI R1, R1, 8").getImmediate());            // # is optional
        fails("ADDI R1, R1, #32768", "out of range");
        fails("ADDI R1, R1, #-32769", "out of range");
        fails("ADDI R1, R1, #99999999999999999999", "too large");
        fails("ADDI R1, R1, #", "expected an immediate value");

        equal(-8, one("L.D F0, -8(R1)").getOffset());
        equal(0, one("L.D F0, (R1)").getOffset());
        equal(8, one("L.D F0, #8(R1)").getOffset());
        fails("L.D F0, 40000(R1)", "out of range");
        fails("L.D F0, 8(R1", "expected a memory operand");
        fails("L.D F0, 8", "expected a memory operand");
        fails("L.D F0, 8()", "missing base register");
        fails("L.D F0, 8(F1)", "expected an integer register");
    }

    private static void registers() {
        equal(Register.floating(31), one("ADD.D F31, F31, F31").getDestination());
        equal(Register.integer(31), one("DADD R31, R31, R31").getDestination());
        equal(Register.integer(1), one("DADD R01, R1, R1").getDestination());
        fails("DADD R32, R1, R1", "'R32' does not exist");
        fails("ADD.D F32, F1, F1", "'F32' does not exist");
        fails("DADD R-1, R1, R1", "expected an integer register");
        fails("add $s0, $s1, $s2", "expected an integer register");

        Program r0 = parse("ADDI R0, R0, #1");
        equal(1, r0.getWarnings().size());
        check(r0.getWarnings().get(0).contains("writes R0"), "warning about writing R0");
    }

    /** The name the user wrote is kept for display; the opcode says what the instruction does. */
    private static void writtenNamesAreKept() {
        Instruction daddiu = one("daddiu R1, R2, #3");
        equal(Opcode.ADDI, daddiu.getOpcode());
        equal("DADDIU", daddiu.getMnemonic());
        equal("DADDIU R1, R2, #3", daddiu.toString());

        equal("DADD R1, R2, R3", one("DADD R1, R2, R3").toString());
        equal("ADD R1, R2, R3", one("ADD R1, R2, R3").toString());
        equal("ADD F1, F2, F3", one("ADD F1, F2, F3").toString());
        equal("DMULU R1, R2, R3", one("DMULU R1, R2, R3").toString());

        // The written name survives branch-target resolution.
        Instruction branch = parse("L: bne R1, R2, L").get(0);
        equal("BNE R1, R2, L", branch.toString());

        // A name that means a different instruction is rejected.
        Instruction addi = one("ADDI R1, R2, #3");
        rejects(() -> addi.withWrittenMnemonic("SUBI"));
    }

    private static void errorsAreReported() {
        InstructionParser parser = new InstructionParser();
        try {
            parser.parse("FOO R1\nADD.D F1,F2\nL.D R1,0(R2)\nBNE R1,R2,X", "many-errors");
            throw new AssertionError("expected the parse to fail");
        } catch (IllegalArgumentException e) {
            List<String> errors = parser.getErrors();
            equal(4, errors.size());
            for (int i = 0; i < 4; i++) {
                check(errors.get(i).startsWith("Line " + (i + 1) + ":"), "errors sorted by line: " + errors.get(i));
            }
        }
        fails("", "the program contains no instructions");
        fails("; nothing\n# nothing", "the program contains no instructions");
        fails("ADD_D F1, F2, F3", "did you mean ADD.D?");
        fails("NOP", "unsupported instruction 'NOP'");
        fails("LB R1, 40(R3)", "unsupported instruction 'LB'");
        fails("J LOOP", "unsupported instruction 'J'");

        // A successful parse clears the old errors.
        parser.parse("ADDI R1, R1, #1", "ok");
        equal(0, parser.getErrors().size());
    }

    // ---------------------------------------------------------------------------------------

    private static Program parse(String code) {
        return new InstructionParser().parse(code, "test");
    }

    private static Instruction one(String line) {
        Program p = parse(line);
        equal(1, p.size());
        return p.get(0);
    }

    private static void fails(String code, String expectedText) {
        try {
            parse(code);
        } catch (IllegalArgumentException e) {
            check(e.getMessage().contains(expectedText),
                    "error for [" + code + "] should contain '" + expectedText + "' but was: " + e.getMessage());
            return;
        }
        throw new AssertionError("expected an error for [" + code + "]");
    }

    private static void rejects(Runnable action) {
        try {
            action.run();
        } catch (IllegalArgumentException e) {
            checks++;
            return;
        }
        throw new AssertionError("expected IllegalArgumentException");
    }

    private static void equal(Object expected, Object actual) {
        check(java.util.Objects.equals(expected, actual), "expected <" + expected + "> but was <" + actual + ">");
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
