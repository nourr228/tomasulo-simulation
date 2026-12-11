package simulator.operations;

import simulator.memory.MemoryValue;
import simulator.model.Instruction;
import simulator.model.Program;
import simulator.parser.InstructionParser;

/** Focused checks for Module 4; run with simulator.operations.OperationsModuleTest. */
public final class OperationsModuleTest {
    private static int checks;

    public static void main(String[] args) {
        floatingPointArithmetic();
        primitiveFloatingPointAndResultTypes();
        floatingDivisionEdges();
        integerArithmetic();
        branchConditions();
        branchOverloadParity();
        operationApiValidation();
        predictorSaturation();
        branchResolutionAndLoopTokens();
        branchFlushesAllYoungerTokens();
        flushedResolvedBranchDoesNotTrain();
        safeRetirementCommitsOnce();
        retirementWaitsForOlderBranches();
        takenPredictionRecoveryAndReset();
        programCounterPredictionCapture();
        programCounterDynamicTokens();
        programCounterDiscardDoesNotTrain();
        clarifiedSingleBranchLoopProgram();
        System.out.println("PASS Module 4: " + checks + " checks");
    }

    private static void floatingPointArithmetic() {
        InstructionParser parser = new InstructionParser();
        Instruction addS = instruction(parser, "ADD.S F1, F2, F3");
        MemoryValue rounded = Operations.execute(addS, MemoryValue.ofDouble(0.1), MemoryValue.ofDouble(0.2));
        equal(Float.floatToRawIntBits(0.1f + 0.2f), (int) rounded.rawBits());
        equal(4.0f, Operations.execute(instruction(parser, "ADD.S F1, F2, F3"),
                MemoryValue.ofFloat(1.5f), MemoryValue.ofFloat(2.5f)).asDouble());
        equal(-1.0f, Operations.execute(instruction(parser, "SUB.S F1, F2, F3"),
                MemoryValue.ofFloat(1.5f), MemoryValue.ofFloat(2.5f)).asDouble());
        equal(3.75f, Operations.execute(instruction(parser, "MUL.S F1, F2, F3"),
                MemoryValue.ofFloat(1.5f), MemoryValue.ofFloat(2.5f)).asDouble());
        equal(0.6f, Operations.execute(instruction(parser, "DIV.S F1, F2, F3"),
                MemoryValue.ofFloat(1.5f), MemoryValue.ofFloat(2.5f)).asDouble());

        equal(3.75, Operations.execute(instruction(parser, "ADD.D F1, F2, F3"),
                MemoryValue.ofDouble(1.25), MemoryValue.ofDouble(2.5)).asDouble());
        equal(-1.25, Operations.execute(instruction(parser, "SUB.D F1, F2, F3"),
                MemoryValue.ofDouble(1.25), MemoryValue.ofDouble(2.5)).asDouble());
        equal(3.125, Operations.execute(instruction(parser, "MUL.D F1, F2, F3"),
                MemoryValue.ofDouble(1.25), MemoryValue.ofDouble(2.5)).asDouble());
        equal(0.5, Operations.execute(instruction(parser, "DIV.D F1, F2, F3"),
                MemoryValue.ofDouble(1.25), MemoryValue.ofDouble(2.5)).asDouble());
        check(Double.isInfinite(Operations.execute(instruction(parser, "DIV.D F1, F2, F3"),
                MemoryValue.ofDouble(1.0), MemoryValue.ofDouble(0.0)).asDouble()), "IEEE divide by zero");
        rejects(() -> Operations.execute(instruction(parser, "ADD.D F1, F2, F3"),
                MemoryValue.ofInt(1), MemoryValue.ofDouble(2.0)));
    }

