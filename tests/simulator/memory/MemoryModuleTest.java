package simulator.memory;

import java.util.Arrays;
import java.util.List;
import java.util.Random;

import simulator.model.Instruction;
import simulator.model.Opcode;
import simulator.model.Program;
import simulator.parser.InstructionParser;

/** Standalone behavioral tests: no JUnit, Maven, JavaFX, or network dependencies. */
public final class MemoryModuleTest {
    private static int checks;
    private static int suites;

    public static void main(String[] args) {
        run("configuration and byte ranges", MemoryModuleTest::configurationAndRanges);
        run("integer and IEEE-754 byte representations", MemoryModuleTest::valueRepresentations);
        run("cold cache, block hits, timing, and LRU", MemoryModuleTest::cacheHitsAndReplacement);
        run("write-through, write-allocate, and partial last block", MemoryModuleTest::cacheWrites);
        run("cross-block accesses with a one-line cache", MemoryModuleTest::crossBlockAccess);
        run("exact cycle timing and delayed store writes", MemoryModuleTest::cycleTiming);
        run("all eight load/store opcodes through the parser", MemoryModuleTest::allOpcodes);
        run("buffer capacity, CDB retention, and slot reuse", MemoryModuleTest::bufferLifecycle);
        run("RAW overlap and independent access bypass", MemoryModuleTest::rawHazard);
        run("unknown older store addresses", MemoryModuleTest::unknownStoreAddress);
        run("WAR and completed-load values", MemoryModuleTest::warHazard);
        run("stores stay in program order", MemoryModuleTest::wawHazard);
        run("independent loads can execute out of order", MemoryModuleTest::loadBypass);
        run("store authorization and branch flush", MemoryModuleTest::flushAndAuthorization);
        run("operand validation and reset", MemoryModuleTest::validationAndReset);
        run("random cache accesses against a byte-array oracle", MemoryModuleTest::randomCacheTrace);
        run("out-of-order memory trace against sequential execution", MemoryModuleTest::randomBufferTrace);
        System.out.println("PASS: " + suites + " suites, " + checks + " checks");
    }

    private static void configurationAndRanges() {
        rejects(IllegalArgumentException.class, () -> new MemoryConfig(0, 8, 8, 1, 0, 1, 1));
        rejects(IllegalArgumentException.class, () -> new MemoryConfig(64, 10, 8, 1, 0, 1, 1));
        rejects(IllegalArgumentException.class, () -> new MemoryConfig(64, 8, 0, 1, 0, 1, 1));
        rejects(IllegalArgumentException.class, () -> new MemoryConfig(64, 8, 8, 0, 0, 1, 1));
        rejects(IllegalArgumentException.class, () -> new MemoryConfig(64, 8, 8, 1, -1, 1, 1));
        rejects(IllegalArgumentException.class, () -> new MemoryConfig(64, 8, 8, 1, 0, 0, 1));
        rejects(IllegalArgumentException.class, () -> new MemoryConfig(64, 8, 8, 1, 0, 1, 0));
        Memory memory = new Memory(9);
        equal(new byte[9], memory.readBytes(0, 9));
        memory.writeBytes(5, MemoryValue.ofInt(0x12345678).toBytes());
        equal(new byte[] {0x12, 0x34, 0x56, 0x78}, memory.readBytes(5, 4));
        rejects(IllegalArgumentException.class, () -> memory.writeBytes(7, new byte[4]));
        equal(new byte[] {0x12, 0x34, 0x56, 0x78}, memory.readBytes(5, 4));
        rejects(IllegalArgumentException.class, () -> memory.readBytes(-1, 4));
        rejects(IllegalArgumentException.class, () -> memory.readBytes(Integer.MAX_VALUE, 4));
        rejects(IllegalArgumentException.class, () -> memory.readBytes(0, 0));
        byte[] copy = memory.readBytes(5, 4);
        copy[0] = 0;
        equal(0x12, Byte.toUnsignedInt(memory.readBytes(5, 1)[0]));
    }

