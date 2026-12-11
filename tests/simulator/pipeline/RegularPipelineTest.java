package simulator.pipeline;

import simulator.memory.MemoryConfig;
import simulator.memory.MemorySystem;
import simulator.memory.MemoryValue;
import simulator.model.Opcode;
import simulator.model.Program;
import simulator.parser.InstructionParser;

/** Checks for Module 5 (regular pipeline); run with simulator.pipeline.RegularPipelineTest. */
public class RegularPipelineTest {

    private static int checks = 0;

    public static void main(String[] args) {
        practiceAssignment7Timing();
        loadUseStall();
        cacheMissTiming();
        memStageStructuralHazard();
        wawHazard();
        registerZeroStaysZero();
        mispredictedNotTakenBranch();
        projectExampleLoop();
        daddAndDsub();
        practiceAssignment2Loop();
        andAndOr();
        parserSpellingsAndErrors();
        practiceAssignment7IntegerVersion();
        predictorFollowsLectureDiagram();
        predictorStateTable();
        loadStoreAndBranchLatencies();
        predictNotTakenMode();
        latencyPerInstruction();
        storeDataNotOverwrittenByYoungerWriter();
        System.out.println("PASS Module 5: " + checks + " checks");
    }

    /** Practice assignment 7, part (a): MUL = 6 cycles, ADD = 4 cycles, with forwarding. 26 cycles. */
    private static void practiceAssignment7Timing() {
        RegularPipeline p = run("""
                MUL.D F3, F1, F2
                ADD.D F5, F3, F4
                ADD.D F7, F2, F6
                ADD.D F10, F8, F9
                MUL.D F11, F7, F10
                ADD.D F5, F5, F11
                """, new PipelineConfig(4, 6, 10, 1), 1, 0);

        row(p, 0, 1, "IF ID M1 M2 M3 M4 M5 M6 MEM WB");
        row(p, 1, 2, "IF ID Stall Stall Stall Stall Stall A1 A2 A3 A4 MEM WB");
        row(p, 2, 3, "IF Stall Stall Stall Stall Stall ID A1 A2 A3 A4 MEM WB");
        row(p, 3, 9, "IF ID A1 A2 A3 A4 MEM WB");
        row(p, 4, 10, "IF ID Stall Stall Stall M1 M2 M3 M4 M5 M6 MEM WB");
        row(p, 5, 11, "IF Stall Stall Stall ID Stall Stall Stall Stall Stall A1 A2 A3 A4 MEM WB");
        equal(26, p.getCycle());
    }

    /** A value loaded by L.D can be used only after MEM: one stall. */
    private static void loadUseStall() {
        RegularPipeline p = run("""
                L.D F0, 0(R0)
                ADD.D F2, F0, F0
                """, new PipelineConfig(1, 1, 1, 1), 1, 0);
        row(p, 0, 1, "IF ID EX MEM WB");
        row(p, 1, 2, "IF ID Stall A1 MEM WB");   // FP adder, 1 cycle
        equal(4.0, p.getRegisters().getFloat(2));   // memory[0] holds 2.0
    }

    /** A miss takes hit latency + miss penalty in MEM; the next access to the block hits. */
    private static void cacheMissTiming() {
        RegularPipeline p = run("""
                L.D F0, 0(R0)
                L.D F2, 0(R0)
                """, new PipelineConfig(1, 1, 1, 1), 2, 3);
        row(p, 0, 1, "IF ID EX MEM MEM MEM MEM MEM WB");
        row(p, 1, 2, "IF ID EX Stall Stall Stall Stall MEM MEM WB");
        equal("cache miss", p.getRows().get(0).getNote());
        equal("cache hit", p.getRows().get(1).getNote());
    }

    /** In-order completion: a 1-cycle ADDI waits in ID while the older 2-cycle ADD.D is in EX. */
    private static void memStageStructuralHazard() {
        RegularPipeline p = run("""
                ADD.D F2, F0, F0
                ADDI R1, R0, #1
                """, new PipelineConfig(2, 1, 1, 1), 1, 0);
        row(p, 0, 1, "IF ID A1 A2 MEM WB");
        row(p, 1, 2, "IF ID Stall EX MEM WB");   // would otherwise finish before the ADD.D
    }

