package simulator.tomasulo;

import java.util.*;
import java.nio.ByteBuffer;
import simulator.model.*;
import simulator.memory.*;
import simulator.parser.InstructionParser;

/** Independent sequential oracle plus cycle-level invariants. No JUnit required. */
public final class TomasuloEdgeCaseTest {
    private static int checks, passed, failed;
    private static String context;
    private static void check(boolean ok, String message) {
        checks++;
        if (!ok) throw new AssertionError(context + ": " + message);
    }
    private static void test(String name, Runnable action) {
        context=name;
        try { action.run(); passed++; System.out.println("PASS " + name); }
        catch (AssertionError | RuntimeException ex) { failed++; System.err.println("FAIL " + name + ": " + ex); }
    }
    private static Register r(int i) { return Register.integer(i); }
    private static Register f(int i) { return Register.floating(i); }
    private static MemoryValue n(long x) { return MemoryValue.ofLong(x); }
    private static MemoryValue d(double x) { return MemoryValue.ofDouble(x); }
    private static SimulationConfig cfg(int stations,int buffers,int block,int lines,int hit,int miss,
            Map<Register,MemoryValue> regs,Map<Integer,MemoryValue> mem,Map<Opcode,Integer> overrides) {
        var times=new EnumMap<Opcode,Integer>(Opcode.class); times.putAll(SimulationConfig.defaults().latencies()); times.putAll(overrides);
        return new SimulationConfig(stations,stations,stations,stations,times,
                new MemoryConfig(256,block*lines,block,hit,miss,buffers,buffers),regs,mem);
    }
    private static SimulationConfig standard() { return cfg(3,3,16,4,1,3,Map.of(),Map.of(),Map.of()); }
    private static Program parse(String source) { return new InstructionParser().parse(source,context); }
    private static void tag(Long id, String name, Map<Long,String> active) {
        if(id!=null) check(active.containsKey(id) && Objects.equals(active.get(id),name), "Dangling or wrong producer tag " + id + "/" + name);
        else check(name==null,"Tag without producer");
    }
    private static void operand(SimulationState.OperandView v, Map<Long,String> active) {
        if(v==null)return;
        tag(v.producerId(),v.tag(),active);
        check((v.value()==null)==(v.producerId()!=null),"Operand must have value XOR pending producer");
    }
    private static void inspect(TomasuloEngine e, SimulationConfig c) {
        var s=e.getState(); long cycle=s.cycle();
        check(cycle==e.getCurrentCycle(),"Clock mismatch");
        check(s.integerRegisters().size()==32 && s.floatingRegisters().size()==32,"Register count");
        check(e.getRegisterValue(r(0)).asLong()==0,"R0 changed");
        check(s.stations().size()==c.addStationCount()+c.mulStationCount()+c.integerStationCount(),"Station count");
        check(s.loadBuffers().size()<=c.memoryConfig().loadBufferCount() && s.storeBuffers().size()<=c.memoryConfig().storeBufferCount(),"Buffer capacity");
        check(s.cacheLines().size()<=c.memoryConfig().cacheLineCount(),"Cache capacity");
        var active=new HashMap<Long,String>(); var names=new HashSet<String>();
        for(var st:s.stations()) {
            check(names.add(st.name()),"Duplicate station"); check(st.remainingCycles()>=0,"Negative latency");
            if(st.instructionId()!=null) {check(active.put(st.instructionId(),st.name())==null,"Duplicate active ID"); check(!st.status().equals("FREE"),"Busy station marked free");}
            else check(st.status().equals("FREE"),"Empty station not free");
        }
        var buffers=new ArrayList<MemorySystem.BufferEntry>(); buffers.addAll(s.loadBuffers()); buffers.addAll(s.storeBuffers());
        for(var b:buffers) {check(names.add(b.slot()),"Duplicate buffer slot");check(active.put(b.sequence(),b.slot())==null,"Duplicate active memory ID");}
        var executing=buffers.stream().filter(b->b.state()==MemorySystem.State.EXECUTING).toList();
        check(executing.size()<=2,"More than two memory operations active");
        if(executing.size()==2){
            // Clarification 2.2: they may share a cache block, but never a byte (that would be an address clash
            // between a load/store pair or two stores).
            var a=executing.get(0);var b=executing.get(1);
            int aEnd=a.address()+a.instruction().getOpcode().memoryBytes(), bEnd=b.address()+b.instruction().getOpcode().memoryBytes();
            boolean bothLoads=a.instruction().isLoad() && b.instruction().isLoad();
            check(bothLoads || aEnd<=b.address() || bEnd<=a.address(),"Concurrent clashing memory accesses");
        }
        for(var st:s.stations()){operand(st.first(),active);operand(st.second(),active);}
        for(var m:s.memoryDependencies()){operand(m.base(),active);operand(m.storeData(),active);check(active.containsKey(m.id()),"Memory dependency without buffer");}
        for(var v:s.integerRegisters())tag(v.producerId(),v.qi(),active);
        for(var v:s.floatingRegisters())tag(v.producerId(),v.qi(),active);
        var ids=new HashSet<Long>(); var issues=new HashSet<Long>();var writes=new HashSet<Long>();
        long lastIssue=0; SimulationState.InstructionView oldestReady=null;
        for(var i:s.instructions()) {
            check(ids.add(i.id()),"Duplicate instruction ID");
            if(i.issueCycle()>0){check(issues.add(i.issueCycle()),"Multiple issues in cycle");check(i.issueCycle()>lastIssue && i.issueCycle()<=cycle,"Issue order");lastIssue=i.issueCycle();}
            if(i.executionStart()>0)check(i.executionStart()>i.issueCycle() && i.executionStart()<=cycle,"Execution start order");
            if(i.executionEnd()>0)check(i.executionEnd()>=i.executionStart() && i.executionEnd()<=cycle,"Execution end order");
            if(i.executionEnd()>0 && !i.instruction().isMemory())
                check(i.executionEnd()-i.executionStart()+1==c.latency(i.instruction().getOpcode()),"Configured arithmetic/branch execution latency violated");
            // Stores write back the cycle after their EX ends, without using the CDB.
            // A branch has no write-back: it decides (completes) one cycle after its EX ends.
            boolean noCdb=i.instruction().isStore() || i.instruction().isBranch();
            if(i.instruction().isStore())check(i.writeResultCycle()<0 || (i.executionEnd()>0 && i.writeResultCycle()==i.executionEnd()+1),"Store write-back timing");
            if(i.instruction().isBranch())check(i.writeResultCycle()<0,"A branch must not write back");
            if(i.instruction().isBranch() && i.status().equals("COMPLETED"))check(i.completionCycle()==i.executionEnd()+1,"Branch decision must follow its EX by one cycle");
            if(i.writeResultCycle()>0 && !noCdb){check(writes.add(i.writeResultCycle()),"Multiple CDB writes");check(i.writeResultCycle()>i.executionEnd() && i.writeResultCycle()<=cycle,"Writeback timing");}
            if(i.status().equals("FLUSHED"))check(i.executionStart()<0 && i.writeResultCycle()<0 && !active.containsKey(i.id()),"Wrong path executed or leaked");
            if(i.status().equals("COMPLETED"))check(!active.containsKey(i.id()) && i.completionCycle()<=cycle,"Completed instruction still active");
            if(i.writeResultCycle()==cycle && cycle>0 && !noCdb)check(s.broadcast()!=null && s.broadcast().id()==i.id(),"CDB snapshot mismatch");
            if(!noCdb && i.executionEnd()>0 && i.executionEnd()<cycle && (i.writeResultCycle()==cycle || i.status().equals("WAITING_CDB")))
                if(oldestReady==null || i.id()<oldestReady.id())oldestReady=i;
        }
        if(oldestReady!=null)check(s.broadcast()!=null && s.broadcast().id()==oldestReady.id(),"Oldest eligible CDB result not selected");
        check(s.branchCounters().values().stream().allMatch(x->x>=0 && x<=3),"Predictor counter out of range");
        var bs=s.branchStatistics();check(bs.correctPredictions()+bs.incorrectPredictions()==bs.totalBranches(),"Branch counters inconsistent");
        var cs=s.cacheStatistics();check(cs.accesses()>=0 && cs.hits()>=0 && cs.misses()>=0,"Negative cache count");
        var blocks=new HashSet<Integer>();
        for(var line:s.cacheLines()) {
            check(blocks.add(line.blockNumber()),"Duplicate cached block");
            byte[] raw=e.getMemoryBytes(line.startAddress(),line.bytes().size());
            for(int j=0;j<raw.length;j++)check(Byte.toUnsignedInt(raw[j])==line.bytes().get(j),"Cache/main memory disagreement");
        }
    }
    private static TomasuloEngine execute(Program p, SimulationConfig c) {
        var e=new TomasuloEngine();e.initialize(p,c);inspect(e,c);
        while(!e.isFinished() && e.getCurrentCycle()<5000){e.nextCycle();inspect(e,c);}
        check(e.isFinished(),"Cycle limit / deadlock");var s=e.getState();
        check(s.instructionQueue().isEmpty() && s.loadBuffers().isEmpty() && s.storeBuffers().isEmpty() && s.memoryDependencies().isEmpty(),"Unreleased resources");
        check(s.stations().stream().allMatch(x->x.status().equals("FREE")),"Station leak");
        check(s.integerRegisters().stream().allMatch(x->x.producerId()==null) && s.floatingRegisters().stream().allMatch(x->x.producerId()==null),"Register tag leak");
        return e;
    }
    // Independent architectural reference: no Operations, MemorySystem, cache or engine scheduling.
    private static void compare(String source,SimulationConfig c) {
        Program p=parse(source); long[] ir=new long[32];double[] fp=new double[32];byte[] memory=new byte[c.memoryConfig().memorySizeBytes()];
        c.initialRegisters().forEach((k,v)->{if(k.isInteger())ir[k.number()]=v.asLong();else fp[k.number()]=v.asDouble();});
        c.initialMemory().forEach((a,v)->System.arraycopy(v.toBytes(),0,memory,a,v.byteCount()));
        int pc=0,count=0,branches=0,correct=0;int predictor=3;List<Integer> order=new ArrayList<>();
        while(pc<p.size()) {
            check(++count<5000,"Reference exceeded instruction limit");var i=p.get(pc);order.add(pc);int next=pc+1;
            var op=i.getOpcode();var dest=i.getDestination();
            if(i.isMemory()) {
                int addr=Math.toIntExact(ir[i.getBaseRegister().number()]+i.getOffset());var bb=ByteBuffer.wrap(memory);int k=i.isStore()?i.getStoreValueRegister().number():dest.number();
                switch(op){case LW->{if(k!=0)ir[k]=bb.getInt(addr);}case LD->{if(k!=0)ir[k]=bb.getLong(addr);}case L_S->fp[k]=bb.getFloat(addr);case L_D->fp[k]=bb.getDouble(addr);case SW->bb.putInt(addr,(int)ir[k]);case SD->bb.putLong(addr,ir[k]);case S_S->bb.putFloat(addr,(float)fp[k]);case S_D->bb.putDouble(addr,fp[k]);default->throw new AssertionError(op);}
            }else if(i.isBranch()){
                long a=ir[i.getSource1().number()], b=i.getSource2()==null?0:ir[i.getSource2().number()];boolean taken=switch(op){case BEQ,BEQZ->a==b;case BNE,BNEZ->a!=b;default->throw new AssertionError(op);};
                branches++;if((predictor>=2)==taken)correct++;predictor=simulator.operations.BranchPredictor.next(predictor,taken);if(taken)next=i.getBranchTarget();
            }else if(op.isIntegerArithmetic()){
                long a=i.getSource1()==null?0:ir[i.getSource1().number()];
                long b=i.getSource2()==null?0:ir[i.getSource2().number()];
                long imm=op.isIntegerImmediate()?i.getImmediate():0;
                long result=switch(op){
                    case ADDI->a+imm;case SUBI->a-imm;case DADD->a+b;case DSUB->a-b;case DMUL->a*b;case DDIV->b==0?0:a/b;
                    case AND->a&b;case OR->a|b;case XOR->a^b;case NOR->~(a|b);
                    case ANDI->a&imm;case ORI->a|imm;case XORI->a^imm;
                    case SLT->a<b?1:0;case SLTU->Long.compareUnsigned(a,b)<0?1:0;
                    case SLTI->a<imm?1:0;case SLTIU->Long.compareUnsigned(a,imm)<0?1:0;
                    case DSLL->a<<imm;case DSRL->a>>>imm;case DSRA->a>>imm;
                    case DSLLV->a<<b;case DSRLV->a>>>b;case DSRAV->a>>b;case LUI->imm<<16;
                    default->throw new AssertionError(op);
                };if(dest.number()!=0)ir[dest.number()]=result;
            }else{
                double a=fp[i.getSource1().number()],b=fp[i.getSource2().number()];float x=(float)a,y=(float)b;
                fp[dest.number()]=switch(op){case ADD_D->a+b;case SUB_D->a-b;case MUL_D->a*b;case DIV_D->a/b;case ADD_S->x+y;case SUB_S->x-y;case MUL_S->x*y;case DIV_S->x/y;default->throw new AssertionError(op);};
            }pc=next;
        }
        var e=execute(p,c);var s=e.getState();
        for(int j=0;j<32;j++){check(e.getRegisterValue(r(j)).asLong()==ir[j],"R"+j+" expected "+ir[j]+" got "+e.getRegisterValue(r(j)));check(Double.compare(e.getRegisterValue(f(j)).asDouble(),fp[j])==0,"F"+j+" expected "+fp[j]+" got "+e.getRegisterValue(f(j)));}
        check(Arrays.equals(memory,e.getMemoryBytes(0,memory.length)),"Full memory differs from reference");
        check(s.completedInstructions()==count,"Instruction count mismatch");
        check(s.instructions().stream().filter(i->i.status().equals("COMPLETED")).map(i->i.instruction().getIndex()).toList().equals(order),"Architectural instruction path differs");
        check(s.branchStatistics().totalBranches()==branches && s.branchStatistics().correctPredictions()==correct,"Branch prediction differs from reference");
        for(int state:s.branchCounters().values())check(state==predictor,"Predictor final state mismatch");
    }
    private static void rejects(Runnable action) {try{action.run();}catch(IllegalArgumentException|IllegalStateException expected){checks++;return;}throw new AssertionError("Expected rejection");}
    private static void randomCase(int seed) {
        Random rng=new Random(seed);var regs=new HashMap<Register,MemoryValue>();var mem=new HashMap<Integer,MemoryValue>();
        for(int i=1;i<8;i++){regs.put(r(i),n(rng.nextInt(101)-50));regs.put(f(i),d(rng.nextInt(21)-10));}regs.put(f(0),d(2));
        for(int i=0;i<128;i+=8)mem.put(i,n(rng.nextLong()));
        StringBuilder p=new StringBuilder();String[] ops={"ADD.D","SUB.D","MUL.D","DIV.D","ADD.S","SUB.S","MUL.S","DIV.S"};
        for(int i=0;i<35;i++) {
            int a=1+rng.nextInt(7),b=1+rng.nextInt(7),z=1+rng.nextInt(7),addr=rng.nextInt(16)*8;
            switch(rng.nextInt(13)){
                case 0->p.append("ADDI R%d,R%d,#%d\n".formatted(a,b,rng.nextInt(31)-15));
                case 1->p.append("SUBI R%d,R%d,#%d\n".formatted(a,b,rng.nextInt(31)-15));
                case 2->p.append("LD R%d,%d(R0)\n".formatted(a,addr));
                case 3->p.append("SD R%d,%d(R0)\n".formatted(a,addr));
                case 4->p.append("LW R%d,%d(R0)\n".formatted(a,addr+4));
                case 5->p.append("SW R%d,%d(R0)\n".formatted(a,addr+4));
                case 6->p.append("L.D F%d,%d(R0)\n".formatted(a,addr));
                case 7->p.append("S.D F%d,%d(R0)\n".formatted(a,addr));
                case 10->p.append("%s R%d,R%d,R%d\n".formatted(new String[]{"DADD","DSUB","DMUL","DDIV","AND","OR","XOR","NOR","SLT","SLTU","DSLLV","DSRLV","DSRAV"}[rng.nextInt(13)],a,b,z));
                case 11->p.append("%s R%d,R%d,#%d\n".formatted(new String[]{"ANDI","ORI","XORI","SLTI","SLTIU","DSLL","DSRL","DSRA"}[rng.nextInt(8)],a,b,rng.nextInt(64)));
                case 12->p.append("LUI R%d,#%d\n".formatted(a,rng.nextInt(65536)-32768));
                case 8->p.append("BNE R%d,R%d,T%d\nADDI R%d,R0,#99\nT%d: ADDI R0,R0,#1\n".formatted(a,b,i,z,i));
                default->p.append("%s F%d,F%d,F%d\n".formatted(ops[rng.nextInt(ops.length)],a,b,z));
            }
        }
        compare(p.toString(),cfg(1+rng.nextInt(4),1+rng.nextInt(4),8<<rng.nextInt(2),1+rng.nextInt(4),1+rng.nextInt(3),rng.nextInt(7),regs,mem,Map.of(Opcode.BNE,1+rng.nextInt(6))));
    }
    public static void main(String[] args) {
        test("empty program and finished clock",()->{var p=new Program("empty",List.of(),Map.of(),List.of());var e=execute(p,standard());check(e.getCurrentCycle()==0,"Empty program clock");e.nextCycle();check(e.getCurrentCycle()==0,"Finished engine advanced");});
        test("uninitialized API and invalid config",()->{var e=new TomasuloEngine();rejects(e::nextCycle);rejects(e::reset);rejects(e::getState);rejects(()->cfg(0,1,16,1,1,0,Map.of(),Map.of(),Map.of()));rejects(()->cfg(1,1,16,1,1,0,Map.of(r(0),n(1)),Map.of(),Map.of()));rejects(()->cfg(1,1,16,1,1,0,Map.of(f(1),n(1)),Map.of(),Map.of()));rejects(()->cfg(1,1,16,1,1,0,Map.of(),Map.of(0,n(1),4,n(2)),Map.of()));rejects(()->cfg(1,1,16,1,1,0,Map.of(),Map.of(252,n(1)),Map.of()));rejects(()->cfg(1,1,16,1,1,0,Map.of(),Map.of(),Map.of(Opcode.ADDI,0)));});
        test("integer overflow, negative immediates, R0, R31",()->compare("ADDI R1,R1,#1\nSUBI R2,R2,#1\nADDI R0,R1,#7\nADDI R31,R0,#-5\nSUBI R31,R31,#-9\nLD R0,0(R0)",cfg(2,2,16,2,1,0,Map.of(r(1),n(Long.MAX_VALUE),r(2),n(Long.MIN_VALUE)),Map.of(0,n(99)),Map.of())));
        test("IEEE floating point, mixed precision, signed zero and divide by zero",()->compare("DIV.D F3,F1,F0\nDIV.S F4,F0,F0\nMUL.D F5,F2,F1\nADD.S F6,F7,F1\nSUB.D F31,F6,F1\nS.S F5,0(R0)\nL.S F8,0(R0)\nS.D F3,8(R0)\nL.D F9,8(R0)",cfg(3,3,16,2,1,3,Map.of(f(1),d(1),f(2),d(-0.0),f(7),d(16777216)),Map.of(),Map.of())));
        test("unaligned cross-block accesses, negative offset, last byte, overlapping stores",()->compare("ADDI R1,R0,#16\nLD R2,-13(R1)\nSD R2,7(R0)\nSW R2,10(R0)\nLW R3,10(R0)\nLD R4,7(R0)\nSD R4,248(R0)\nLD R31,248(R0)",cfg(3,3,4,2,2,5,Map.of(),Map.of(0,n(0x123456789abcdef0L),8,n(0xfedcba9876543210L)),Map.of())));
        test("cache eviction and zero miss penalty",()->{var c=cfg(1,1,8,1,1,0,Map.of(),Map.of(0,n(3),8,n(5)),Map.of());var e=execute(parse("LD R1,0(R0)\nLD R2,8(R0)\nLD R3,0(R0)\nLD R4,0(R0)"),c);var s=e.getState().cacheStatistics();check(s.accesses()==4&&s.hits()==1&&s.misses()==3,"Eviction statistics");});
        test("invalid actual addresses rejected",()->{for(String p:List.of("LD R1,-1(R0)","LD R1,249(R0)","LD R1,1(R2)"))rejects(()->execute(parse(p),cfg(1,1,16,1,1,2,Map.of(r(2),n(Long.MAX_VALUE)),Map.of(),Map.of())));});
        test("all branch opcodes and outcomes; adjacent branches; end label",()->compare("ADDI R1,R0,#1\nBEQ R1,R0,A\nBNE R1,R0,A\nADDI R3,R0,#99\nA: BEQZ R1,B\nBNEZ R1,B\nADDI R3,R0,#88\nB: BEQ R0,R0,C\nADDI R3,R0,#77\nC: BNE R0,R0,END\nBNEZ R0,END\nBEQZ R0,END\nADDI R3,R0,#66\nEND:",cfg(4,4,16,2,1,4,Map.of(),Map.of(),Map.of(Opcode.BEQ,5,Opcode.BNE,4,Opcode.BEQZ,3,Opcode.BNEZ,6))));
        test("nested loops and predictor saturation",()->compare("ADDI R1,R0,#3\nOUTER: ADDI R2,R0,#5\nINNER: ADDI R3,R3,#1\nSUBI R2,R2,#1\nBNEZ R2,INNER\nSUBI R1,R1,#1\nBNEZ R1,OUTER",cfg(2,2,16,2,1,3,Map.of(),Map.of(),Map.of(Opcode.BNEZ,5))));
        test("wrong-path invalid address, multiple renames and store cancellation",()->compare("DIV.D F2,F4,F6\nBNEZ R0,WRONG\nADD.D F3,F2,F6\nLD R2,0(R0)\nBEQ R0,R0,END\nWRONG: ADD.D F2,F4,F4\nADD.D F2,F6,F6\nSD R0,0(R0)\nLD R1,-8(R0)\nEND:",cfg(5,5,16,3,1,3,Map.of(f(4),d(50),f(6),d(10)),Map.of(0,n(123)),Map.of(Opcode.BNEZ,8))));
        test("reset mid-flight and repeatability, immutable snapshots",()->{var c=cfg(2,2,16,2,1,3,Map.of(f(1),d(6)),Map.of(0,d(2)),Map.of());var p=parse("L.D F2,0(R0)\nDIV.D F3,F1,F2\nS.D F3,8(R0)");var e=new TomasuloEngine();e.initialize(p,c);var initial=e.getState();for(int j=0;j<4;j++)e.nextCycle();e.reset();check(e.getState().cycle()==0&&e.getState().cacheLines().isEmpty(),"Reset cache/clock");check(initial.instructions().size()==1&&initial.cycle()==0,"Snapshot mutated");while(!e.isFinished())e.nextCycle();long cycles=e.getCurrentCycle();var expected=e.getMemoryBytes(0,256);e.reset();while(!e.isFinished())e.nextCycle();check(cycles==e.getCurrentCycle()&&Arrays.equals(expected,e.getMemoryBytes(0,256)),"Non-deterministic reset");});
        for(int seed=0;seed<100;seed++){final int id=seed;test("random differential seed "+id,()->randomCase(id));}
        System.out.printf("EDGE SUMMARY: %d passed, %d failed, %,d assertions%n",passed,failed,checks);
        if(failed>0)throw new AssertionError(failed+" edge cases failed");
    }
}
