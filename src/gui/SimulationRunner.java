package gui;

import java.awt.Color;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import simulator.memory.MemorySystem;
import simulator.model.Opcode;
import simulator.model.Register;
import simulator.model.SimulationState;
import simulator.pipeline.PipelineInstruction;
import simulator.pipeline.RegisterFile;
import simulator.pipeline.RegularPipeline;
import simulator.tomasulo.TomasuloEngine;

/**
 * Runs the chosen engine from cycle 0 to the end and records a {@link Snapshot} after every
 * cycle. The engines themselves (M1 Tomasulo, M5 regular pipeline) are used unchanged.
 */
public final class SimulationRunner {
    private SimulationRunner() {}

    /** All recorded cycles, plus an error message if the run stopped early (e.g. infinite loop). */
    public record Result(SimSetup.Mode mode, List<Snapshot> snapshots, String error) {
        public Snapshot last() { return snapshots.get(snapshots.size() - 1); }
    }

    public static Result run(SimSetup setup, IntConsumer progress) {
        return setup.mode == SimSetup.Mode.TOMASULO ? runTomasulo(setup, progress) : runPipeline(setup, progress);
    }

    // =====================================================================================
    //  Tomasulo
    // =====================================================================================

    private static Result runTomasulo(SimSetup setup, IntConsumer progress) {
        List<Snapshot> list = new ArrayList<>();
        String error = null;
        TomasuloEngine engine = new TomasuloEngine();
        try {
            engine.initialize(setup.program, setup.tomasuloConfig());
            list.add(tomasuloSnapshot(engine, null));
            long recorded = 0;
            while (!engine.isFinished()) {
                error = limitReached((int) engine.getCurrentCycle(), recorded);
                if (error != null) break;
                engine.nextCycle();
                Snapshot snap = tomasuloSnapshot(engine, list.get(list.size() - 1));
                list.add(snap);
                recorded += snap.rows.size();
                progress.accept((int) engine.getCurrentCycle());
            }
        } catch (RuntimeException e) {
            error = "The simulation stopped in cycle " + (list.isEmpty() ? 0 : list.get(list.size() - 1).cycle + 1)
                    + ": " + e.getMessage();
        }
        if (list.isEmpty()) {
            return new Result(setup.mode, List.of(), error == null ? "The simulation could not start." : error);
        }
        return new Result(setup.mode, list, error);
    }

    /** Null while the run may continue; otherwise why it was stopped (infinite loop protection). */
    private static String limitReached(int cycle, long recordedRows) {
        if (cycle >= SimSetup.MAX_CYCLES) {
            return "Stopped after " + SimSetup.MAX_CYCLES + " cycles: the program may contain an infinite loop.";
        }
        if (recordedRows >= SimSetup.MAX_RECORDED_ROWS) {
            return "Stopped in cycle " + cycle + ": the run is too long to record cycle by cycle (infinite loop?).";
        }
        return null;
    }

    /**
     * @param prev the previous cycle's snapshot (null for cycle 0). As in the lecture tables, a register
     *             written by this cycle's CDB broadcast shows Qi = "0" for this cycle only, then "-" again.
     */
    private static Snapshot tomasuloSnapshot(TomasuloEngine engine, Snapshot prev) {
        SimulationState s = engine.getState();
        Snapshot snap = new Snapshot();
        snap.tomasulo = s;
        snap.cycle = (int) s.cycle();
        snap.finished = s.finished();
        snap.events = s.events();
        String writer = s.broadcast() == null ? null : s.broadcast().station();
        for (SimulationState.RegisterView r : s.integerRegisters()) {
            int n = r.register().number();
            snap.intValues[n] = r.value().asLong();
            snap.intQi[n] = justWritten(r, writer, prev == null ? null : prev.intQi[n]) ? "0" : r.qi();
        }
        for (SimulationState.RegisterView r : s.floatingRegisters()) {
            int n = r.register().number();
            snap.fpValues[n] = r.value().asDouble();
            snap.fpQi[n] = justWritten(r, writer, prev == null ? null : prev.fpQi[n]) ? "0" : r.qi();
        }
        snap.memory = engine.getMemoryBytes(0, SimSetup.MEMORY_SIZE);
        snap.cacheLines = s.cacheLines();
        snap.cacheStats = s.cacheStatistics();
        snap.completed = (int) s.completedInstructions();
        var b = s.branchStatistics();
        snap.branchesResolved = b.totalBranches();
        snap.correctPredictions = b.correctPredictions();
        snap.mispredictions = b.incorrectPredictions();
        snap.flushedInstructions = b.flushedInstructions();
        if (!s.branchCounters().isEmpty()) {
            int counter = s.branchCounters().values().iterator().next();
            snap.predictorBits = "" + (counter / 2) + (counter % 2);
        }

        int now = (int) s.cycle();
        List<Snapshot.Row> rows = new ArrayList<>();
        for (SimulationState.InstructionView v : s.instructions()) {
            String note = "";
            if (v.predictedTaken() != null) {
                note = "predicted " + (v.predictedTaken() ? "taken" : "not taken");
                if (v.actualTaken() != null) note += ", actually " + (v.actualTaken() ? "taken" : "not taken");
            }
            boolean flushed = v.status().equals("FLUSHED");
            rows.add(new Snapshot.Row("#" + v.id(), v.instruction().toString(),
                    v.station() == null ? "-" : v.station(),
                    tomasuloCells((int) v.issueCycle(), (int) v.executionStart(), (int) v.executionEnd(),
                            (int) v.writeResultCycle(), now, flushed, v.instruction().isBranch(),
                            v.instruction().getOpcode().writesRegister()),
                    v.status(), note, flushed, execColor(v.instruction().getOpcode())));
        }
        snap.rows = rows;
        return snap;
    }