    /** A younger write to the same register waits, so the final value is the younger one. */
    private static void wawHazard() {
        RegisterFile registers = new RegisterFile();
        registers.setFloat(0, 8.0);
        registers.setFloat(4, 3.0);
        RegularPipeline p = run("""
                DIV.D F2, F0, F0
                ADD.D F2, F4, F4
                """, new PipelineConfig(2, 1, 5, 1), 1, 0, registers);
        row(p, 0, 1, "IF ID D1 D2 D3 D4 D5 MEM WB");
        row(p, 1, 2, "IF ID Stall Stall Stall Stall A1 A2 MEM WB");
        equal(6.0, registers.getFloat(2));
    }

    private static void registerZeroStaysZero() {
        RegularPipeline p = run("""
                ADDI R0, R0, #5
                ADDI R1, R0, #1
                """, new PipelineConfig(1, 1, 1, 1), 1, 0);
        equal(0L, p.getRegisters().getInt(0));
        equal(1L, p.getRegisters().getInt(1));
    }

    /** The predictor starts at 11 (taken). A not-taken branch is mispredicted and recovered. */
    private static void mispredictedNotTakenBranch() {
        RegularPipeline p = run("""
                ADDI R1, R0, #1
                BEQZ R1, END
                ADDI R2, R0, #5
                END:
                """, new PipelineConfig(1, 1, 1, 1), 1, 0);
        equal(5L, p.getRegisters().getInt(2));
        equal(1, p.getMispredictions());
        equal("10", p.getPredictionBits());
        row(p, 1, 2, "IF ID EX MEM WB");     // R1 forwarded from ADDI's EX (cycle 3) into the branch's EX (cycle 4)
        row(p, 2, 5, "IF ID EX MEM WB");     // outcome in EX (4), forwarded: decision at the start of 5, correct fetch in 5
    }

    /** The loop from the project description: 4 iterations, last branch mispredicted. */
    private static void projectExampleLoop() {
        RegisterFile registers = new RegisterFile();
        registers.setFloat(4, 2.0);
        registers.setFloat(6, 1.0);
        RegularPipeline p = run("""
                ADDI R1, R0, #0
                ADDI R2, R0, #32
                LOOP:
                L.D F0, 0(R1)
                MUL.D F2, F0, F4
                ADD.D F2, F2, F6
                S.D F2, 0(R1)
                ADDI R1, R1, #8
                BNE R1, R2, LOOP
                """, new PipelineConfig(2, 4, 10, 1), 1, 3, registers);

        equal(32L, registers.getInt(1));
        equal(26, p.getCompletedCount());
        equal(1, p.getMispredictions());
        check(p.getRows().get(p.getRows().size() - 1).isFlushed(), "wrong-path L.D is flushed");
        // memory[i] was 2.0 + i/8, now it must be memory[i] * 2 + 1
        for (int address = 0; address < 32; address += 8) {
            double before = 2.0 + address / 8;
            double after = MemoryValue.fromBytes(Opcode.L_D, p.getMemory().getMemoryBytes(address, 8)).asDouble();
            equal(before * 2 + 1, after);
        }
    }

    /** DADD / DSUB (and the DADDU / DSUBU spellings) from Lectures 1-2-3. */
    private static void daddAndDsub() {
        RegisterFile registers = new RegisterFile();
        registers.setInt(2, 10);
        registers.setInt(3, 4);
        RegularPipeline p = run("""
                DADD R1, R2, R3
                DSUB R4, R1, R3
                DADDU R5, R4, R4
                DSUBU R6, R3, R2
                """, new PipelineConfig(1, 1, 1, 1), 1, 0, registers);
        equal(14L, registers.getInt(1));
        equal(10L, registers.getInt(4));   // uses R1 forwarded from DADD
        equal(20L, registers.getInt(5));
        equal(-6L, registers.getInt(6));
        // DADDU runs as DADD but is shown the way it was written.
        equal(Opcode.DADD, p.getRows().get(2).getInstruction().getOpcode());
        equal("DADDU R5, R4, R4", p.getRows().get(2).getInstruction().toString());
        row(p, 1, 2, "IF ID EX MEM WB");   // forwarding: no stall
    }

