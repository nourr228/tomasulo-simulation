package simulator.tomasulo;

import simulator.memory.MemoryValue;

record RegisterEntry(MemoryValue value, Long producerId) {}
