package simulator.tomasulo;

import java.nio.file.Path;
import java.util.Map;
import simulator.memory.MemoryValue;
import simulator.model.*;
import simulator.parser.InstructionParser;

/** Console demo; the JavaFX GUI can drive the same engine through SimulationEngine. */
public final class TomasuloDemo {
    private TomasuloDemo() {}
    public static void main(String[] args) throws Exception {
        Path path = Path.of(args.length == 0 ? "instructions.txt" : args[0]);
        Program program = new InstructionParser().parseFile(path);
        var defaults = SimulationConfig.defaults();
        var config = new SimulationConfig(defaults.addStationCount(), defaults.mulStationCount(),
                defaults.integerStationCount(), defaults.branchStationCount(), defaults.latencies(),
                defaults.memoryConfig(),
                Map.of(Register.floating(4), MemoryValue.ofDouble(2),
                        Register.floating(6), MemoryValue.ofDouble(5)),
                Map.of(0, MemoryValue.ofDouble(10), 8, MemoryValue.ofDouble(20),
                        16, MemoryValue.ofDouble(30), 24, MemoryValue.ofDouble(40),
                        40, MemoryValue.ofFloat(2), 48, MemoryValue.ofInt(7), 56, MemoryValue.ofLong(3)));
        TomasuloEngine engine = new TomasuloEngine();
        engine.initialize(program, config);
        while (!engine.isFinished() && engine.getCurrentCycle() < 10_000) {
            engine.nextCycle();
            engine.getState().events().forEach(System.out::println);
        }
        if (!engine.isFinished()) throw new IllegalStateException("Cycle limit reached; program may contain an infinite loop");
        SimulationState state = engine.getState();
        System.out.println("\nInstruction history (ID | station | issue | EX start | EX end | CDB | status):");
        for (var i : state.instructions()) {
            System.out.printf("%3d | %4s | %3d | %3d | %3d | %3d | %s | %s%n", i.id(), i.station(),
                    i.issueCycle(), i.executionStart(), i.executionEnd(), i.writeResultCycle(), i.status(), i.instruction());
        }
        System.out.println("\nTotal cycles: " + state.cycle());
        System.out.println("Completed instructions: " + state.completedInstructions());
        System.out.println("CPI: " + state.cpi());
        System.out.println("Branch statistics: " + state.branchStatistics());
        System.out.println("Cache statistics: " + state.cacheStatistics());
        for (int address = 0; address < 32; address += 8) {
            System.out.println("Memory[" + address + "] = " +
                    MemoryValue.fromBytes(Opcode.L_D, engine.getMemoryBytes(address, 8)));
        }
    }
}
