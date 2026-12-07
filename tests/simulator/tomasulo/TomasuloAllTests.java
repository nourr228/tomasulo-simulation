package simulator.tomasulo;

/** One IntelliJ entry point for the engine and both integrated backend modules. */
public final class TomasuloAllTests {
    public static void main(String[] args) throws Exception {
        int failures = 0;
        try {
            TomasuloModuleTest.main(args);
        } catch (Exception | AssertionError e) {
            failures++;
            e.printStackTrace();
        }
        try {
            TomasuloEdgeCaseTest.main(args);
        } catch (Exception | AssertionError e) {
            failures++;
            e.printStackTrace();
        }
        try {
            simulator.memory.MemoryModuleTest.main(args);
        } catch (Exception | AssertionError e) {
            failures++;
            e.printStackTrace();
        }
        try {
            simulator.operations.OperationsModuleTest.main(args);
        } catch (Exception | AssertionError e) {
            failures++;
            e.printStackTrace();
        }
        if (failures != 0) throw new AssertionError(failures + " test suites failed");
        System.out.println("ALL FOUR BACKEND TEST SUITES PASSED");
    }
}