    private static void primitiveFloatingPointAndResultTypes() {
        InstructionParser parser = new InstructionParser();
        float sf1 = 1.5f, sf2 = 2.5f;
        double df1 = 1.25, df2 = 2.5;
        assertPrimitiveFloat(parser, "ADD.S F1, F2, F3", sf1 + sf2, sf1, sf2);
        assertPrimitiveFloat(parser, "SUB.S F1, F2, F3", sf1 - sf2, sf1, sf2);
        assertPrimitiveFloat(parser, "MUL.S F1, F2, F3", sf1 * sf2, sf1, sf2);
        assertPrimitiveFloat(parser, "DIV.S F1, F2, F3", sf1 / sf2, sf1, sf2);
        assertPrimitiveDouble(parser, "ADD.D F1, F2, F3", df1 + df2, df1, df2);
        assertPrimitiveDouble(parser, "SUB.D F1, F2, F3", df1 - df2, df1, df2);
        assertPrimitiveDouble(parser, "MUL.D F1, F2, F3", df1 * df2, df1, df2);
        assertPrimitiveDouble(parser, "DIV.D F1, F2, F3", df1 / df2, df1, df2);

        float rounded = (float) Operations.execute(instruction(parser, "ADD.S F1, F2, F3"),
                Float.floatToRawIntBits(16_777_216.0f), Float.floatToRawIntBits(1.0f)).asDouble();
        equal(16_777_216.0f, rounded);
        double precise = Operations.execute(instruction(parser, "ADD.D F1, F2, F3"),
                Double.doubleToRawLongBits(16_777_216.0), Double.doubleToRawLongBits(1.0)).asDouble();
        equal(16_777_217.0, precise);
    }

    private static void floatingDivisionEdges() {
        InstructionParser parser = new InstructionParser();
        MemoryValue posInf = Operations.execute(instruction(parser, "DIV.S F1, F2, F3"),
                MemoryValue.ofFloat(1.0f), MemoryValue.ofFloat(0.0f));
        check(posInf.registerType() == simulator.model.Register.Type.FLOATING && posInf.byteCount() == 4,
                "single precision result has floating type and four-byte width");
        check(posInf.asDouble() == Float.POSITIVE_INFINITY, "single division by +0 is +infinity");
        MemoryValue negInf = Operations.execute(instruction(parser, "DIV.S F1, F2, F3"),
                MemoryValue.ofFloat(-1.0f), MemoryValue.ofFloat(0.0f));
        check(negInf.asDouble() == Float.NEGATIVE_INFINITY, "single negative dividend gives -infinity");
        check(Double.isNaN(Operations.execute(instruction(parser, "DIV.S F1, F2, F3"),
                MemoryValue.ofFloat(0.0f), MemoryValue.ofFloat(0.0f)).asDouble()), "single 0/0 is NaN");
        MemoryValue doubleInf = Operations.execute(instruction(parser, "DIV.D F1, F2, F3"),
                MemoryValue.ofDouble(1.0), MemoryValue.ofDouble(-0.0));
        check(doubleInf.byteCount() == 8 && doubleInf.asDouble() == Double.NEGATIVE_INFINITY,
                "double division by -0 preserves IEEE sign");
        check(Double.doubleToRawLongBits(Operations.execute(instruction(parser, "DIV.D F1, F2, F3"),
                MemoryValue.ofDouble(-0.0), MemoryValue.ofDouble(2.0)).asDouble())
                == Double.doubleToRawLongBits(-0.0), "double negative zero is preserved");
        check(Double.isNaN(Operations.execute(instruction(parser, "DIV.D F1, F2, F3"),
                MemoryValue.ofDouble(0.0), MemoryValue.ofDouble(0.0)).asDouble()), "double 0/0 is NaN");
    }