    private static void valueRepresentations() {
        equal(-1, MemoryValue.fromBytes(Opcode.LW, MemoryValue.ofInt(-1).toBytes()).asLong());
        long large = 0x7fff_ffff_ffff_fff1L; // Too large to preserve by converting through double.
        equal(large, MemoryValue.fromBytes(Opcode.LD, MemoryValue.ofLong(large).toBytes()).asLong());
        equal(Long.MIN_VALUE, MemoryValue.fromBytes(Opcode.LD, MemoryValue.ofLong(Long.MIN_VALUE).toBytes()).asLong());
        equal(new byte[] {1, 2, 3, 4}, MemoryValue.ofInt(0x01020304).toBytes());
        MemoryValue single = MemoryValue.fromBytes(Opcode.L_S, MemoryValue.ofFloat(1.1f).toBytes());
        check(single.asDouble() == (double) 1.1f, "L.S preserves single-precision rounding");
        MemoryValue doubleValue = MemoryValue.fromBytes(Opcode.L_D, MemoryValue.ofDouble(-123.25).toBytes());
        check(doubleValue.asDouble() == -123.25, "L.D decodes a double");
        equal(0x8000_0000L, MemoryValue.ofFloat(-0.0f).rawBits());
        equal(Long.MIN_VALUE, MemoryValue.ofDouble(-0.0).rawBits());
        long nan = 0x7ff8_0000_0000_0012L;
        MemoryValue rawNan = MemoryValue.fromBytes(Opcode.L_D, MemoryValue.ofLong(nan).toBytes());
        check(Double.isNaN(rawNan.asDouble()), "NaN remains a floating value");
        equal(nan, rawNan.rawBits());
        check(Double.isInfinite(MemoryValue.ofDouble(Double.POSITIVE_INFINITY).asDouble()), "Infinity survives");
        rejects(IllegalStateException.class, () -> single.asLong());
        rejects(IllegalStateException.class, () -> MemoryValue.ofInt(1).asDouble());
        rejects(IllegalArgumentException.class, () -> MemoryValue.fromBytes(Opcode.ADDI, new byte[4]));
        rejects(IllegalArgumentException.class, () -> MemoryValue.fromBytes(Opcode.LD, new byte[4]));
    }

    private static void cacheHitsAndReplacement() {
        MemoryConfig config = new MemoryConfig(64, 16, 8, 2, 5, 2, 2);
        DataCache cache = new DataCache(new Memory(64), config);
        check(cache.getLines().isEmpty(), "Cache starts empty");
        timing(cache.preview(0, 4), 0, 1, 7);
        equal(0, cache.getStatistics().accesses());
        check(cache.getLines().isEmpty(), "A timing preview does not fill the cache");
        timing(cache.readBytes(0, 4).timing(), 0, 1, 7);
        timing(cache.readBytes(4, 4).timing(), 1, 0, 2); // Same block, different word.
        cache.readBytes(8, 4);
        cache.readBytes(0, 4); // Block 0 is now more recent than block 1.
        cache.getLines(); // Displaying cache contents must not alter replacement order.
        cache.preview(8, 4);
        cache.readBytes(16, 4);
        check(cache.getLines().stream().noneMatch(line -> line.blockNumber() == 1), "LRU block was evicted");
        timing(cache.readBytes(8, 4).timing(), 0, 1, 7);
        equal(6, cache.getStatistics().accesses());
        equal(2, cache.getStatistics().hits());
        equal(4, cache.getStatistics().misses());
        check(cache.getStatistics().hitRate() == 2.0 / 6.0, "Hit rate is per access");
        rejects(UnsupportedOperationException.class, () -> cache.getLines().clear());
        rejects(UnsupportedOperationException.class, () -> cache.getLines().get(0).bytes().set(0, 1));
    }

