package simulator.tomasulo;

import java.nio.ByteBuffer;
import java.util.*;
import simulator.memory.*;
import simulator.model.*;
import simulator.parser.InstructionParser;

/** Requirement-specific acceptance tests. No dependency on instructions.txt or JavaFX. */
public final class TomasuloComplianceTest {
    private static int passed, failed, pending, checks;
    private static void check(boolean ok, String message) {
        checks++;
        if (!ok) throw new AssertionError(message);
    }
    private static void test(String name, Runnable action) {
        try { action.run(); passed++; System.out.println("PASS " + name); }
        catch (AssertionError | RuntimeException e) {
            failed++; System.err.println("FAIL " + name + ": " + e.getMessage());
        }
    }
    private static Register r(int i) { return Register.integer(i); }
    private static Register f(int i) { return Register.floating(i); }
    private static MemoryValue n(long value) { return MemoryValue.ofLong(value); }
    private static MemoryValue d(double value) { return MemoryValue.ofDouble(value); }
    private static SimulationConfig config(int ints, Map<Register,MemoryValue> regs,
            Map<Integer,MemoryValue> mem, Map<Opcode,Integer> overrides) {
        var times = new EnumMap<Opcode,Integer>(Opcode.class);
        times.putAll(SimulationConfig.defaults().latencies()); times.putAll(overrides);
        return new SimulationConfig(3,2,ints,1,times,new MemoryConfig(256,64,16,1,8,3,3),regs,mem);
    }
    private static TomasuloEngine start(String code, SimulationConfig c) {
        var e = new TomasuloEngine(); e.initialize(new InstructionParser().parse(code,"embedded compliance fixture"),c); return e;
    }
    private static TomasuloEngine run(String code, SimulationConfig c) {
        var e = start(code,c); drain(e); return e;
    }
    private static void drain(TomasuloEngine e) {
        while (!e.isFinished() && e.getCurrentCycle()<5000) e.nextCycle();
        check(e.isFinished(),"Engine failed to drain");
        check(e.getState().loadBuffers().isEmpty() && e.getState().storeBuffers().isEmpty(),"Buffer leak");
        check(e.getState().stations().stream().allMatch(s->s.status().equals("FREE")),"Station leak");
    }
    private static SimulationState.InstructionView at(TomasuloEngine e,int index) {
        return e.getState().instructions().stream().filter(i->i.instruction().getIndex()==index && !i.status().equals("FLUSHED")).findFirst().orElseThrow();
    }
    private static long value(TomasuloEngine e,int addr) { return ByteBuffer.wrap(e.getMemoryBytes(addr,8)).getLong(); }
    private static boolean overlaps(SimulationState.InstructionView a,SimulationState.InstructionView b) {
        return a.executionStart()<=b.executionEnd() && b.executionStart()<=a.executionEnd();
    }
    private static void issueHazard(String code, boolean olderLoad, long expectedMemory, int expectedRegister) {
        var c=config(2,Map.of(r(1),n(99),r(2),n(77)),Map.of(16,n(42)),Map.of());
        var e=start(code,c); boolean sawStall=false;
        while(!e.isFinished() && e.getCurrentCycle()<5000) {
            e.nextCycle(); var s=e.getState();
            if(s.events().stream().anyMatch(x->x.contains("Issue stalled: Address clash"))) {
                sawStall=true;
                check(at(e,1).issueCycle()<0,"Conflicting instruction already issued");
                check(at(e,1).station()==null,"Conflicting instruction allocated a buffer");
                check(s.instructionQueue().size()==1,"Conflicting instruction lost from head of queue");
                check(s.loadBuffers().size()+s.storeBuffers().size()==1,"Conflicting instruction occupies buffer");
                check(s.instructions().stream().noneMatch(i->i.instruction().getIndex()>1 && i.issueCycle()>0),"Younger instruction bypassed issue stall");
            }
        }
        check(e.isFinished() && sawStall,"Expected a lecture-style issue stall");
        var a=at(e,0);var b=at(e,1);
        check(b.issueCycle()>=(olderLoad?a.writeResultCycle():a.executionEnd()),"Conflicting instruction issued before older buffer release");
        check(at(e,2).issueCycle()>b.issueCycle(),"FIFO issue violated");
        check(value(e,16)==expectedMemory,"Wrong final memory");
        if(expectedRegister>=0)check(e.getRegisterValue(r(3)).asLong()==expectedRegister,"Load observed wrong value");
    }
    private static void integerOpcodes() {
        var p=new StringBuilder();var expected=new LinkedHashMap<Integer,Long>();int dest=3;
        // Sources stay unchanged. Explicit expected values are independent of Operations.execute.
        Map<Opcode,Long> reg=Map.ofEntries(Map.entry(Opcode.DADD,-5L),Map.entry(Opcode.DSUB,-11L),Map.entry(Opcode.DMUL,-24L),Map.entry(Opcode.DDIV,-2L),Map.entry(Opcode.AND,0L),Map.entry(Opcode.OR,-5L),Map.entry(Opcode.XOR,-5L),Map.entry(Opcode.NOR,4L),Map.entry(Opcode.SLT,1L),Map.entry(Opcode.SLTU,0L),Map.entry(Opcode.DSLLV,-64L),Map.entry(Opcode.DSRLV,2305843009213693951L),Map.entry(Opcode.DSRAV,-1L));
        Map<Opcode,Long> imm=Map.ofEntries(Map.entry(Opcode.ADDI,-5L),Map.entry(Opcode.SUBI,-11L),Map.entry(Opcode.ANDI,0L),Map.entry(Opcode.ORI,-5L),Map.entry(Opcode.XORI,-5L),Map.entry(Opcode.SLTI,1L),Map.entry(Opcode.SLTIU,0L),Map.entry(Opcode.DSLL,-64L),Map.entry(Opcode.DSRL,2305843009213693951L),Map.entry(Opcode.DSRA,-1L),Map.entry(Opcode.LUI,196608L));
        for(Opcode op:Opcode.values())if(op.isIntegerArithmetic()) {
            if(op==Opcode.LUI)p.append("LUI R").append(dest).append(",#3\n");
            else if(op.isIntegerImmediate())p.append(op.mnemonic()).append(" R").append(dest).append(",R1,#3\n");
            else p.append(op.mnemonic()).append(" R").append(dest).append(",R1,R2\n");
            expected.put(dest++,op.isIntegerImmediate()?imm.get(op):reg.get(op));
        }
        var e=run(p.toString(),config(2,Map.of(r(1),n(-8),r(2),n(3)),Map.of(),Map.of(Opcode.DMUL,4,Opcode.DDIV,10)));
        expected.forEach((k,v)->check(e.getRegisterValue(r(k)).asLong()==v,"R"+k+" integer result"));
        for(var i:e.getState().instructions()) {
            check(i.station().startsWith("I"),"Integer operation routed outside integer pool: "+i.instruction());
            if(i.instruction().getOpcode()==Opcode.DMUL)check(i.executionEnd()-i.executionStart()+1==4,"DMUL latency");
            if(i.instruction().getOpcode()==Opcode.DDIV)check(i.executionEnd()-i.executionStart()+1==10,"DDIV latency");
        }
        check(expected.size()==Arrays.stream(Opcode.values()).filter(Opcode::isIntegerArithmetic).count(),"Missing integer opcode coverage");
    }
    private static void predictor() {
        String outcomes="NNNNTTTTNTNNTT";var code=new StringBuilder();
        for(int i=0;i<outcomes.length();i++)code.append(outcomes.charAt(i)=='T'?"BEQZ R0,":"BNEZ R0,").append("L").append(i).append("\nL").append(i).append(":\n");
        var e=start(code.toString(),config(1,Map.of(),Map.of(),Map.of()));
        check(e.getState().branchCounters().values().stream().allMatch(x->x==3),"Initial predictor is not 11");
        int state=3, seen=0, correct=0;
        while(!e.isFinished() && e.getCurrentCycle()<5000) {
            e.nextCycle();var s=e.getState();
            if(s.branchStatistics().totalBranches()>seen) {
                boolean taken=outcomes.charAt(seen)=='T';boolean predicted=state>=2;
                var i=at(e,seen);check(i.predictedTaken()==predicted && i.actualTaken()==taken,"Branch outcome or prediction mismatch");
                if(predicted==taken)correct++;
                state=simulator.operations.BranchPredictor.next(state,taken); final int expected=state;
                check(s.branchCounters().values().stream().allMatch(x->x==expected),"Wrong 2-bit state transition");
                check(s.branchStatistics().correctPredictions()==correct,"Incorrect statistics");seen++;
            }
        }
        check(e.isFinished() && seen==outcomes.length(),"Branch test did not complete");
    }
    private static void requiredMemory() {
        double[] values={4,2,3,6,5,10,7,8,9,9};var mem=new LinkedHashMap<Integer,MemoryValue>();
        var expected=ByteBuffer.allocate(80);for(int i=0;i<values.length;i++){mem.put(i*8,d(values[i]));expected.putDouble(values[i]);}
        var e=start("L.D F1,0(R0)\nS.D F2,16(R0)\nL.D F3,16(R0)",config(2,Map.of(f(2),d(6),r(31),n(123)),mem,Map.of()));
        check(Arrays.equals(e.getMemoryBytes(0,80),expected.array()),"Initial 80 bytes differ from required doubles");
        check(e.getState().cacheLines().isEmpty() && e.getState().cacheStatistics().accesses()==0,"Preload warmed cache");
        check(e.getRegisterValue(r(31)).asLong()==123 && e.getRegisterValue(f(2)).asDouble()==6,"Register preload failed");
        drain(e);expected.putDouble(16,6);check(Arrays.equals(e.getMemoryBytes(0,80),expected.array()),"Store altered wrong bytes");
        check(e.getRegisterValue(f(1)).asDouble()==4 && e.getRegisterValue(f(3)).asDouble()==6,"FP register numeric values incorrect");
        e.reset();check(ByteBuffer.wrap(e.getMemoryBytes(16,8)).getDouble()==3 && e.getState().cacheLines().isEmpty(),"Reset did not restore inputs");
    }
    private static void concurrent(String code, boolean loadCollision) {
        var e=run(code,config(2,Map.of(r(1),n(99),r(3),n(77),f(1),d(7)),Map.of(0,d(4),16,n(42)),loadCollision?Map.of(Opcode.L_D,2):Map.of()));
        var a=at(e,0);var b=at(e,1);
        check(overlaps(a,b),"Independent different-block memory operations did not overlap: "+a.executionStart()+"-"+a.executionEnd()+" vs "+b.executionStart()+"-"+b.executionEnd());
        check(a.executionEnd()-a.executionStart()+1==(loadCollision?10:9) && b.executionEnd()-b.executionStart()+1==9,"Miss latency changed during concurrency");
        if(loadCollision) {
            check(a.executionEnd()==b.executionEnd(),"Expected simultaneous load completion");
            check(a.writeResultCycle()==a.executionEnd()+1 && b.writeResultCycle()==a.writeResultCycle()+1,"Simultaneous loads must serialize on one CDB, oldest first");
            check(e.getRegisterValue(f(2)).asDouble()==4 && e.getRegisterValue(r(2)).asLong()==42,"Concurrent load values incorrect");
        }
        if(a.instruction().isStore())check(value(e,0)==99,"First concurrent store lost");
        if(b.instruction().isStore())check(value(e,16)==77,"Second concurrent store lost");
        if(a.instruction().isLoad())check(e.getRegisterValue(f(2)).asDouble()==4,"First concurrent load value incorrect");
        if(b.instruction().isLoad())check(e.getRegisterValue(r(2)).asLong()==42,"Second concurrent load value incorrect");
        check(e.getState().cacheStatistics().accesses()==2 && e.getState().cacheStatistics().misses()==2,"Concurrent access statistics incorrect");
    }
    public static void main(String[] args) {
        passed=failed=pending=checks=0;
        boolean implementedOnly=Arrays.asList(args).contains("--implemented-only");
        test("Lecture 13 WAR: load before same-address store stalls at issue",()->issueHazard("LD R3,16(R0)\nSD R1,16(R0)\nADDI R4,R0,#1",true,99,42));
        test("Lecture 13 RAW: store before same-address load stalls at issue",()->issueHazard("SD R1,16(R0)\nLD R3,16(R0)\nADDI R4,R0,#1",false,99,99));
        test("Lecture 13 WAW: same-address stores stall at issue",()->issueHazard("SD R1,16(R0)\nSD R2,16(R0)\nADDI R4,R0,#1",false,77,-1));
        test("Partial byte overlap stalls before allocation",()->{
            var e=run("LD R3,16(R0)\nSW R1,20(R0)",config(2,Map.of(r(1),n(99)),Map.of(16,n(42)),Map.of()));
            check(at(e,1).issueCycle()>=at(e,0).writeResultCycle(),"Overlapping byte ranges bypassed issue guard");
            check(e.getRegisterValue(r(3)).asLong()==42 && value(e,16)==99,"Partial overlap corrupted value");
        });
        test("Base dependency and in-order effective addresses",()->{
            var e=run("ADDI R1,R0,#16\nLD R2,0(R1)\nLD R3,0(R0)",config(2,Map.of(),Map.of(16,n(42)),Map.of(Opcode.ADDI,4)));
            check(at(e,1).issueCycle()>=at(e,0).writeResultCycle(),"Unknown base issued");check(at(e,2).issueCycle()>at(e,1).issueCycle(),"Address unit violated issue order");
            check(e.getRegisterValue(r(2)).asLong()==42,"Wrong effective address");
        });
        test("Independent stores bypass older waiting store",()->{
            var e=run("DIV.D F2,F4,F6\nS.D F2,0(R0)\nSD R1,16(R0)",config(2,Map.of(f(4),d(20),f(6),d(2),r(1),n(99)),Map.of(),Map.of(Opcode.DIV_D,20)));
            check(at(e,2).executionEnd()<at(e,1).executionStart(),"Independent store unnecessarily serialized");
            check(value(e,16)==99 && ByteBuffer.wrap(e.getMemoryBytes(0,8)).getDouble()==10,"Store results incorrect");
        });
        // Clarification 2.2: with no address clash, two memory operations run simultaneously and are always
        // assumed to access different cache blocks, so a shared block never delays either of them.
        test("Same cache block, distinct addresses: clarification 2.2 lets them overlap",()->{
            var e=run("L.D F1,0(R0)\nL.D F2,8(R0)",config(2,Map.of(),Map.of(0,d(4),8,d(2)),Map.of()));
            check(at(e,1).issueCycle()<at(e,0).executionEnd(),"Nonconflicting load issue stalled");
            check(overlaps(at(e,0),at(e,1)),"Same-block operations did not overlap");
            check(e.getState().cacheStatistics().misses()==2,"Each access is timed on its own (both started on the empty cache)");
            check(e.getRegisterValue(f(1)).asDouble()==4 && e.getRegisterValue(f(2)).asDouble()==2,"Same-block load values incorrect");
        });
        test("Cross-block load and an access to its second block overlap (clarification 2.2)",()->{
            var e=run("LD R1,12(R0)\nLD R2,24(R0)",config(2,Map.of(),Map.of(12,n(11),24,n(22)),Map.of()));
            check(at(e,1).issueCycle()<at(e,0).executionEnd(),"Independent read issue stalled");
            check(overlaps(at(e,0),at(e,1)),"Nonclashing loads did not overlap");
            check(e.getRegisterValue(r(1)).asLong()==11 && e.getRegisterValue(r(2)).asLong()==22,"Cross-block values incorrect");
        });
        test("Independent stores to the same cache block overlap (clarification 2.2)",()->{
            var e=run("SD R1,0(R0)\nSD R2,8(R0)",config(2,Map.of(r(1),n(11),r(2),n(22)),Map.of(),Map.of()));
            check(at(e,1).issueCycle()<at(e,0).executionEnd(),"Nonoverlapping stores unnecessarily stalled at issue");
            check(overlaps(at(e,0),at(e,1)),"Nonclashing same-block stores did not overlap");
            check(value(e,0)==11 && value(e,8)==22,"Same-block store values incorrect");
        });
        test("Every integer ALU opcode including LUI uses integer stations",TomasuloComplianceTest::integerOpcodes);
        test("Branches and arithmetic compete for the same integer station",()->{
            var e=run("ADDI R1,R0,#1\nBNEZ R1,END\nADDI R2,R0,#9\nEND:",config(1,Map.of(),Map.of(),Map.of(Opcode.ADDI,4)));
            check(at(e,1).station().equals(at(e,0).station()) && at(e,1).station().equals("I1"),"Branch used separate station");
            check(at(e,1).issueCycle()>=at(e,0).writeResultCycle(),"Branch bypassed occupied integer station");
            check(e.getRegisterValue(r(2)).asLong()==0,"Incorrect branch path");
            check(e.getState().stations().stream().filter(s->s.type().equals("INTEGER")).count()==1,"Wrong integer pool size");
        });
        test("Shared two-bit predictor: initial 11, all states and saturation",TomasuloComplianceTest::predictor);
        test("Clarification: required 80-byte preload, decimal FP values and byte-accurate store",TomasuloComplianceTest::requiredMemory);
        test("Lecture 13: different base registers and offsets map to the same address",()->{
            var e=run("L.D F0,10(R1)\nS.D F1,12(R2)\nL.D F2,14(R3)\nS.D F3,16(R4)",
                config(2,Map.of(r(1),n(10),r(2),n(8),r(3),n(6),r(4),n(4),f(1),d(25),f(3),d(50)),Map.of(20,d(10)),Map.of()));
            check(at(e,1).issueCycle()>=at(e,0).writeResultCycle(),"WAR issue stall missing");
            check(at(e,2).issueCycle()>=at(e,1).executionEnd(),"RAW issue stall missing");
            check(at(e,3).issueCycle()>=at(e,2).writeResultCycle(),"WAR issue stall missing after second load");
            check(e.getRegisterValue(f(0)).asDouble()==10 && e.getRegisterValue(f(2)).asDouble()==25 && ByteBuffer.wrap(e.getMemoryBytes(20,8)).getDouble()==50,"Address-20 example differs from lecture semantics");
        });
        test("Project loop with clarification's initial doubles and register inputs",()->{
            var mem=new LinkedHashMap<Integer,MemoryValue>();double[] initial={4,2,3,6,5,10,7,8,9,9};
            for(int i=0;i<initial.length;i++)mem.put(i*8,d(initial[i]));
            var e=run("""
                ADDI R1,R0,#0
                ADDI R2,R0,#32
                LOOP: L.D F0,0(R1)
                MUL.D F2,F0,F4
                ADD.D F2,F2,F6
                S.D F2,0(R1)
                ADDI R1,R1,#8
                BNE R1,R2,LOOP
                """,config(2,Map.of(f(4),d(2),f(6),d(5)),mem,Map.of()));
            double[] expected={13,9,11,17,5,10,7,8,9,9};
            for(int i=0;i<expected.length;i++)check(ByteBuffer.wrap(e.getMemoryBytes(i*8,8)).getDouble()==expected[i],"Loop result/unchanged tail at "+i);
            check(e.getRegisterValue(r(1)).asLong()==32 && e.getRegisterValue(r(2)).asLong()==32 && e.getRegisterValue(f(2)).asDouble()==17,"Final registers");
            check(e.getState().completedInstructions()==26 && e.getState().branchStatistics().totalBranches()==4 && e.getState().branchStatistics().correctPredictions()==3,"Project loop counts");
            check(e.getState().cacheStatistics().accesses()==8 && e.getState().cacheStatistics().misses()==2 && e.getState().cacheStatistics().hits()==6,"Project loop cache counts");
        });
        test("Wrong-path load and store are each issued but never execute or touch cache",()->{
            for(String wrong:List.of("LD R2,32(R0)","SD R1,32(R0)")){
                var e=run("BNEZ R0,WRONG\nADDI R3,R0,#7\nBEQZ R0,END\nWRONG: "+wrong+"\nEND:",
                    config(2,Map.of(r(1),n(99)),Map.of(32,n(42)),Map.of(Opcode.BNEZ,8)));
                var flushed=e.getState().instructions().stream().filter(i->i.instruction().isMemory() && i.status().equals("FLUSHED")).findFirst().orElseThrow();
                check(flushed.issueCycle()>0 && flushed.executionStart()<0 && flushed.writeResultCycle()<0,"Wrong-path memory did not flush safely");
                check(value(e,32)==42 && e.getRegisterValue(r(2)).asLong()==0 && e.getRegisterValue(r(3)).asLong()==7,"Branch recovery changed architectural state");
                check(e.getState().cacheStatistics().accesses()==0,"Wrong-path memory touched cache");
            }
        });
        // Point 1 is a separate implementation task. Strict mode must expose the missing feature.
        if(implementedOnly) {
            pending=8;System.out.println("PENDING 8 dual-memory acceptance tests (--implemented-only); not full compliance");
        } else {
            test("Clarification: two loads overlap on different blocks",()->concurrent("L.D F2,0(R0)\nLD R2,16(R0)",false));
            test("Clarification: load and store overlap on different blocks",()->concurrent("L.D F2,0(R0)\nSD R3,16(R0)",false));
            test("Clarification: two stores overlap on different blocks",()->concurrent("SD R1,0(R0)\nSD R3,16(R0)",false));
            test("Clarification: store and younger load overlap on different blocks",()->concurrent("SD R1,0(R0)\nLD R2,16(R0)",false));
            test("Clarification: concurrent loads finish together; oldest CDB wins",()->concurrent("L.D F2,0(R0)\nLD R2,16(R0)",true));
            test("Clarification: warm-cache hit overlaps a different-block miss",()->{
                var e=run("LD R1,0(R0)\nLD R2,0(R1)\nLD R3,8(R0)",config(2,Map.of(),Map.of(0,n(16),8,n(22),16,n(33)),Map.of()));
                var a=at(e,1);var b=at(e,2);
                check(overlaps(a,b),"Ready warm hit did not overlap cold miss");
                check(a.executionEnd()-a.executionStart()+1==9 && b.executionEnd()-b.executionStart()+1==1,"Concurrent hit/miss latency changed");
                check(e.getRegisterValue(r(1)).asLong()==16 && e.getRegisterValue(r(2)).asLong()==33 && e.getRegisterValue(r(3)).asLong()==22,"Warm/cold access values incorrect");
            });
            test("Clarification: different-block misses overlap even with one cache line",()->{
                var c=config(2,Map.of(),Map.of(0,n(11),16,n(22)),Map.of());
                c=new SimulationConfig(c.addStationCount(),c.mulStationCount(),c.integerStationCount(),c.branchStationCount(),c.latencies(),new MemoryConfig(256,16,16,1,8,3,3),c.initialRegisters(),c.initialMemory());
                var e=run("LD R1,0(R0)\nLD R2,16(R0)",c);
                check(overlaps(at(e,0),at(e,1)),"Different-block misses did not overlap");
                check(e.getRegisterValue(r(1)).asLong()==11 && e.getRegisterValue(r(2)).asLong()==22,"Cache replacement corrupted concurrent results");
                check(e.getState().cacheLines().size()<=1 && e.getState().cacheStatistics().misses()==2,"One-line cache capacity/statistics");
            });
            test("Clarification: three ready different-block loads never exceed two active operations",()->{
                var e=run("LD R1,0(R0)\nLD R2,16(R0)\nLD R3,32(R0)",config(2,Map.of(),Map.of(0,n(11),16,n(22),32,n(33)),Map.of()));
                var a=at(e,0);var b=at(e,1);var c=at(e,2);
                check(overlaps(a,b),"Second independent load did not overlap");
                for(long cycle=1;cycle<=e.getCurrentCycle();cycle++){
                    int active=0;for(var i:List.of(a,b,c))if(i.executionStart()<=cycle&&cycle<=i.executionEnd())active++;
                    check(active<=2,"More than two memory operations executing");
                }
                check(e.getRegisterValue(r(1)).asLong()==11 && e.getRegisterValue(r(2)).asLong()==22 && e.getRegisterValue(r(3)).asLong()==33,"Three-load values incorrect");
            });
        }
        System.out.printf("COMPLIANCE SUMMARY: %d passed, %d failed, %d pending, %d assertions%n",passed,failed,pending,checks);
        if(failed>0)throw new AssertionError(failed+" compliance scenarios failed");
    }
}