    private static void integerArithmetic() {
        InstructionParser daddParser = new InstructionParser();
        equal(7L, Operations.execute(instruction(daddParser, "DADD R1, R2, R3"),
                MemoryValue.ofLong(3), MemoryValue.ofLong(4)).asLong());
        equal(-1L, Operations.execute(instruction(daddParser, "DSUB R1, R2, R3"),
                MemoryValue.ofLong(3), MemoryValue.ofLong(4)).asLong());
        equal(9L, Operations.execute(instruction(daddParser, "DSUBU R1, R2, R3"), 12, 3).asLong());
        equal(0b1000L, Operations.execute(instruction(daddParser, "AND R1, R2, R3"),
                MemoryValue.ofLong(0b1100), MemoryValue.ofLong(0b1010)).asLong());
        equal(0b1110L, Operations.execute(instruction(daddParser, "OR R1, R2, R3"),
                MemoryValue.ofLong(0b1100), MemoryValue.ofLong(0b1010)).asLong());
        // Every integer instruction from Lectures 1-2-3
        equal(12L, Operations.execute(instruction(daddParser, "DMUL R1, R2, R3"), 3, 4).asLong());
        equal(-3L, Operations.execute(instruction(daddParser, "DDIV R1, R2, R3"), -7, 2).asLong());
        equal(0L, Operations.execute(instruction(daddParser, "DDIV R1, R2, R3"), 7, 0).asLong());
        equal(0b0110L, Operations.execute(instruction(daddParser, "XOR R1, R2, R3"), 0b1100, 0b1010).asLong());
        equal(~0b1110L, Operations.execute(instruction(daddParser, "NOR R1, R2, R3"), 0b1100, 0b1010).asLong());
        equal(1L, Operations.execute(instruction(daddParser, "SLT R1, R2, R3"), -1, 2).asLong());
        equal(0L, Operations.execute(instruction(daddParser, "SLTU R1, R2, R3"), -1, 2).asLong());
        equal(40L, Operations.execute(instruction(daddParser, "DSLLV R1, R2, R3"), 5, 3).asLong());
        equal(Long.MAX_VALUE, Operations.execute(instruction(daddParser, "DSRLV R1, R2, R3"), -1, 1).asLong());
        equal(-1L, Operations.execute(instruction(daddParser, "DSRAV R1, R2, R3"), -2, 1).asLong());
        equal(0b1000L, Operations.execute(instruction(daddParser, "ANDI R1, R2, #10"), 0b1100, 0).asLong());
        equal(0b1110L, Operations.execute(instruction(daddParser, "ORI R1, R2, #10"), 0b1100, 0).asLong());
        equal(0b0110L, Operations.execute(instruction(daddParser, "XORI R1, R2, #10"), 0b1100, 0).asLong());
        equal(1L, Operations.execute(instruction(daddParser, "SLTI R1, R2, #5"), 4, 0).asLong());
        equal(0L, Operations.execute(instruction(daddParser, "SLTIU R1, R2, #5"), -4, 0).asLong());
        equal(160L, Operations.execute(instruction(daddParser, "DSLL R1, R2, #5"), 5, 0).asLong());
        equal(2L, Operations.execute(instruction(daddParser, "DSRL R1, R2, #2"), 8, 0).asLong());
        equal(-2L, Operations.execute(instruction(daddParser, "DSRA R1, R2, #2"), -8, 0).asLong());
        equal(42L << 16, Operations.execute(instruction(daddParser, "LUI R1, #42"),
                MemoryValue.ofLong(0), null).asLong());

        InstructionParser parser = new InstructionParser();
        equal(24L, Operations.execute(instruction(parser, "ADDI R1, R2, #8"),
                MemoryValue.ofLong(16), null).asLong());
        equal(8L, Operations.execute(instruction(parser, "SUBI R1, R2, #8"),
                MemoryValue.ofLong(16), null).asLong());
        equal(Long.MIN_VALUE, Operations.execute(instruction(parser, "ADDI R1, R2, #1"),
                MemoryValue.ofLong(Long.MAX_VALUE), null).asLong());
        equal(Long.MAX_VALUE, Operations.execute(instruction(parser, "SUBI R1, R2, #1"),
                MemoryValue.ofLong(Long.MIN_VALUE), null).asLong());
        equal(-12L, Operations.execute(instruction(parser, "ADDI R1, R2, #-5"),
                MemoryValue.ofLong(-7), null).asLong());
        equal(-12L, Operations.execute(instruction(parser, "SUBI R1, R2, #5"),
                MemoryValue.ofLong(-7), null).asLong());
        equal(0L, Operations.execute(instruction(parser, "ADDI R1, R2, #0"),
                MemoryValue.ofLong(0), null).asLong());
        equal(0L, Operations.execute(instruction(parser, "SUBI R1, R2, #0"),
                MemoryValue.ofLong(0), null).asLong());
        MemoryValue original = MemoryValue.ofLong(16);
        MemoryValue result = Operations.execute(instruction(parser, "ADDI R1, R2, #8"), original, null);
        check(original.asLong() == 16 && result.asLong() == 24, "integer operation leaves source unchanged");
        check(result.registerType() == simulator.model.Register.Type.INTEGER && result.byteCount() == 8,
                "integer result has integer type and eight-byte width");
        equal(24L, Operations.execute(instruction(parser, "ADDI R1, R2, #8"), 16L, 0L).asLong());
        equal(8L, Operations.execute(instruction(parser, "SUBI R1, R2, #8"), 16L, 0L).asLong());
        rejects(() -> Operations.execute(instruction(parser, "ADDI R1, R2, #1"),
                MemoryValue.ofDouble(2.0), null));
    }