    private static void cacheWrites() {
        Memory memory = new Memory(19);
        DataCache cache = new DataCache(memory, new MemoryConfig(19, 8, 8, 1, 3, 1, 1));
        byte[] stored = MemoryValue.ofInt(0x10203040).toBytes();
        timing(cache.writeBytes(4, stored), 0, 1, 4);
        equal(stored, memory.readBytes(4, 4));
        timing(cache.readBytes(4, 4).timing(), 1, 0, 1);
        equal(new byte[4], cache.readBytes(0, 4).data()); // Other bytes were not overwritten.
        cache.readBytes(8, 4); // Evict the modified block.
        equal(stored, cache.readBytes(4, 4).data()); // Write-through preserved its contents.
        timing(cache.writeBytes(16, new byte[] {9, 8, 7}), 0, 1, 4);
        equal(new byte[] {9, 8, 7}, cache.readBytes(16, 3).data());
        equal(3, cache.getLines().get(0).bytes().size());
        DataCache.Statistics before = cache.getStatistics();
        rejects(IllegalArgumentException.class, () -> cache.writeBytes(18, new byte[4]));
        check(before.equals(cache.getStatistics()), "Invalid access does not count or write partially");
        equal(new byte[] {9, 8, 7}, memory.readBytes(16, 3));
        cache.clear();
        check(cache.getLines().isEmpty(), "Clearing returns the cache to cold state");
        equal(0, cache.getStatistics().accesses());
        equal(stored, memory.readBytes(4, 4));
    }

    private static void crossBlockAccess() {
        Memory memory = new Memory(32);
        DataCache cache = new DataCache(memory, new MemoryConfig(32, 4, 4, 2, 5, 1, 1));
        byte[] bytes = MemoryValue.ofLong(0x0102030405060708L).toBytes();
        timing(cache.writeBytes(1, bytes), 0, 3, 7); // Touches blocks 0, 1, 2: one access, one hit latency + one penalty.
        equal(bytes, memory.readBytes(1, 8));
        // Block 2 is initially resident, but will be evicted while reading blocks 0 and 1.
        timing(cache.preview(1, 8), 0, 3, 7);
        DataCache.ReadResult result = cache.readBytes(1, 8);
        equal(bytes, result.data());
        timing(result.timing(), 0, 3, 7);
        byte[] returned = result.data();
        returned[0] = 0;
        equal(bytes, result.data());
        equal(2, cache.getStatistics().accesses());
        equal(2, cache.getStatistics().misses());   // one miss per access, not per block
        // Non-power-of-two blocks are supported because mapping uses division and remainder.
        DataCache oddBlocks = new DataCache(memory, new MemoryConfig(32, 6, 3, 1, 0, 1, 1));
        equal(bytes, oddBlocks.readBytes(1, 8).data());
    }

    private static void cycleTiming() {
        MemorySystem system = system(2, 3, 2, 2);
        issue(system, 0, "SW R1, 0(R0)", 0);
        system.resolveStoreValue(0, MemoryValue.ofInt(42));
        system.authorizeStore(0);
        for (int cycle = 1; cycle < 5; cycle++) {
            check(system.tick().isEmpty(), "Miss is not finished early");
            equal(new byte[4], system.getMemoryBytes(0, 4));
            check(system.getCacheLines().isEmpty(), "Unfinished access has not filled cache");
        }
        MemorySystem.Completion store = system.tick().get(0);
        equal(5, store.cycle());
        timing(store.timing(), 0, 1, 5);
        check(system.getStoreBuffers().isEmpty(), "Completed store frees its slot");
        issue(system, 1, "LW R2, 0(R0)", 0);
        check(system.tick().isEmpty(), "Two-cycle hit takes two cycles");
        MemorySystem.Completion load = system.tick().get(0);
        equal(7, load.cycle());
        equal(42, load.value().asLong());
        timing(load.timing(), 1, 0, 2);
        equal(0, system.getBuffer(1).remainingCycles());
    }

