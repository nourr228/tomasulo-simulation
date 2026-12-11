package gui;

import simulator.model.Opcode;
import simulator.parser.InstructionParser;

public final class RunnerStress {
    public static void main(String[] args) {
        for (SimSetup.Mode mode : SimSetup.Mode.values()) {
            SimSetup s = new SimSetup();
            s.mode = mode;
            s.program = new InstructionParser().parse("ADDI R1, R0, #1\nLOOP: ADDI R2, R2, #1\nBNE R1, R0, LOOP\n", "loop.txt");
            for (Opcode op : s.usedOpcodes().keySet()) s.latencies.put(op, 1);
            s.addStations = s.mulStations = s.intStations = s.loadBuffers = s.storeBuffers = 2;
            s.cacheSize = 64; s.blockSize = 16; s.hitLatency = 1; s.missPenalty = 5;
            long t = System.currentTimeMillis();
            SimulationRunner.Result r = SimulationRunner.run(s, c -> {});
            Runtime rt = Runtime.getRuntime();
            System.out.printf("%s: %d snapshots, last cycle %d, %d ms, heap %d MB, error=%s%n", mode, r.snapshots().size(),
                    r.last().cycle, System.currentTimeMillis() - t, (rt.totalMemory() - rt.freeMemory()) >> 20, r.error());
        }
    }
}