    private static void branchConditions() {
        InstructionParser parser = new InstructionParser();
        check(Operations.evaluateBranch(instruction(parser, "BEQ R1, R2, T"), 8, 8), "BEQ true");
        check(!Operations.evaluateBranch(instruction(parser, "BEQ R1, R2, T"), 8, 9), "BEQ false");
        check(Operations.evaluateBranch(instruction(parser, "BNE R1, R2, T"), 8, 9), "BNE true");
        check(Operations.evaluateBranch(instruction(parser, "BEQZ R1, T"), 0, 42), "BEQZ true");
        check(Operations.evaluateBranch(instruction(parser, "BNEZ R1, T"), 1, 0), "BNEZ true");
        check(Operations.evaluateBranch(instruction(parser, "BEQ R1, R2, T"),
                MemoryValue.ofInt(3), MemoryValue.ofLong(3)), "typed integer branch");
        rejects(() -> Operations.evaluateBranch(instruction(parser, "BNEZ R1, T"),
                MemoryValue.ofFloat(1), null));
    }

    private static void branchOverloadParity() {
        InstructionParser parser = new InstructionParser();
        long[][] values = {{0, 0}, {1, 0}, {-1, 1}, {Long.MIN_VALUE, Long.MAX_VALUE}};
        for (long[] pair : values) {
            for (String mnemonic : new String[]{"BEQ", "BNE"}) {
                Instruction branch = instruction(parser, mnemonic + " R1, R2, T");
                boolean primitive = Operations.evaluateBranch(branch, pair[0], pair[1]);
                boolean typed = Operations.evaluateBranch(branch, MemoryValue.ofLong(pair[0]),
                        MemoryValue.ofLong(pair[1]));
                check(primitive == typed, mnemonic + " typed/primitive parity");
            }
            for (String mnemonic : new String[]{"BEQZ", "BNEZ"}) {
                Instruction branch = instruction(parser, mnemonic + " R1, T");
                boolean primitive = Operations.evaluateBranch(branch, pair[0], 999);
                boolean typed = Operations.evaluateBranch(branch, MemoryValue.ofLong(pair[0]), null);
                check(primitive == typed, mnemonic + " typed/primitive parity");
            }
        }
    }

    private static void operationApiValidation() {
        InstructionParser parser = new InstructionParser();
        rejects(() -> Operations.execute(instruction(parser, "LW R1, 0(R2)"), 1L, 2L));
        rejects(() -> Operations.execute(instruction(parser, "ADD.S F1, F2, F3"),
                MemoryValue.ofFloat(1), null));
        rejects(() -> Operations.execute(instruction(parser, "ADD.D F1, F2, F3"),
                MemoryValue.ofDouble(1), MemoryValue.ofInt(2)));
        rejects(() -> Operations.execute(instruction(parser, "ADDI R1, R2, #1"),
                (MemoryValue) null, null));
        rejects(() -> Operations.evaluateBranch(instruction(parser, "BEQ R1, R2, T"),
                MemoryValue.ofLong(1), null));
        rejects(() -> Operations.evaluateBranch(instruction(parser, "ADD.S F1, F2, F3"), 1, 1));
        check(!Operations.evaluateBranch(instruction(parser, "BEQZ R1, T"), MemoryValue.ofLong(1),
                MemoryValue.ofLong(1)), "zero branch ignores the unused second value");
    }