    /** Practice assignment 2, exercise 1 (C), with full forwarding. R3 = R2 + 396, so 99 iterations. */
    private static void practiceAssignment2Loop() {
        RegisterFile registers = new RegisterFile();
        registers.setInt(3, 396);
        Program program = new InstructionParser().parse("""
                Loop: LD R1, 0(R2)      # load R1 from address 0+R2
                      DADDI R1, R1, 1   # R1 = R1 + 1
                      SD R1, 0(R2)      # store R1 at address 0+R2
                      DADDI R2, R2, 4   # R2 = R2 + 4
                      DSUB R4, R3, R2   # R4 = R3 - R2
                      BNEZ R4, Loop     # branch to Loop if R4 != 0
                """, "pa2");
        MemorySystem memory = new MemorySystem(new MemoryConfig(512, 64, 8, 1, 0, 1, 1));
        RegularPipeline p = new RegularPipeline(program, new PipelineConfig(1, 1, 1, 1), registers, memory);
        p.run(5000);

        row(p, 0, 1, "IF ID EX MEM WB");
        row(p, 1, 2, "IF ID Stall EX MEM WB");     // waits for the loaded R1 (after MEM)
        row(p, 2, 3, "IF Stall ID EX MEM WB");
        row(p, 3, 5, "IF ID EX MEM WB");
        row(p, 4, 6, "IF ID EX MEM WB");
        row(p, 5, 7, "IF ID EX MEM WB");           // BNEZ gets R4 forwarded from DSUB's EX into its own EX
        equal(396L, registers.getInt(2));
        equal(0L, registers.getInt(4));
        equal(6 * 99, p.getCompletedCount());
        equal(1, p.getMispredictions());       // only the last iteration (not taken)
    }

    /** Bitwise AND / OR from Lectures 1-2-3, with forwarding between them. */
    private static void andAndOr() {
        RegisterFile registers = new RegisterFile();
        registers.setInt(2, 12);   // 1100
        registers.setInt(3, 10);   // 1010
        RegularPipeline p = run("""
                AND R1, R2, R3
                OR R4, R1, R3
                """, new PipelineConfig(1, 1, 1, 1), 1, 0, registers);
        equal(8L, registers.getInt(1));    // 1000
        equal(10L, registers.getInt(4));   // 1000 | 1010 = 1010
        row(p, 1, 2, "IF ID EX MEM WB");
    }

    /** Other spellings from the lectures, FP names without ".D", and clear errors. */
    private static void parserSpellingsAndErrors() {
        Program program = new InstructionParser().parse("""
                ADD R1, R2, R3
                MUL R4, R1, R1
                DIV R5, R4, R2
                SUBU R6, R5, R1
                SLL R7, R6, #2
                ADD F2, F0, F4
                MUL F6, F2, F2
                lui r8, #1
                """, "spellings");
        // Each spelling runs as the matching instruction...
        equal(Opcode.DADD, program.get(0).getOpcode());
        equal(Opcode.DMUL, program.get(1).getOpcode());
        equal(Opcode.DDIV, program.get(2).getOpcode());
        equal(Opcode.DSUB, program.get(3).getOpcode());
        equal(Opcode.DSLL, program.get(4).getOpcode());
        equal(Opcode.ADD_D, program.get(5).getOpcode());
        equal(Opcode.MUL_D, program.get(6).getOpcode());
        equal(Opcode.LUI, program.get(7).getOpcode());
        // ...but is shown the way it was written (in upper case).
        equal("ADD R1, R2, R3", program.get(0).toString());
        equal("MUL R4, R1, R1", program.get(1).toString());
        equal("DIV R5, R4, R2", program.get(2).toString());
        equal("SUBU R6, R5, R1", program.get(3).toString());
        equal("SLL R7, R6, #2", program.get(4).toString());
        equal("ADD F2, F0, F4", program.get(5).toString());
        equal("MUL F6, F2, F2", program.get(6).toString());
        equal("LUI R8, #1", program.get(7).toString());

        InstructionParser parser = new InstructionParser();
        try {
            parser.parse("DSLL R1, R2, #64\nDADD R1, F2, R3", "bad");
            check(false, "bad code must be rejected");
        } catch (IllegalArgumentException e) {
            equal(2, parser.getErrors().size());
            check(parser.getErrors().get(0).contains("shift amount"), "shift range error");
        }
    }