    /** True when the register was waiting for the station that writes on the CDB in this cycle and now holds its value. */
    private static boolean justWritten(SimulationState.RegisterView r, String writer, String previousQi) {
        return writer != null && r.producerId() == null && writer.equals(previousQi);
    }

    /**
     * What a Tomasulo instruction did in a given cycle, computed from its issue / execute /
     * write-result cycles (no per-cycle storage, so long runs stay small in memory):
     * IS = issue, ~op = waiting for operands, EXn = n-th execution cycle,
     * ~cdb = finished and waiting for the bus, WB = result written, BR = branch decision
     * (release or flush), the cycle after its last EX cycle (a branch has no write-back).
     */
    private static IntFunction<String> tomasuloCells(int issue, int start, int end, int write, int now,
                                                     boolean flushed, boolean branch, boolean writes) {
        return c -> {
            if (issue <= 0 || c < issue) return null;
            if (c == issue) return "IS";
            if (write > 0 && c == write) return "WB";
            if (branch && end > 0 && c == end + 1 && c <= now && !flushed) return "BR";
            if (start <= 0 || c < start) {
                int waitUntil = start > 0 ? start - 1 : (flushed ? issue : now);
                return c <= waitUntil ? "~op" : null;
            }
            int last = end > 0 ? end : now;
            if (c <= last) return "EX" + (c - start + 1);
            if (writes && end > 0) {
                int until = write > 0 ? write - 1 : (flushed ? end : now);
                return c <= until ? "~cdb" : null;
            }
            return null;
        };
    }

    /** Color of the execution cells of an instruction, by the unit that executes it. */
    static Color execColor(Opcode op) {
        if (op.isMemory()) return Theme.C_MEM;
        if (op.isBranch()) return Theme.C_BRANCH;
        if (op.isIntegerArithmetic()) return Theme.C_INT;
        return switch (op) {
            case ADD_D, ADD_S, SUB_D, SUB_S -> Theme.C_ADD;
            case MUL_D, MUL_S -> Theme.C_MUL;
            default -> Theme.C_DIV;
        };
    }

    // =====================================================================================
    //  Regular pipeline
    // =====================================================================================

    private static Result runPipeline(SimSetup setup, IntConsumer progress) {
        List<Snapshot> list = new ArrayList<>();
        String error = null;
        try {
            RegisterFile registers = new RegisterFile();
            setup.registers.forEach(registers::setValue);
            MemorySystem memory = new MemorySystem(setup.memoryConfig());
            for (SimSetup.MemInit m : setup.memory) memory.preload(m.address(), m.toValue());
            RegularPipeline pipeline = new RegularPipeline(setup.program, setup.pipelineConfig(), registers, memory,
                    RegularPipeline.BranchPrediction.TWO_BIT_DYNAMIC);
            Map<Long, String> notes = new HashMap<>();
            list.add(pipelineSnapshot(pipeline, notes));
            long recorded = 0;
            while (!pipeline.isFinished()) {
                error = limitReached(pipeline.getCycle(), recorded);
                if (error != null) break;
                pipeline.step();
                Snapshot snap = pipelineSnapshot(pipeline, notes);
                list.add(snap);
                recorded += snap.rows.size();
                progress.accept(pipeline.getCycle());
            }
        } catch (RuntimeException e) {
            error = "The simulation stopped in cycle " + (list.isEmpty() ? 0 : list.get(list.size() - 1).cycle + 1)
                    + ": " + e.getMessage();
        }
        if (list.isEmpty()) {
            return new Result(setup.mode, List.of(), error == null ? "The simulation could not start." : error);
        }
        return new Result(setup.mode, list, error);
    }