    private static void assertPrimitiveFloat(InstructionParser parser, String source, float expected,
                                             float first, float second) {
        MemoryValue result = Operations.execute(instruction(parser, source),
                Float.floatToRawIntBits(first), Float.floatToRawIntBits(second));
        equal(Integer.toUnsignedLong(Float.floatToRawIntBits(expected)), result.rawBits());
        check(result.registerType() == simulator.model.Register.Type.FLOATING && result.byteCount() == 4,
                source + " returns single-precision MemoryValue");
    }

    private static void assertPrimitiveDouble(InstructionParser parser, String source, double expected,
                                              double first, double second) {
        MemoryValue result = Operations.execute(instruction(parser, source),
                Double.doubleToRawLongBits(first), Double.doubleToRawLongBits(second));
        equal(Double.doubleToRawLongBits(expected), result.rawBits());
        check(result.registerType() == simulator.model.Register.Type.FLOATING && result.byteCount() == 8,
                source + " returns double-precision MemoryValue");
    }

    private static void predictorSaturation() {
        // Lecture state diagram: 11 -N-> 10 -N-> 00 -T-> 01 -T-> 11; 10 -T-> 11; 01 -N-> 00.
        BranchPredictor predictor = new BranchPredictor();
        equal(3, predictor.getState(7));
        check(predictor.predict(7), "official initial 11 state predicts taken");
        predictor.update(7, true);
        equal(3, predictor.getState(7));               // 11 stays 11 on taken
        predictor.update(7, false);
        equal(2, predictor.getState(7));               // 11 -> 10
        check(predictor.predict(7), "10 state still predicts taken");
        predictor.update(7, true);
        equal(3, predictor.getState(7));               // 10 -> 11 on taken
        predictor.update(7, false);
        predictor.update(7, false);
        equal(0, predictor.getState(7));               // 10 -> 00 directly (not 01)
        check(!predictor.predict(7), "00 predicts not taken");
        predictor.update(7, false);
        equal(0, predictor.getState(7));               // 00 stays 00
        predictor.update(7, true);
        equal(1, predictor.getState(7));               // 00 -> 01
        check(!predictor.predict(7), "01 predicts not taken");
        predictor.update(7, false);
        equal(0, predictor.getState(7));               // 01 -> 00
        predictor.update(7, true);
        predictor.update(7, true);
        equal(3, predictor.getState(7));               // 01 -> 11 directly (not 10)
        equal(3, predictor.getState(8));
        check(predictor.predict(8), "existing indexed API observes the shared bits");
        for (int state = 0; state <= 3; state++) {
            equal(new int[] {1, 3, 3, 3}[state], BranchPredictor.next(state, true));
            equal(new int[] {0, 0, 0, 2}[state], BranchPredictor.next(state, false));
        }
        rejects(() -> predictor.update(-1, true));
    }