    /** Practice assignment 7 (a) exactly as written: integer MUL = 6 cycles, ADD = 4 cycles. */
    private static void practiceAssignment7IntegerVersion() {
        RegisterFile registers = new RegisterFile();
        for (int i = 1; i <= 9; i++) {
            registers.setInt(i, i);    // R1 = 1, R2 = 2, ...
        }
        RegularPipeline p = run("""
                MUL R3, R1, R2
                ADD R5, R3, R4
                ADD R7, R2, R6
                ADD R10, R8, R9
                MUL R11, R7, R10
                ADD R5, R5, R11
                """, new PipelineConfig(1, 6, 10, 4), 1, 0, registers);

        row(p, 0, 1, "IF ID M1 M2 M3 M4 M5 M6 MEM WB");
        row(p, 1, 2, "IF ID Stall Stall Stall Stall Stall EX1 EX2 EX3 EX4 MEM WB");
        row(p, 2, 3, "IF Stall Stall Stall Stall Stall ID EX1 EX2 EX3 EX4 MEM WB");
        row(p, 3, 9, "IF ID EX1 EX2 EX3 EX4 MEM WB");
        row(p, 4, 10, "IF ID Stall Stall Stall M1 M2 M3 M4 M5 M6 MEM WB");
        row(p, 5, 11, "IF Stall Stall Stall ID Stall Stall Stall Stall Stall EX1 EX2 EX3 EX4 MEM WB");
        equal(26, p.getCycle());
        equal(2L, registers.getInt(3));              // 1 * 2
        equal(8L, registers.getInt(7));              // 2 + 6
        equal(17L, registers.getInt(10));            // 8 + 9
        equal(136L, registers.getInt(11));           // 8 * 17
        equal(142L, registers.getInt(5));            // (2 + 4) + 136
    }

    /**
     * The 2-bit predictor follows the lecture's state diagram (slide 78), not a plain counter:
     * 11 -NT-> 10 -NT-> 00 -T-> 01 -T-> 11. A plain counter would go 11, 10, 01, 10, 11.
     * ADDIs between the branches make sure each branch is resolved before the next one is fetched.
     */
    private static void predictorFollowsLectureDiagram() {
        String threeBranches = """
                BNEZ R0, A        ; not taken
                ADDI R5, R0, #1
                A: BNEZ R0, B     ; not taken
                ADDI R6, R0, #1
                B: BEQZ R0, C     ; taken
                ADDI R7, R0, #1   ; skipped
                C: ADDI R9, R0, #1
                """;
        RegularPipeline p = run(threeBranches, new PipelineConfig(1, 1, 1, 1), 1, 0);
        equal("01", p.getPredictionBits());   // 11 -> 10 -> 00 -> 01 (a plain counter gives 10)
        equal(3, p.getMispredictions());      // predicted T, T, N; actual N, N, T

        RegularPipeline q = run(threeBranches.replace("C: ADDI R9", "C: BEQZ R0, D  ; taken\nADDI R8, R0, #1\nD: ADDI R9"),
                new PipelineConfig(1, 1, 1, 1), 1, 0);
        equal("11", q.getPredictionBits());   // 01 -> 11 on taken
        equal(4, q.getMispredictions());      // the 4th branch is predicted not taken (state 01)
        equal(1L, q.getRegisters().getInt(5));
        equal(1L, q.getRegisters().getInt(6));
        equal(0L, q.getRegisters().getInt(7));
        equal(0L, q.getRegisters().getInt(8));
        equal(1L, q.getRegisters().getInt(9));
    }

    /** Every arrow of the lecture's state diagram. */
    private static void predictorStateTable() {
        // 11
        equal(3, RegularPipeline.nextPredictionBits(3, true));
        equal(2, RegularPipeline.nextPredictionBits(3, false));
        // 10
        equal(3, RegularPipeline.nextPredictionBits(2, true));
        equal(0, RegularPipeline.nextPredictionBits(2, false));
        // 01
        equal(3, RegularPipeline.nextPredictionBits(1, true));
        equal(0, RegularPipeline.nextPredictionBits(1, false));
        // 00
        equal(1, RegularPipeline.nextPredictionBits(0, true));
        equal(0, RegularPipeline.nextPredictionBits(0, false));
    }

