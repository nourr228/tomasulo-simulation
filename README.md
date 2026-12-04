# tomasulo-simulation

Tomasulo algorithm simulator (CSEN 702, Winter 2026). Java 25.

## Layout

| File | What it's for |
|---|---|
| `src/simulator/model/Opcode.java` | The 22 instructions: how each is written, its operand layout, R or F register, memory size |
| `src/simulator/model/Register.java` | One register (R0-R31, F0-F31) |
| `src/simulator/model/Instruction.java` | One parsed instruction |
| `src/simulator/model/Program.java` | The whole parsed file: instructions, labels, warnings |
| `src/simulator/parser/InstructionParser.java` | Reads a `.txt` code file into a `Program`, and reports every mistake with its line number |

`instructions.txt` is a sample code file with a loop and all 22 instructions.

## Using the parser

```java
InstructionParser parser = new InstructionParser();
try {
    Program program = parser.parseFile(file);
    for (Instruction in : program.getInstructions()) { ... }
} catch (IllegalArgumentException e) {
    // The code has mistakes. e.getMessage() lists all of them, one per line;
    // parser.getErrors() gives the same list as separate strings.
}
```

What each field holds:

| Type | Example | `getDestination()` | `getSource1()` | `getSource2()` | Other |
|---|---|---|---|---|---|
| FP arithmetic | `ADD.D F2, F0, F6` | F2 | F0 | F6 | |
| ADDI / SUBI | `ADDI R1, R1, #8` | R1 | R1 | null | `getImmediate()` = 8 |
| Load | `L.D F0, 8(R1)` | F0 | R1 (base) | null | `getOffset()` = 8 |
| Store | `S.D F2, 0(R1)` | null | R1 (base) | F2 (value) | `getOffset()` = 0 |
| BEQ / BNE | `BNE R1, R2, LOOP` | null | R1 | R2 | `getBranchTarget()` = index of LOOP |
| BEQZ / BNEZ | `BEQZ R4, END` | null | R4 | null | `getBranchTarget()` |

- Registers are `Register` objects (`Register.integer(1)`, `Register.floating(2)`) and can be used as map keys.
- `getIndex()` is the instruction's position starting from 0. Use it as the PC and for the branch predictor.
- A branch target can equal `program.size()`: the label is after the last instruction, so the program ends.
- Asking for a field an instruction doesn't have (e.g. `getImmediate()` on a load) throws `IllegalStateException`.
- `Opcode.memoryBytes()` is 4 for LW/SW/L.S/S.S and 8 for LD/SD/L.D/S.D.
What the code file may contain: labels (`LOOP:` alone or before an instruction, any case), numbers with
`#` (16-bit, `#` optional, hex allowed), memory operands like `8(R1)`, comments after `;`, `//` or `#`,
any upper/lower case, extra spaces, Windows line endings. `DADDI`/`DADDUI`/`DSUBI` are read as `ADDI`/`SUBI`.
