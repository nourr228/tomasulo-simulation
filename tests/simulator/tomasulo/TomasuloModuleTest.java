package simulator.tomasulo;

import java.util.*;
import simulator.memory.*;
import simulator.model.*;
import simulator.parser.InstructionParser;

/** Standalone tests: no dependencies on JUnit or JavaFX. */
public final class TomasuloModuleTest {
    private static int checks;
    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
    private static SimulationConfig config(Map<Register, MemoryValue> registers, Map<Integer, MemoryValue> memory,
            Map<Opcode, Integer> overrides, int adds, int muls, int ints, int loads, int stores) {
        var defaults = SimulationConfig.defaults();
        var latencies = new EnumMap<Opcode, Integer>(Opcode.class);
        latencies.putAll(defaults.latencies()); latencies.putAll(overrides);
        return new SimulationConfig(adds, muls, ints, 1, latencies,
                new MemoryConfig(1024, 64, 16, 1, 3, loads, stores), registers, memory);
    }
    private static Register f(int i) { return Register.floating(i); }
    private static Register r(int i) { return Register.integer(i); }
    private static MemoryValue d(double v) { return MemoryValue.ofDouble(v); }
    private static MemoryValue n(long v) { return MemoryValue.ofLong(v); }
    private static TomasuloEngine run(String source, SimulationConfig config) {
        TomasuloEngine e = new TomasuloEngine();
        e.initialize(new InstructionParser().parse(source, "test"), config);
        drain(e);
        return e;
    }
    private static void drain(TomasuloEngine e) {
        while (!e.isFinished() && e.getCurrentCycle() < 5000) e.nextCycle();
        check(e.isFinished(), "Engine did not finish");
        check(e.getState().integerRegisters().stream().allMatch(r -> r.producerId() == null), "Dangling integer tag");
        check(e.getState().floatingRegisters().stream().allMatch(r -> r.producerId() == null), "Dangling FP tag");
        check(e.getState().loadBuffers().isEmpty() && e.getState().storeBuffers().isEmpty(), "Leaked memory buffers");
    }
    private static void fp(TomasuloEngine e, int reg, double expected) {
        check(Double.compare(e.getRegisterValue(f(reg)).asDouble(), expected) == 0, "F" + reg + " expected " + expected + " got " + e.getRegisterValue(f(reg)));
    }
    private static void integer(TomasuloEngine e, int reg, long expected) {
        check(e.getRegisterValue(r(reg)).asLong() == expected, "R" + reg + " expected " + expected);
    }
    private static void mem(TomasuloEngine e, int address, Opcode op, MemoryValue expected) {
        check(MemoryValue.fromBytes(op, e.getMemoryBytes(address, op.memoryBytes())).equals(expected), "Memory mismatch at " + address);
    }
    private static List<SimulationState.InstructionView> completed(TomasuloEngine e) {
        return e.getState().instructions().stream().filter(i -> i.status().equals("COMPLETED")).toList();
    }
    public static void main(String[] args) throws Exception {
        var e = run("MUL.D F4,F0,F2\nADD.D F6,F4,F8\nSUB.D F10,F12,F14", config(
                Map.of(f(0),d(10),f(2),d(5),f(8),d(20),f(12),d(15),f(14),d(3)), Map.of(), Map.of(),2,1,2,3,3));
        fp(e,4,50); fp(e,6,70); fp(e,10,12);
        var trace = completed(e);
        check(e.getCurrentCycle() == 9, "Expected nine cycles");
        check(trace.get(0).writeResultCycle() == 6 && trace.get(1).executionStart() == 7 && trace.get(2).writeResultCycle() == 7, "CDB timing");
        check(trace.get(2).executionStart() < trace.get(1).executionStart(), "Out-of-order execution");
        System.out.println("PASS RAW, out-of-order execution and CDB collision");

        e = run("DIV.D F0,F2,F4\nADD.D F4,F6,F8\nADD.D F0,F6,F8\nADD.D F10,F0,F4",config(
                Map.of(f(2),d(100),f(4),d(5),f(6),d(3),f(8),d(7)), Map.of(), Map.of(),3,1,2,3,3));
        fp(e,0,10); fp(e,4,10); fp(e,10,20);
        e = run("DIV.D F0,F2,F4\nADD.D F4,F6,F8",config(Map.of(f(2),d(100),f(4),d(5),f(6),d(3),f(8),d(7)),Map.of(),Map.of(),1,1,1,1,1));
        fp(e,0,20); fp(e,4,10);
        e = run("ADD.D F0,F2,F4\nADD.D F2,F0,F4\nADDI R0,R0,#3\nADDI R1,R0,#8\nSUBI R1,R1,#1",config(Map.of(f(2),d(2),f(4),d(3)),Map.of(),Map.of(),1,1,1,1,1));
        fp(e,0,5); fp(e,2,8); integer(e,0,0); integer(e,1,7);
        check(completed(e).get(1).issueCycle() >= completed(e).get(0).writeResultCycle(), "Full station did not stall");
        System.out.println("PASS WAR, WAW, full stations, self-dependency and integer operations");

        e = run("ADDI R1,R0,#8\nL.D F0,0(R1)\nMUL.D F2,F0,F4\nS.D F2,0(R1)\nL.D F6,0(R1)",config(Map.of(f(4),d(2)),Map.of(8,d(11)),Map.of(),2,2,2,2,2));
        fp(e,0,11); fp(e,2,22); fp(e,6,22); mem(e,8,Opcode.L_D,d(22));
        check(e.getState().cacheStatistics().blockMisses()==1 && e.getState().cacheStatistics().blockHits()==2,"Cache timing/counts");
        e = run("LD R1,0(R0)\nSD R1,32(R0)\nSW R1,36(R0)\nLW R2,36(R0)\nL.S F0,16(R0)\nADD.S F2,F0,F0\nS.S F2,48(R0)\nL.S F4,48(R0)",config(Map.of(),Map.of(0,n(0x123456789abcdef0L),16,MemoryValue.ofFloat(1.25f)),Map.of(),2,2,2,3,3));
        integer(e,1,0x123456789abcdef0L); integer(e,2,0x9abcdef0); fp(e,4,2.5);
        mem(e,32,Opcode.LD,n(0x123456789abcdef0L)); mem(e,48,Opcode.L_S,MemoryValue.ofFloat(2.5f));
        System.out.println("PASS all load/store types, integer precision, cache and memory conflicts");

        e = run("MUL.D F2,F4,F6\nBEQ R1,R0,WRONG\nADD.D F12,F2,F6\nBEQ R0,R0,END\nWRONG: ADD.D F2,F8,F10\nS.D F2,0(R0)\nEND:",config(
                Map.of(f(4),d(5),f(6),d(10),f(8),d(100),f(10),d(100),r(1),n(1)),Map.of(0,d(9)),Map.of(Opcode.BEQ,7),3,2,2,3,3));
        fp(e,2,50); fp(e,12,60); mem(e,0,Opcode.L_D,d(9));
        check(e.getState().cacheStatistics().accesses()==0,"Wrong-path store touched cache");
        check(e.getState().branchStatistics().incorrectPredictions()==1,"Misprediction not recorded");
        check(e.getState().instructions().stream().anyMatch(i -> i.status().equals("FLUSHED") && i.issueCycle()>0),"No issued instruction flushed");
        // Checkpoint also works when the old producer is still running at the time of recovery.
        e = run("DIV.D F2,F4,F6\nBEQ R1,R0,WRONG\nADD.D F12,F2,F6\nBEQ R0,R0,END\nWRONG: ADD.D F2,F8,F10\nEND:",config(
                Map.of(f(4),d(50),f(6),d(10),f(8),d(100),f(10),d(100),r(1),n(1)),Map.of(),Map.of(Opcode.BEQ,3),3,2,2,3,3));
        fp(e,2,5); fp(e,12,15);
        e = run("BNE R0,R0,BAD\nBEQ R0,R0,END\nBAD: L.D F0,-8(R0)\nEND:",config(Map.of(),Map.of(),Map.of(Opcode.BNE,4),2,2,2,3,3));
        check(e.getState().cacheStatistics().accesses()==0,"Wrong-path load touched cache");
        System.out.println("PASS misprediction, wrong-path memory cancellation and checkpoint restoration");

        String loop = "ADDI R1,R0,#0\nADDI R2,R0,#32\nLOOP: L.D F0,0(R1)\nMUL.D F2,F0,F4\nADD.D F2,F2,F6\nS.D F2,0(R1)\nADDI R1,R1,#8\nBNE R1,R2,LOOP";
        var loopConfig = config(Map.of(f(4),d(2),f(6),d(5)),Map.of(0,d(10),8,d(20),16,d(30),24,d(40)),Map.of(),3,2,2,3,3);
        e = run(loop,loopConfig);
        integer(e,1,32); integer(e,2,32); fp(e,2,85);
        for(int i=0;i<4;i++) mem(e,i*8,Opcode.L_D,d(25+20*i));
        check(e.getState().completedInstructions()==26,"Loop count");
        check(e.getState().branchStatistics().totalBranches()==4,"Branch count");
        check(e.getState().branchStatistics().correctPredictions()==3,"Predictor count");
        long originalCycles=e.getCurrentCycle();
        e.reset();
        check(e.getCurrentCycle()==0 && e.getState().cacheStatistics().accesses()==0,"Reset");
        mem(e,0,Opcode.L_D,d(10)); drain(e);
        check(e.getCurrentCycle()==originalCycles,"Reset determinism");
        System.out.println("PASS project loop, predictor and reset ("+originalCycles+" cycles)");
        // Run the same loop with minimum station/buffer capacity and longer memory execution.
        e = run(loop, config(loopConfig.initialRegisters(), loopConfig.initialMemory(),
                Map.of(Opcode.L_D, 3, Opcode.S_D, 2, Opcode.BNE, 5),1,1,1,1,1));
        integer(e,1,32);
        for(int i=0;i<4;i++) mem(e,i*8,Opcode.L_D,d(25+20*i));
        check(e.getState().completedInstructions()==26,"Small-buffer loop count");
        e = run("L.D F0,0(R0)",config(Map.of(),Map.of(0,d(6)),Map.of(Opcode.L_D,3),1,1,1,1,1));
        fp(e,0,6);
        var load = completed(e).get(0);
        check(load.issueCycle()==1 && load.executionStart()==2 && load.executionEnd()==7 && load.writeResultCycle()==8,
                "Unified opcode and cache latency");
        System.out.println("PASS minimum resources and configurable memory instruction latency");


        e = new TomasuloEngine();
        var allConfig = config(Map.of(f(4),d(2),f(6),d(5)),Map.of(0,d(10),8,d(20),16,d(30),24,d(40),40,MemoryValue.ofFloat(2),48,MemoryValue.ofInt(7),56,n(3)),Map.of(),3,2,2,3,3);
        e.initialize(new InstructionParser().parse("""
ADDI R1, R0, #0
ADDI R2, R0, #32
LOOP:
L.D F0, 0(R1)
MUL.D F2, F0, F4
ADD.D F2, F2, F6
S.D F2, 0(R1)
ADDI R1, R1, #8
BNE R1, R2, LOOP
L.S F8, 40(R0)
LW R3, 48(R0)
LD R4, 56(R0)
SUB.D F10, F2, F6
DIV.D F12, F10, F4
ADD.S F14, F8, F8
SUB.S F16, F14, F8
MUL.S F18, F16, F8
DIV.S F20, F18, F8
SUBI R5, R4, #1
SW R3, 64(R0)
SD R4, 72(R0)
S.S F20, 80(R0)
BEQZ R5, SKIP
ADDI R6, R6, #1
SKIP:
BNEZ R6, END
BEQ R3, R4, END
END:
""", "fixed comprehensive fixture"),allConfig);
        drain(e); integer(e,1,32); integer(e,3,7); integer(e,4,3); integer(e,5,2); integer(e,6,1); fp(e,12,40); fp(e,20,2);
        mem(e,64,Opcode.LW,MemoryValue.ofInt(7)); mem(e,72,Opcode.LD,n(3)); mem(e,80,Opcode.L_S,MemoryValue.ofFloat(2));
        System.out.println("PASS comprehensive fixture ("+e.getCurrentCycle()+" cycles)");
        // Default hit latency 1, miss penalty 8. No separate address cycle.
        var defaults = SimulationConfig.defaults();
        var unified = new SimulationConfig(3,2,2,1,defaults.latencies(),defaults.memoryConfig(),
                Map.of(f(4),d(2),f(6),d(5)),Map.of(0,d(10),8,d(20)));
        e = run("L.D F0,0(R0)\nL.D F2,8(R0)\nS.D F2,8(R0)\nS.D F4,16(R0)", unified);
        trace = completed(e);
        check(trace.get(0).issueCycle()==1 && trace.get(0).executionStart()==2 && trace.get(0).executionEnd()==10,
                "Cold load must start next cycle and take nine cycles");
        check(trace.get(1).executionEnd()==trace.get(1).executionStart(),
                "Warm load must take one cycle");
        check(trace.get(2).executionStart()>trace.get(1).writeResultCycle(),
                "Store started before its data was ready");
        check(trace.get(2).executionEnd()==trace.get(2).executionStart(), "Store hit must take one cycle");
        check(trace.get(3).executionEnd()-trace.get(3).executionStart()+1==9, "Store miss must take nine cycles");
        mem(e,8,Opcode.L_D,d(20)); mem(e,16,Opcode.L_D,d(2));
        e = new TomasuloEngine();
        e.initialize(new InstructionParser().parse("MUL.D F2,F4,F6\nS.D F2,0(R0)","store readiness"),unified);
        e.nextCycle(); e.nextCycle(); e.nextCycle();
        var waitingStore=e.getState().storeBuffers().get(0);
        check(waitingStore.address()==0 && waitingStore.storeValue()==null, "Known address should be resolved while waiting for store data");
        check(e.getState().instructions().get(1).executionStart()==-1 && waitingStore.remainingCycles()==0,
                "Store must not start while waiting for data");
        drain(e);
        trace=completed(e);
        check(trace.get(1).executionStart()==trace.get(0).writeResultCycle()+1,"Store starts after producer broadcast");
        check(trace.get(1).executionEnd()-trace.get(1).executionStart()+1==9,"Cold store latency");
        mem(e,0,Opcode.L_D,d(10));
        System.out.println("PASS unified memory timing, hit/miss for loads/stores, and store-data readiness");

        System.out.println("PASS Module 1: " + checks + " checks");
    }
}