    private static void allOpcodes() {
        String[] stores = {"SW R1, 0(R0)", "SD R1, 0(R0)", "S.S F1, 0(R0)", "S.D F1, 0(R0)"};
        String[] loads = {"LW R2, 0(R0)", "LD R2, 0(R0)", "L.S F2, 0(R0)", "L.D F2, 0(R0)"};
        MemoryValue[] values = {MemoryValue.ofInt(-7), MemoryValue.ofLong(0x7fff_ffff_ffff_fff1L),
                MemoryValue.ofFloat(-3.5f), MemoryValue.ofDouble(Math.PI)};
        for (int i = 0; i < stores.length; i++) {
            MemorySystem system = system(1, 2, 1, 1);
            issue(system, 0, stores[i], 3); // Exercise unaligned accesses too.
            system.resolveStoreValue(0, values[i]);
            system.authorizeStore(0);
            complete(system, 0);
            issue(system, 1, loads[i], 3);
            MemorySystem.Completion load = complete(system, 1);
            check(values[i].equals(load.value()), "Round trip for " + loads[i]);
            equal(values[i].toBytes(), system.getMemoryBytes(3, values[i].byteCount()));
            system.releaseLoad(1);
            check(!system.hasPendingRequests(), "No pending buffer after write-back");
        }
    }

    private static void bufferLifecycle() {
        MemorySystem system = system(1, 0, 1, 1);
        issue(system, 0, "LW R1, 0(R0)", 0);
        check(!system.issue(1, instruction("LW R2, 0(R0)")), "Full load buffer stalls issue");
        complete(system, 0);
        check(system.getBuffer(0).state() == MemorySystem.State.READY, "Load waits for the CDB");
        check(!system.issue(1, instruction("LW R2, 0(R0)")), "READY buffer is still occupied");
        check(system.tick().isEmpty(), "Completion event is not repeated");
        // A full load buffer does not use up the independent store-buffer capacity.
        issue(system, 1, "SW R2, 16(R0)", 0);
        check(!system.issue(2, instruction("SW R2, 0(R0)")), "Full store buffer stalls issue");
        system.releaseLoad(0);
        issue(system, 2, "LW R2, 8(R0)", 0);
        check(system.getBuffer(2).slot().equals("L1"), "Freed physical slot is reused");
        equal(2, system.getBuffer(2).sequence());
        rejects(IllegalStateException.class, () -> system.releaseLoad(2));
        rejects(IllegalArgumentException.class, () -> system.issue(2, instruction("LW R2, 0(R0)")));
    }

    private static void rawHazard() {
        MemorySystem system = system(1, 0, 2, 1);
        issue(system, 0, "SW R1, 4(R0)", 0); // Store data is not ready yet.
        system.authorizeStore(0);
        issue(system, 1, "LD R2, 0(R0)", 0); // Overlaps store, despite a different start address.
        issue(system, 2, "LW R3, 16(R0)", 0);
        check(system.getBuffer(1).waitingReason().contains("Address clash"), "Overlapping load stalls");
        MemorySystem.Completion independent = system.tick().get(0);
        equal(2, independent.sequence());
        check(system.tick().isEmpty(), "RAW load cannot read stale backing memory");
        system.resolveStoreValue(0, MemoryValue.ofInt(0x01020304));
        equal(0, system.tick().get(0).sequence());
        MemorySystem.Completion dependent = system.tick().get(0);
        equal(1, dependent.sequence());
        equal(0x01020304L, dependent.value().asLong());
    }

    private static void unknownStoreAddress() {
        MemorySystem system = system(1, 0, 1, 1);
        check(system.issue(0, instruction("SW R1, 0(R0)")), "Store issued without a known base");
        issue(system, 1, "LW R2, 0(R0)", 0);
        check(system.getBuffer(1).waitingReason().contains("older address"), "Unknown older store blocks load");
        check(system.tick().isEmpty(), "No guessing around an unknown store address");
        system.resolveAddress(0, 32); // Once known to be disjoint, no need to wait for its data.
        equal(1, system.tick().get(0).sequence());
    }

    private static void warHazard() {
        MemorySystem system = system(1, 0, 1, 1);
        system.preload(0, MemoryValue.ofInt(7));
        check(system.issue(0, instruction("LW R1, 0(R0)")), "Older load is waiting for its base");
        issue(system, 1, "SW R2, 0(R0)", 0);
        system.resolveStoreValue(1, MemoryValue.ofInt(99));
        system.authorizeStore(1);
        check(system.tick().isEmpty(), "Younger store waits for unknown older load address");
        system.resolveAddress(0, 0);
        MemorySystem.Completion load = system.tick().get(0);
        equal(7, load.value().asLong());
        // The read is finished even if its register write-back has not won the CDB yet.
        equal(1, system.tick().get(0).sequence());
        equal(7, system.getBuffer(0).loadResult().asLong());
        equal(MemoryValue.ofInt(99).toBytes(), system.getMemoryBytes(0, 4));
    }

