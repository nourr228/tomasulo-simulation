package simulator.tomasulo;

/** All backend suites; strict by default. No dependency on instructions.txt. */
public final class TomasuloAllTests {
    @FunctionalInterface private interface Suite { void run() throws Exception; }
    public static void main(String[] args) throws Exception {
        Suite[] suites={
            ()->TomasuloModuleTest.main(args),
            ()->TomasuloEdgeCaseTest.main(args),
            ()->simulator.memory.MemoryModuleTest.main(args),
            ()->simulator.parser.ParserModuleTest.main(args),
            ()->simulator.operations.OperationsModuleTest.main(args),
            ()->simulator.pipeline.RegularPipelineTest.main(args),
            ()->TomasuloComplianceTest.main(args)
        };
        int failures=0;
        for(Suite suite:suites)try {suite.run();}catch(Exception|AssertionError e){failures++;e.printStackTrace();}
        if(failures!=0)throw new AssertionError(failures+" backend test suites failed");
        if(java.util.Arrays.asList(args).contains("--implemented-only"))
            System.out.println("ALL IMPLEMENTED-SCOPE SUITES PASSED; dual-memory compliance pending");
        else System.out.println("ALL SEVEN BACKEND TEST SUITES PASSED");
    }
}
