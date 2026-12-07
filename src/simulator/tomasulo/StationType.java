package simulator.tomasulo;

import simulator.model.Opcode;

enum StationType {
    ADD, MULTIPLY, INTEGER, BRANCH;
    static StationType forOpcode(Opcode opcode) {
        return switch (opcode) {
            case ADD_D, ADD_S, SUB_D, SUB_S -> ADD;
            case MUL_D, MUL_S, DIV_D, DIV_S -> MULTIPLY;
            case ADDI, SUBI -> INTEGER;
            case BEQ, BNE, BEQZ, BNEZ -> BRANCH;
            default -> throw new IllegalArgumentException("Memory instructions use buffers");
        };
    }
}