    private static void wawHazard() {
        MemorySystem system = system(1, 0, 1, 2);
        issue(system, 0, "SW R1, 0(R0)", 0);
        issue(system, 1, "SW R2, 0(R0)", 0);
        system.resolveStoreValue(1, MemoryValue.ofInt(22));
        system.authorizeStore(1);
        check(system.tick().isEmpty(), "A ready younger store cannot overtake an older store");
        system.resolveStoreValue(0, MemoryValue.ofInt(11));
        system.authorizeStore(0);
        equal(0, system.tick().get(0).sequence());
        equal(1, system.tick().get(0).sequence());
        equal(MemoryValue.ofInt(22).toBytes(), system.getMemoryBytes(0, 4));
    }

    private static void loadBypass() {
        MemorySystem system = system(1, 0, 2, 1);
        check(system.issue(0, instruction("LW R1, 0(R0)")), "Older load waits for an address");
        issue(system, 1, "LW R2, 0(R0)", 0);
        equal(1, system.tick().get(0).sequence());
        check(system.getBuffer(0).state() == MemorySystem.State.WAITING, "Older unresolved read is untouched");
    }

    private static void flushAndAuthorization() {
        MemorySystem system = system(2, 3, 2, 2);
        issue(system, 10, "SW R1, 0(R0)", 0);
        system.resolveStoreValue(10, MemoryValue.ofInt(42));
        for (int i = 0; i < 6; i++) {
            check(system.tick().isEmpty(), "Unapproved store never starts");
        }
        equal(0, system.getCacheStatistics().accesses());
        system.authorizeStore(10);
        check(system.tick().isEmpty(), "Store starts but is not finished");
        check(system.getBuffer(10).state() == MemorySystem.State.EXECUTING, "Store is executing");
        equal(1, system.flushAfter(9));
        equal(new byte[4], system.getMemoryBytes(0, 4));
        equal(0, system.getCacheStatistics().accesses());
        check(system.getCacheLines().isEmpty(), "Cancelled access does not fill cache");
        check(!system.hasPendingRequests(), "Active request was cancelled too");
        rejects(IllegalArgumentException.class, () -> system.issue(10, instruction("LW R2, 0(R0)")));
        issue(system, 11, "LW R2, 0(R0)", 0);
        MemorySystem.Completion read = complete(system, 11);
        equal(0, read.value().asLong());
        equal(1, system.flushAfter(10)); // Flush a completed load waiting for write-back.
        check(system.getLoadBuffers().isEmpty(), "Wrong-path result is removed");
        issue(system, 12, "LW R1, 0(R0)", 0);
        issue(system, 14, "SW R1, 8(R0)", 0);
        equal(1, system.flushAfter(13));
        equal(12, system.getLoadBuffers().get(0).sequence());
    }

