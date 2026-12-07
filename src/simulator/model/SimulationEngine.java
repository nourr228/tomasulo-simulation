package simulator.model;

public interface SimulationEngine {
    void initialize(Program program, SimulationConfig config);
    void nextCycle();
    void reset();
    boolean isFinished();
    long getCurrentCycle();
    SimulationState getState();
}
