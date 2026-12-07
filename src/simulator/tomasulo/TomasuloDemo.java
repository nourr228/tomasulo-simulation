package simulator.tomasulo;

import java.nio.file.Path;
import java.util.Map;
import java.util.Scanner;
import simulator.memory.MemorySystem;
import simulator.memory.MemoryValue;
import simulator.model.*;
import simulator.parser.InstructionParser;

/** Console demo; the JavaFX GUI can drive the same engine through SimulationEngine. */
public final class TomasuloDemo {
    private TomasuloDemo() {}
    public static void main(String[] args) throws Exception {
        boolean step = java.util.Arrays.asList(args).contains("--step");
        Path path = Path.of(java.util.Arrays.stream(args).filter(a -> !a.equals("--step"))
                .findFirst().orElse("instructions.txt"));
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
        Scanner scanner = new Scanner(System.in);
        printState(engine, config);
        while (!engine.isFinished() && engine.getCurrentCycle() < 10_000) {
            if (step) {
                System.out.print("Press Enter for next cycle: ");
                if (!scanner.hasNextLine()) return;
                scanner.nextLine();
            }
            engine.nextCycle();
            printState(engine, config);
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
    private static String show(Object value) {
        return value == null ? "-" : value.toString();
    }
    private static String value(SimulationState.OperandView o) {
        return o == null || o.producerId() != null ? "-" : show(o.value());
    }
    private static String tag(SimulationState.OperandView o) {
        return o == null ? "-" : show(o.tag());
    }
    private static String hex(byte[] bytes) {
        return java.util.HexFormat.ofDelimiter(" ").withUpperCase().formatHex(bytes);
    }
    private static void printState(TomasuloEngine engine, SimulationConfig config) {
        SimulationState s = engine.getState();
        System.out.println("\n============================================================");
        System.out.println("CYCLE " + s.cycle());
        System.out.println("============================================================");
        s.events().forEach(System.out::println);
        System.out.println("\nINSTRUCTION QUEUE (pending issue)");
        if (s.instructionQueue().isEmpty()) System.out.println("Empty");
        else s.instructionQueue().forEach(System.out::println);
        System.out.println("Next fetch index: " + s.nextFetchIndex());
        System.out.println("\nINSTRUCTION STATUS");
        System.out.printf("%-5s %-5s %-6s %-8s %-8s %-6s %-20s %s%n",
                "ID", "RS", "Issue", "EX start", "EX end", "CDB", "Status", "Instruction");
        for (var i : s.instructions()) {
            System.out.printf("%-5d %-5s %-6s %-8s %-8s %-6s %-20s %s%n", i.id(), show(i.station()),
                    time(i.issueCycle()), time(i.executionStart()), time(i.executionEnd()),
                    time(i.writeResultCycle()), i.status(), i.instruction());
        }
        System.out.println("\nRESERVATION STATIONS");
        System.out.printf("%-5s %-5s %-10s %-14s %-14s %-5s %-5s %-5s %s%n",
                "RS", "Busy", "Op", "Vj", "Vk", "Qj", "Qk", "Time", "Status");
        for (var r : s.stations()) {
            System.out.printf("%-5s %-5s %-10s %-14s %-14s %-5s %-5s %-5d %s%n",
                    r.name(), r.status().equals("FREE") ? 0 : 1,
                    r.instruction() == null ? "-" : r.instruction().getOpcode(),
                    value(r.first()), value(r.second()), tag(r.first()), tag(r.second()),
                    r.remainingCycles(), r.status());
        }
        System.out.println("\nREGISTER FILES (stored value; Qi indicates pending producer)");
        System.out.printf("%-8s %-22s %-6s | %-8s %-22s %-6s%n", "Integer", "Value", "Qi", "FP", "Value", "Qi");
        for (int i = 0; i < s.integerRegisters().size(); i++) {
            var r = s.integerRegisters().get(i);
            var f = s.floatingRegisters().get(i);
            System.out.printf("%-8s %-22s %-6s | %-8s %-22s %-6s%n",
                    r.register(), show(r.value()), show(r.qi()), f.register(), show(f.value()), show(f.qi()));
        }
        printBuffers("LOAD BUFFERS", "L", config.memoryConfig().loadBufferCount(), s.loadBuffers(), s);
        printBuffers("STORE BUFFERS", "S", config.memoryConfig().storeBufferCount(), s.storeBuffers(), s);
        System.out.println("\nDATA CACHE (fully associative; valid blocks in snapshot order)");
        System.out.printf("%-8s %-8s %-10s %s%n", "Valid", "Block", "Address", "Bytes (hex)");
        for (var line : s.cacheLines()) {
            byte[] bytes = new byte[line.bytes().size()];
            for (int i = 0; i < bytes.length; i++) bytes[i] = line.bytes().get(i).byteValue();
            System.out.printf("%-8d %-8d %-10d %s%n", 1, line.blockNumber(), line.startAddress(), hex(bytes));
        }
        for (int i = s.cacheLines().size(); i < config.memoryConfig().cacheLineCount(); i++) {
            System.out.println("0        -        -          Empty");
        }
        System.out.println(s.cacheStatistics());
        System.out.println("\nMAIN MEMORY (all nonzero rows; omitted rows contain only zero bytes)");
        int size = config.memoryConfig().memorySizeBytes();
        for (int address = 0; address < size; address += 16) {
            byte[] bytes = engine.getMemoryBytes(address, Math.min(16, size - address));
            boolean nonzero = false;
            for (byte b : bytes) if (b != 0) nonzero = true;
            if (nonzero) System.out.printf("%04d-%04d: %s%n", address, address + bytes.length - 1, hex(bytes));
        }
        System.out.println("Array values (first four doubles):");
        for (int a = 0; a + 8 <= Math.min(size, 32); a += 8) {
            System.out.printf("Memory[%d] = %s%n", a, MemoryValue.fromBytes(Opcode.L_D, engine.getMemoryBytes(a, 8)));
        }
        System.out.println("\nCOMMON DATA BUS");
        var b = s.broadcast();
        System.out.println(b == null ? "Idle" : b.station() + " #" + b.id() + " = " + b.value());
        System.out.println("\nBRANCH PREDICTOR");
        s.branchCounters().forEach((pc, counter) -> System.out.println("PC " + pc + ": " +
                String.format("%2s", Integer.toBinaryString(counter)).replace(' ', '0')));
        System.out.println(s.branchStatistics());
    }
    private static String time(long cycle) { return cycle < 0 ? "-" : Long.toString(cycle); }
    private static void printBuffers(String title, String prefix, int count,
            java.util.List<MemorySystem.BufferEntry> entries, SimulationState state) {
        System.out.println("\n" + title);
        System.out.printf("%-5s %-5s %-8s %-14s %-6s %-6s %-6s %-8s %-16s %s%n",
                "Slot", "Busy", "Address", "Value", "Qbase", "Qdata", "Time", "Auth", "Status", "Waiting reason");
        for (int i = 1; i <= count; i++) {
            String slot = prefix + i;
            var b = entries.stream().filter(e -> e.slot().equals(slot)).findFirst().orElse(null);
            if (b == null) {
                System.out.printf("%-5s %-5d %-8s %-14s %-6s %-6s %-6s %-8s %s%n", slot, 0, "-", "-", "-", "-", "-", "-", "FREE");
                continue;
            }
            var d = state.memoryDependencies().stream().filter(e -> e.id() == b.sequence()).findFirst().orElse(null);
            Object data = prefix.equals("L") ? b.loadResult() : b.storeValue();
            if (data == null && d != null && prefix.equals("S")) data = value(d.storeData());
            System.out.printf("%-5s %-5d %-8s %-14s %-6s %-6s %-6d %-8s %-16s %s%n",
                    slot, 1, show(b.address()), show(data), d == null ? "-" : tag(d.base()),
                    d == null ? "-" : tag(d.storeData()), b.remainingCycles(),
                    prefix.equals("S") ? b.storeAuthorized() : "-", b.state(), show(b.waitingReason()));
        }
    }
}