    private static void validationAndReset() {
        MemorySystem system = system(1, 0, 2, 1);
        rejects(IllegalArgumentException.class, () -> system.issue(0, instruction("ADDI R1, R0, #1")));
        check(system.issue(0, instruction("LD R1, -8(R2)")), "Negative parsed offset accepted");
        rejects(IllegalArgumentException.class, () -> system.resolveAddress(0, 4));
        rejects(IllegalArgumentException.class, () -> system.resolveAddress(0, Long.MIN_VALUE));
        rejects(IllegalArgumentException.class, () -> system.resolveAddress(0, 135));
        system.resolveAddress(0, 16);
        equal(8, system.getBuffer(0).address());
        rejects(IllegalStateException.class, () -> system.resolveAddress(0, 16));
        rejects(IllegalArgumentException.class, () -> system.authorizeStore(0));
        rejects(IllegalStateException.class, () -> system.preload(0, MemoryValue.ofInt(3)));
        issue(system, 1, "SW R1, 0(R0)", 0);
        rejects(IllegalArgumentException.class, () -> system.resolveStoreValue(1, MemoryValue.ofFloat(1)));
        rejects(IllegalArgumentException.class, () -> system.resolveStoreValue(1, MemoryValue.ofLong(1)));
        system.resolveStoreValue(1, MemoryValue.ofInt(1));
        rejects(IllegalStateException.class, () -> system.resolveStoreValue(1, MemoryValue.ofInt(2)));
        complete(system, 0);
        rejects(IllegalStateException.class, () -> system.resolveAddress(0, 0));
        system.reset();
        equal(0, system.getCycle());
        equal(0, system.getCacheStatistics().accesses());
        check(!system.hasPendingRequests(), "Reset clears all entries");
        check(system.getCacheLines().isEmpty(), "Reset clears cached lines");
        equal(new byte[128], system.getMemoryBytes(0, 128));
        system.preload(0, MemoryValue.ofInt(55));
        issue(system, 0, "LW R1, 0(R0)", 0); // A reset starts a new dynamic-ID epoch.
        equal(55, complete(system, 0).value().asLong());
        rejects(IllegalArgumentException.class, () -> system.getBuffer(99));
    }

    private static void randomCacheTrace() {
        Random random = new Random(702);
        for (int blockSize : new int[] {1, 3, 4, 8, 16}) {
            byte[] oracle = new byte[97];
            random.nextBytes(oracle);
            Memory memory = new Memory(oracle.length);
            memory.writeBytes(0, oracle);
            DataCache cache = new DataCache(memory,
                    new MemoryConfig(oracle.length, blockSize * 2, blockSize, 2, 3, 1, 1));
            for (int operation = 0; operation < 300; operation++) {
                int length = random.nextBoolean() ? 4 : 8;
                int address = random.nextInt(oracle.length - length + 1);
                DataCache.AccessTiming predicted = cache.preview(address, length);
                if (random.nextBoolean()) {
                    byte[] bytes = new byte[length];
                    random.nextBytes(bytes);
                    check(predicted.equals(cache.writeBytes(address, bytes)), "Write timing matches preview");
                    System.arraycopy(bytes, 0, oracle, address, length);
                } else {
                    DataCache.ReadResult result = cache.readBytes(address, length);
                    check(predicted.equals(result.timing()), "Read timing matches preview");
                    equal(Arrays.copyOfRange(oracle, address, address + length), result.data());
                }
                equal(oracle, memory.readBytes(0, oracle.length));
            }
        }
    }