    /**
     * Static "predict not taken", outcome known at the end of ID: a taken branch flushes the one
     * fall-through instruction fetched during its ID (1 cycle penalty); a not-taken branch costs nothing.
     */
    private static void predictNotTakenMode() {
        RegularPipeline taken = runWith(RegularPipeline.BranchPrediction.PREDICT_NOT_TAKEN, """
                ADDI R1, R0, #1
                BNEZ R1, END
                ADDI R2, R0, #5
                ADDI R4, R0, #7
                END: ADDI R3, R0, #6
                """);
        equal(RegularPipeline.BranchPrediction.PREDICT_NOT_TAKEN, taken.getBranchPrediction());
        // R1 forwarded into the branch's EX; outcome in EX (cycle 4), decision at the start of 5.
        row(taken, 1, 2, "IF ID EX MEM WB");
        row(taken, 2, 3, "IF ID");                   // wrong path: in ID when the decision flushes it ...
        check(taken.getRows().get(2).isFlushed(), "fall-through instruction is flushed");
        row(taken, 3, 4, "IF");                      // ... and the next one is in IF; both are flushed
        check(taken.getRows().get(3).isFlushed(), "second wrong-path instruction is flushed");
        row(taken, 4, 5, "IF ID EX MEM WB");         // the target is fetched in the decision cycle (5)
        equal(1, taken.getMispredictions());
        equal(0L, taken.getRegisters().getInt(2));
        equal(0L, taken.getRegisters().getInt(4));
        equal(6L, taken.getRegisters().getInt(3));
        equal("11", taken.getPredictionBits());      // no 2-bit predictor in this mode

        RegularPipeline notTaken = runWith(RegularPipeline.BranchPrediction.PREDICT_NOT_TAKEN, """
                ADDI R1, R0, #0
                BNEZ R1, END
                ADDI R2, R0, #5
                END: ADDI R3, R0, #6
                """);
        // Predicted correctly: no flush; the next instruction waits in ID and enters EX in the decision cycle (5).
        row(notTaken, 2, 3, "IF ID EX MEM WB");
        equal(0, notTaken.getMispredictions());
        equal(4, notTaken.getRows().size());
        equal(5L, notTaken.getRegisters().getInt(2));
        equal(6L, notTaken.getRegisters().getInt(3));

        // The same taken branch with the 2-bit predictor (starts at 11) is predicted correctly.
        RegularPipeline dynamic = runWith(RegularPipeline.BranchPrediction.TWO_BIT_DYNAMIC, """
                ADDI R1, R0, #1
                BNEZ R1, END
                ADDI R2, R0, #5
                END: ADDI R3, R0, #6
                """);
        equal(0, dynamic.getMispredictions());
        equal(0L, dynamic.getRegisters().getInt(2));
    }

    /** WAR: a younger, shorter instruction writes the store's data register before the store reaches MEM. */
    private static void storeDataNotOverwrittenByYoungerWriter() {
        RegisterFile registers = new RegisterFile();
        registers.setFloat(2, 1.0);
        registers.setFloat(4, 10.0);
        registers.setFloat(6, 20.0);
        // store latency 3, FP add latency 1: the store's data must be the old F2 (1.0), not 30.0
        RegularPipeline p = run("""
                S.D F2, 0(R0)
                ADD.D F2, F4, F6
                """, new PipelineConfig(1, 1, 1, 1, 1, 3, 1), 1, 0, registers);
        row(p, 0, 1, "IF ID EX MEM MEM MEM WB");
        row(p, 1, 2, "IF ID A1 Stall Stall MEM WB");
        equal(30.0, registers.getFloat(2));
        equal(1.0, MemoryValue.fromBytes(Opcode.L_D, p.getMemory().getMemoryBytes(0, 8)).asDouble());
    }

    private static RegularPipeline runWith(RegularPipeline.BranchPrediction mode, String code) {
        Program program = new InstructionParser().parse(code, "test");
        MemorySystem memory = new MemorySystem(new MemoryConfig(128, 64, 8, 1, 0, 1, 1));
        RegularPipeline pipeline = new RegularPipeline(program, new PipelineConfig(1, 1, 1, 1),
                new RegisterFile(), memory, mode);
        pipeline.run(500);
        return pipeline;
    }