    private static void branchResolutionAndLoopTokens() {
        Program program = new InstructionParser().parse("LOOP: BNEZ R1, LOOP\nADDI R2, R2, #1", "loop");
        BranchControl control = new BranchControl(program, weakNotTakenPredictor());
        BranchControl.FetchedInstruction firstBranch = control.fetch();
        BranchControl.FetchedInstruction wrongPath = control.fetch();
        BranchControl.Resolution firstResolution = control.resolve(firstBranch, true);
        check(firstResolution.mispredicted(), "initial not-taken prediction misses taken branch");
        equal(0, firstResolution.totalBranches());
        equal(0, firstResolution.nextFetchIndex());
        equal(1, firstResolution.flushedInstructionCount());
        check(firstResolution.flushed().getFirst() == wrongPath, "returns exact dynamic wrong-path token");
        equal(1, control.getPredictor().getState(0));
        control.retire(firstBranch);
        equal(3, control.getPredictor().getState(0));   // 01 -> 11 on taken (lecture diagram)

        BranchControl.FetchedInstruction secondBranch = control.fetch();
        check(secondBranch.instruction() == firstBranch.instruction(), "loop repeats static instruction");
        check(secondBranch.predictedTaken(), "updated predictor predicts taken on loop iteration");
        BranchControl.Resolution secondResolution = control.resolve(secondBranch,
                MemoryValue.ofInt(1), null);
        check(!secondResolution.mispredicted(), "correct repeated-branch prediction");
        rejects(() -> control.resolve(secondBranch, false));
        equal(1, control.getStatistics().totalBranches());
        control.retire(secondBranch);
        equal(2, control.getStatistics().totalBranches());
        equal(1, control.getStatistics().correctPredictions());
        equal(1, control.getStatistics().incorrectPredictions());
        equal(1, control.getStatistics().flushedInstructions());
        equal(0.5, control.getStatistics().accuracy());
    }

    private static void branchFlushesAllYoungerTokens() {
        Program program = new InstructionParser().parse(
                "LOOP: BNEZ R1, LOOP\nADDI R2, R2, #1\nSUBI R3, R3, #1", "flush");
        BranchControl control = new BranchControl(program, weakNotTakenPredictor());
        BranchControl.FetchedInstruction branch = control.fetch();
        BranchControl.FetchedInstruction younger1 = control.fetch();
        BranchControl.FetchedInstruction younger2 = control.fetch();
        BranchControl.Resolution resolution = control.resolve(branch, true);
        equal(2, resolution.flushedInstructionCount());
        check(resolution.flushed().get(0) == younger1 && resolution.flushed().get(1) == younger2,
                "flush order follows dynamic fetch order");
        equal(0, resolution.nextFetchIndex());
        equal(2, control.getStatistics().flushedInstructions());
    }

    private static void flushedResolvedBranchDoesNotTrain() {
        Program program = new InstructionParser().parse(
                "BEQZ R1, OUT\nBNEZ R2, INNER\nADDI R3, R3, #1\nOUT: ADDI R4, R4, #1\nINNER: SUBI R5, R5, #1",
                "wrong-path-branch");
        BranchControl control = new BranchControl(program, weakNotTakenPredictor());
        BranchControl.FetchedInstruction older = control.fetch();
        BranchControl.FetchedInstruction younger = control.fetch();
        BranchControl.Resolution youngerResolved = control.resolve(younger, false);
        check(!youngerResolved.mispredicted(), "younger branch resolved on predicted path");
        equal(0, control.getStatistics().totalBranches());
        equal(1, control.getPredictor().getState(0));
        equal(1, control.getPredictor().getState(1));

        BranchControl.Resolution olderResolved = control.resolve(older, true);
        check(olderResolved.mispredicted(), "older branch invalidates younger branch path");
        check(olderResolved.flushed().contains(younger), "resolved younger branch is flushed");
        equal(0, olderResolved.totalBranches());
        equal(1, control.getPredictor().getState(0));
        equal(1, control.getPredictor().getState(1));
        equal(0, control.getStatistics().totalBranches());

        control.retire(older);
        equal(3, control.getPredictor().getState(0));   // only the older branch trains: 01 -> 11
        equal(1, control.getStatistics().totalBranches());
        equal(1, control.getStatistics().incorrectPredictions());
        rejects(() -> control.retire(younger));
    }

    private static void safeRetirementCommitsOnce() {
        Program program = new InstructionParser().parse("BNEZ R1, END\nEND: ADDI R2, R2, #1", "retire");
        BranchControl control = new BranchControl(program, weakNotTakenPredictor());
        BranchControl.FetchedInstruction branch = control.fetch();
        control.resolve(branch, false);
        equal(1, control.getPredictor().getState(0));
        equal(0, control.getStatistics().totalBranches());
        control.retire(branch);
        equal(0, control.getPredictor().getState(0));
        equal(1, control.getStatistics().totalBranches());
        equal(1, control.getStatistics().correctPredictions());
        equal(1.0, control.getStatistics().accuracy());
        rejects(() -> control.retire(branch));
        equal(1, control.getStatistics().totalBranches());
        equal(0, control.getPredictor().getState(0));
    }