    private static void randomBufferTrace() {
        // Interpret in program order to obtain an independent oracle, then resolve operands late
        // and allow the module to schedule the same requests out of order with finite buffers.
        Random random = new Random(315);
        int count = 60;
        Instruction[] instructions = new Instruction[count];
        MemoryValue[] storeValues = new MemoryValue[count];
        MemoryValue[] expectedLoads = new MemoryValue[count];
        byte[] oracle = new byte[128];
        random.nextBytes(oracle);
        MemorySystem system = new MemorySystem(new MemoryConfig(128, 16, 4, 1, 2, 3, 3));
        system.preloadBytes(0, oracle);
        for (int i = 0; i < count; i++) {
            boolean store = random.nextBoolean();
            boolean wide = random.nextBoolean();
            int address = random.nextInt(25); // Many partial overlaps, not only equal addresses.
            String opcode = store ? (wide ? "SD" : "SW") : (wide ? "LD" : "LW");
            instructions[i] = instruction(opcode + " R1, " + address + "(R0)");
            if (store) {
                MemoryValue value = wide ? MemoryValue.ofLong(random.nextLong()) : MemoryValue.ofInt(random.nextInt());
                storeValues[i] = value;
                System.arraycopy(value.toBytes(), 0, oracle, address, value.byteCount());
            } else {
                expectedLoads[i] = MemoryValue.fromBytes(instructions[i].getOpcode(),
                        Arrays.copyOfRange(oracle, address, address + (wide ? 8 : 4)));
            }
        }
        long[] issuedAt = new long[count];
        Arrays.fill(issuedAt, -1);
        boolean[] addressReady = new boolean[count];
        boolean[] dataReady = new boolean[count];
        long[] completedAt = new long[count];
        Arrays.fill(completedAt, -1);
        int nextIssue = 0;
        int finished = 0;
        for (int step = 0; step < 2000 && finished < count; step++) {
            if (nextIssue < count && system.issue(nextIssue, instructions[nextIssue])) {
                issuedAt[nextIssue] = system.getCycle();
                nextIssue++;
            }
            for (int i = 0; i < nextIssue; i++) {
                if (!addressReady[i] && system.getCycle() >= issuedAt[i] + (i * 3 % 7)) {
                    system.resolveAddress(i, 0);
                    addressReady[i] = true;
                }
                if (storeValues[i] != null && !dataReady[i]
                        && system.getCycle() >= issuedAt[i] + (i * 5 % 11)) {
                    system.resolveStoreValue(i, storeValues[i]);
                    system.authorizeStore(i);
                    dataReady[i] = true;
                }
                if (completedAt[i] >= 0 && system.getCycle() >= completedAt[i] + 2) {
                    system.releaseLoad(i); // Deliberately keep results for simulated CDB contention.
                    completedAt[i] = -1;
                }
            }
            for (MemorySystem.Completion completion : system.tick()) {
                int i = (int) completion.sequence();
                if (completion.instruction().isLoad()) {
                    check(expectedLoads[i].equals(completion.value()), "Out-of-order load matches sequential execution");
                    completedAt[i] = completion.cycle();
                }
                finished++;
            }
        }
        equal(count, finished);
        equal(oracle, system.getMemoryBytes(0, oracle.length));
        for (int i = 0; i < count; i++) {
            if (completedAt[i] >= 0) {
                system.releaseLoad(i);
            }
        }
        check(!system.hasPendingRequests(), "All memory requests eventually finish and release their slots");
    }

    private static MemorySystem system(int hitLatency, int penalty, int loads, int stores) {
        return new MemorySystem(new MemoryConfig(128, 16, 8, hitLatency, penalty, loads, stores));
    }

    private static Instruction instruction(String source) {
        Program program = new InstructionParser().parse(source + "\n", "memory-test");
        return program.get(0);
    }

    private static void issue(MemorySystem system, long id, String source, long baseValue) {
        check(system.issue(id, instruction(source)), "Buffer available for " + source);
        system.resolveAddress(id, baseValue);
    }

    private static MemorySystem.Completion complete(MemorySystem system, long sequence) {
        for (int i = 0; i < 100; i++) {
            List<MemorySystem.Completion> completions = system.tick();
            for (MemorySystem.Completion completion : completions) {
                if (completion.sequence() == sequence) {
                    return completion;
                }
                throw new AssertionError("Unexpected completion " + completion.sequence());
            }
        }
        throw new AssertionError("Instruction " + sequence + " did not finish");
    }

    private static void timing(DataCache.AccessTiming timing, int hits, int misses, long cycles) {
        equal(hits, timing.blockHits());
        equal(misses, timing.blockMisses());
        equal(cycles, timing.cycles());
        check(timing.isHit() == (misses == 0), "Hit flag matches the block outcomes");
    }

    private static void run(String name, Runnable test) {
        test.run();
        suites++;
        System.out.println("PASS " + name);
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void equal(long expected, long actual) {
        check(expected == actual, "Expected " + expected + ", got " + actual);
    }

    private static void equal(byte[] expected, byte[] actual) {
        check(Arrays.equals(expected, actual), "Expected " + Arrays.toString(expected)
                + ", got " + Arrays.toString(actual));
    }

    private static void rejects(Class<? extends Throwable> type, Runnable action) {
        checks++;
        try {
            action.run();
        } catch (Throwable failure) {
            if (type.isInstance(failure)) {
                return;
            }
            throw new AssertionError("Expected " + type.getSimpleName() + ", got " + failure, failure);
        }
        throw new AssertionError("Expected " + type.getSimpleName());
    }
}