    /** Loads, stores and branches use the latencies the user entered, not a fixed 1 cycle. */
    private static void loadStoreAndBranchLatencies() {
        PipelineConfig config = new PipelineConfig(1, 1, 1, 1, 3, 2, 3);
        equal(3, config.getLoadLatency());
        equal(2, config.getStoreLatency());
        equal(3, config.getBranchLatency());
        equal(1, new PipelineConfig(2, 4, 10, 1).getLoadLatency());   // short form keeps 1

        RegularPipeline p = run("""
                L.D F0, 0(R0)
                S.D F0, 8(R0)
                """, config, 1, 0);
        // Same rule as Tomasulo: EX = address (1 cycle), MEM = (latency - 1) + hit (+ penalty)
        row(p, 0, 1, "IF ID EX MEM MEM MEM WB");            // L.D latency 3, hit 1: MEM = 2 + 1
        // S.D latency 2: waits for MEM (L.D is there); F0 is forwarded after L.D's MEM; MEM = 1 + 1
        row(p, 1, 2, "IF ID EX Stall Stall MEM MEM WB");
        equal(2.0, MemoryValue.fromBytes(Opcode.L_D, p.getMemory().getMemoryBytes(8, 8)).asDouble());

        RegularPipeline b = run("""
                BEQZ R0, END
                ADDI R1, R0, #1
                END: ADDI R2, R0, #2
                """, config, 1, 0);
        row(b, 0, 1, "IF ID EX1 EX2 EX3 MEM WB");   // outcome in its last EX cycle (5), decision at the start of 6
        // Predicted taken: the target is fetched next cycle but waits in ID until the decision (no speculation).
        row(b, 1, 2, "IF ID Stall Stall EX MEM WB");
        equal(0L, b.getRegisters().getInt(1));
        equal(2L, b.getRegisters().getInt(2));
    }

    /** Each instruction can have its own latency: ADD.D and SUB.D are no longer forced to share one. */
    private static void latencyPerInstruction() {
        PipelineConfig config = new PipelineConfig(1, 1, 1, 1)
                .setLatency(Opcode.ADD_D, 2)
                .setLatency(Opcode.SUB_D, 4);
        check(config.hasLatency(Opcode.ADD_D), "ADD.D has its own latency");
        check(!config.hasLatency(Opcode.MUL_D), "MUL.D falls back to the group value");
        equal(4, config.getLatency(Opcode.SUB_D));

        RegularPipeline p = run("""
                ADD.D F2, F4, F6
                SUB.D F8, F4, F6
                MUL.D F10, F4, F6
                """, config, 1, 0);
        row(p, 0, 1, "IF ID A1 A2 MEM WB");
        row(p, 1, 2, "IF ID A1 A2 A3 A4 MEM WB");
        row(p, 2, 3, "IF ID Stall Stall Stall M1 MEM WB");   // in-order completion: waits for the 4-cycle SUB.D
    }

    // ---------- Helpers ----------

    private static RegularPipeline run(String code, PipelineConfig config, int hit, int penalty) {
        return run(code, config, hit, penalty, new RegisterFile());
    }

    /** Memory: 128 bytes, address i holds the double 2.0 + i/8. Cache: 64 bytes, blocks of 8. */
    private static RegularPipeline run(String code, PipelineConfig config, int hit, int penalty,
                                       RegisterFile registers) {
        Program program = new InstructionParser().parse(code, "test");
        MemorySystem memory = new MemorySystem(new MemoryConfig(128, 64, 8, hit, penalty, 1, 1));
        for (int address = 0; address < 128; address += 8) {
            memory.preload(address, MemoryValue.ofDouble(2.0 + address / 8));
        }
        RegularPipeline pipeline = new RegularPipeline(program, config, registers, memory);
        pipeline.run(500);
        return pipeline;
    }

    /** Checks one timing-table row, starting at the cycle of its IF. */
    private static void row(RegularPipeline p, int rowIndex, int firstCycle, String expected) {
        String[] labels = expected.split(" ");
        PipelineInstruction row = p.getRows().get(rowIndex);
        for (int i = 0; i < labels.length; i++) {
            int cycle = firstCycle + i;
            if (!row.getLabel(cycle).equals(labels[i])) {
                throw new AssertionError("Row " + rowIndex + " (" + row + ") cycle " + cycle
                        + ": expected " + labels[i] + " but was " + row.getLabel(cycle)
                        + System.lineSeparator() + p.getTimingTableText());
            }
        }
        check(row.getLabel(firstCycle - 1).isEmpty(), "row " + rowIndex + " starts at cycle " + firstCycle);
        check(row.getLabel(firstCycle + labels.length).isEmpty(), "row " + rowIndex + " ends on time");
    }

    private static void equal(Object expected, Object actual) {
        check(expected.equals(actual), "expected " + expected + " but was " + actual);
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
