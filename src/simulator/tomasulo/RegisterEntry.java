package simulator.tomasulo;

import simulator.memory.MemoryValue;

/** Immutable value/tag pair, also usable in a branch checkpoint. */
record RegisterEntry(MemoryValue value, Long producerId) {}
