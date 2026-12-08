package simulator.tomasulo;

import simulator.model.Opcode;

enum StationType {
    ADD, MULTIPLY, INTEGER;
    static StationType forOpcode(Opcode opcode) {
        if (opcode.isIntegerArithmetic() || opcode.isBranch()) return INTEGER;
        return switch (opcode) {
            case ADD_D, ADD_S, SUB_D, SUB_S -> ADD;
            case MUL_D, MUL_S, DIV_D, DIV_S -> MULTIPLY;
            default -> throw new IllegalArgumentException("Memory instructions use buffers: " + opcode);
        };
    }
}