    private static void retirementWaitsForOlderBranches() {
        Program program = new InstructionParser().parse(
                "BNEZ R1, END\nBNEZ R2, END\nEND: ADDI R3, R3, #1", "retire-order");
        BranchControl control = new BranchControl(program, weakNotTakenPredictor());
        BranchControl.FetchedInstruction older = control.fetch();
        BranchControl.FetchedInstruction younger = control.fetch();
        control.resolve(younger, false);
        rejects(() -> control.retire(younger));
        equal(0, control.getStatistics().totalBranches());
        equal(1, control.getPredictor().getState(1));

        control.resolve(older, false);
        control.retire(older);
        equal(1, control.getStatistics().totalBranches());
        control.retire(younger);
        equal(2, control.getStatistics().totalBranches());
        equal(2, control.getStatistics().correctPredictions());
    }

    private static void takenPredictionRecoveryAndReset() {
        Program program = new InstructionParser().parse(
                "BNEZ R1, TARGET\nADDI R2, R2, #1\nSUBI R3, R3, #1\nTARGET: ADDI R4, R4, #1",
                "not-taken-recovery");
        BranchPredictor predictor = new BranchPredictor();
        predictor.update(0, true);
        predictor.update(0, true);
        BranchControl control = new BranchControl(program, predictor);
        BranchControl.FetchedInstruction branch = control.fetch();
        check(branch.predictedTaken(), "trained predictor chooses taken path");
        BranchControl.FetchedInstruction targetPath = control.fetch();
        BranchControl.Resolution resolution = control.resolve(branch,
                MemoryValue.ofInt(0), null);
        check(resolution.mispredicted(), "not-taken outcome corrects a taken prediction");
        equal(1, resolution.nextFetchIndex());
        equal(1, resolution.flushedInstructionCount());
        check(resolution.flushed().getFirst() == targetPath, "flushes fetched target-path work");
        equal(0, control.getStatistics().incorrectPredictions());
        equal(3, control.getPredictor().getState(0));
        control.reset();
        equal(0, control.getNextInstructionIndex());
        equal(0, control.getStatistics().totalBranches());
        equal(3, control.getPredictor().getState(0));
    }

    private static void programCounterPredictionCapture() {
        Program program = new InstructionParser().parse("LOOP: BNEZ R1, LOOP\nADDI R2, R2, #1", "loop");
        ProgramCounter pc = new ProgramCounter(program, weakNotTakenPredictor());
        Instruction branch = pc.fetch();
        equal(1, pc.getNextInstructionIndex());
        check(pc.resolve(branch, true), "resolves recorded not-taken prediction as a miss");
        equal(1, pc.getPredictor().getState(0));
        pc.retire(branch);
        equal(3, pc.getPredictor().getState(0));   // 01 -> 11 on taken (lecture diagram)
        equal(0, pc.getNextInstructionIndex());
        branch = pc.fetch();
        equal(0, pc.getNextInstructionIndex());
        check(!pc.resolve(branch, true), "resolves recorded taken prediction correctly");
        pc.retire(branch);
        equal(0, pc.getNextInstructionIndex());
        pc.reset();
        equal(0, pc.getNextInstructionIndex());
    }

    private static void programCounterDynamicTokens() {
        Program program = new InstructionParser().parse("LOOP: BNEZ R1, LOOP", "loop");
        BranchPredictor predictor = new BranchPredictor();
        predictor.update(0, true);
        predictor.update(0, true);
        ProgramCounter pc = new ProgramCounter(program, predictor);
        ProgramCounter.FetchedInstruction first = pc.fetchDynamic();
        ProgramCounter.FetchedInstruction second = pc.fetchDynamic();
        check(first.instruction() == second.instruction(), "same static branch fetched twice");
        check(pc.resolve(second, false), "second dynamic token uses its own recorded prediction");
        rejects(() -> pc.resolve(second, true));
        rejects(() -> pc.retire(second));
        check(!pc.resolve(first, true), "first dynamic token resolves independently");
        pc.retire(first);
        pc.retire(second);
        rejects(() -> pc.resolve(second, true));
    }