    private static Snapshot pipelineSnapshot(RegularPipeline p, Map<Long, String> notes) {
        Snapshot snap = new Snapshot();
        int cycle = p.getCycle();
        snap.cycle = cycle;
        snap.finished = p.isFinished();
        RegisterFile regs = p.getRegisters();
        for (int i = 0; i < 32; i++) {
            snap.intValues[i] = regs.getInt(i);
            snap.fpValues[i] = regs.getFloat(i);
        }
        snap.memory = p.getMemory().getMemoryBytes(0, SimSetup.MEMORY_SIZE);
        snap.cacheLines = p.getMemory().getCacheLines();
        snap.cacheStats = p.getMemory().getCacheStatistics();
        snap.predictorBits = p.getPredictionBits();
        snap.mispredictions = p.getMispredictions();
        snap.completed = p.getCompletedCount();

        List<String> events = new ArrayList<>();
        Map<String, List<String>> lanes = new LinkedHashMap<>();
        for (String stage : new String[]{"IF", "ID", "EX", "MEM", "WB"}) lanes.put(stage, new ArrayList<>());
        List<Snapshot.Row> rows = new ArrayList<>();
        int correct = 0, flushed = 0;
        for (PipelineInstruction row : p.getRows()) {
            String text = row.getInstruction().toString();
            String note = row.getNote();
            if (note.startsWith("predicted correctly")) correct++;
            if (row.isFlushed()) flushed++;
            String label = cycle > 0 ? row.getLabel(cycle) : "";
            if (!label.isEmpty()) {
                String lane = switch (label) {
                    case "IF", "ID", "MEM", "WB" -> label;
                    case PipelineInstruction.STALL -> laneOf(row.getStage());
                    default -> "EX";
                };
                lanes.get(lane).add(text + (label.equals(lane) ? "" : "  [" + label + "]"));
                events.add("#" + (row.getSequence() + 1) + " " + text + "  →  " + label);
            }
            if (!note.isEmpty() && !note.equals(notes.get(row.getSequence()))) {
                events.add("#" + (row.getSequence() + 1) + " " + text + ": " + note);
                notes.put(row.getSequence(), note);
            }
            final int visible = cycle;
            rows.add(new Snapshot.Row("#" + (row.getSequence() + 1), text, unitOf(row.getInstruction().getOpcode()),
                    c -> c <= visible ? emptyToNull(row.getLabel(c)) : null,
                    row.isFlushed() ? "FLUSHED" : stageStatus(row.getStage()), note, row.isFlushed(), Theme.C_INT));
        }
        snap.correctPredictions = correct;
        snap.branchesResolved = correct + snap.mispredictions;
        snap.flushedInstructions = flushed;
        snap.events = events;
        snap.lanes = lanes;
        snap.rows = rows;
        return snap;
    }

    private static String laneOf(String stage) {
        return switch (stage) {
            case "IF", "ID", "MEM", "WB" -> stage;
            default -> "EX";
        };
    }

    private static String stageStatus(String stage) {
        return stage.equals(PipelineInstruction.DONE) ? "COMPLETED" : stage;
    }

    private static String emptyToNull(String s) { return s == null || s.isEmpty() ? null : s; }

    private static String unitOf(Opcode op) {
        if (op.isLoad() || op.isStore()) return "MEM";
        return switch (op) {
            case ADD_D, ADD_S, SUB_D, SUB_S -> "FP ADD";
            case MUL_D, MUL_S -> "FP MUL";
            case DIV_D, DIV_S -> "FP DIV";
            default -> "INT";
        };
    }

    /** Register name for display, e.g. 3 -> "R3". */
    static String reg(boolean integer, int n) { return Register.of(integer ? Register.Type.INTEGER : Register.Type.FLOATING, n).toString(); }
}