    private static void programCounterDiscardDoesNotTrain() {
        Program program = new InstructionParser().parse(
                "BEQZ R1, WRONG\nADDI R3, R3, #1\nWRONG: BNEZ R2, END\nEND: ADDI R4, R4, #1",
                "pc-discard");
        ProgramCounter pc = new ProgramCounter(program);
        ProgramCounter.FetchedInstruction older = pc.fetchDynamic();
        ProgramCounter.FetchedInstruction wrongPath = pc.fetchDynamic();
        check(older.predictedTaken() && wrongPath.predictedTaken(), "fetch follows initial taken predictions");
        check(pc.resolve(older, false), "older branch redirects away from wrong path");
        equal(1, pc.getNextInstructionIndex());
        equal(3, pc.getPredictor().getState(0));
        pc.discard(wrongPath);
        rejects(() -> pc.discard(wrongPath));
        rejects(() -> pc.retire(wrongPath));
        pc.retire(older);
        equal(2, pc.getPredictor().getState(0));
        rejects(() -> pc.retire(older));
    }

    private static void clarifiedSingleBranchLoopProgram() {
        Program program = new InstructionParser().parse(
                "LOOP: ADDI R1, R1, #1\nBNE R1, R2, LOOP", "clarified-loop");
        BranchControl control = new BranchControl(program);
        long loopIndex = 0;
        long limit = 3;
        for (int iteration = 1; iteration <= 3; iteration++) {
            BranchControl.FetchedInstruction integerInstruction = control.fetch();
            equal(0, integerInstruction.instruction().getIndex());
            MemoryValue updatedIndex = Operations.execute(integerInstruction.instruction(),
                    MemoryValue.ofLong(loopIndex), null);
            loopIndex = updatedIndex.asLong();
            control.retire(integerInstruction);

            BranchControl.FetchedInstruction branch = control.fetch();
            equal(1, branch.instruction().getIndex());
            check(branch.predictedTaken(), "single-branch loop uses initial/learned taken prediction");
            BranchControl.Resolution resolution = control.resolve(branch,
                    MemoryValue.ofLong(loopIndex), MemoryValue.ofLong(limit));
            boolean actualTaken = iteration < 3;
            check(resolution.mispredicted() == !actualTaken, "loop branch outcome determines recovery");
            control.retire(branch);
        }
        equal(3, control.getStatistics().totalBranches());
        equal(2, control.getStatistics().correctPredictions());
        equal(1, control.getStatistics().incorrectPredictions());
        equal(2.0 / 3.0, control.getStatistics().accuracy());
        equal(2, control.getPredictor().getState(1));
        equal(3L, loopIndex);
    }

    private static Instruction instruction(InstructionParser parser, String text) {
        String source = text.contains(", T") ? text + "\nT: ADDI R0, R0, #0" : text;
        return parser.parse(source, "test").get(0);
    }

    private static BranchPredictor weakNotTakenPredictor() {
        BranchPredictor predictor = new BranchPredictor();
        predictor.update(0, false);   // 11 -> 10
        predictor.update(0, false);   // 10 -> 00
        predictor.update(0, true);    // 00 -> 01 (predict not taken)
        return predictor;
    }

    private static void equal(long expected, long actual) {
        check(expected == actual, "expected " + expected + ", got " + actual);
    }

    private static void equal(double expected, double actual) {
        check(Double.doubleToLongBits(expected) == Double.doubleToLongBits(actual),
                "expected " + expected + ", got " + actual);
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }

    private static void rejects(Runnable action) {
        checks++;
        try { action.run(); }
        catch (IllegalArgumentException | IllegalStateException | NullPointerException expected) { return; }
        throw new AssertionError("expected an argument/state exception");
    }
}
