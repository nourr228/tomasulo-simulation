package simulator.parser;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import simulator.model.Instruction;
import simulator.model.Opcode;
import simulator.model.Program;
import simulator.model.Register;

/**
 * Reads a MIPS code file (.txt) and turns it into a Program.
 *
 * How to use it:
 *     Program program = new InstructionParser().parseFile(file);
 *
 * What the code file may contain:
 *  - One instruction per line, e.g. "L.D F0, 8(R1)". Upper or lower case, extra spaces and
 *    tabs are all fine, and spaces after commas are optional ("L.D F4,0(R2)" works).
 *  - Labels: "LOOP:" on its own line, or in front of an instruction ("LOOP: L.D F0, 0(R1)").
 *    A label points to the next instruction. Upper/lower case doesn't matter, and a branch may
 *    use a label that's defined further down the file.
 *  - Numbers: "#8", "#-8", "#0x10", "# 8" (the # is optional). They must fit in 16 bits (-32768 to 32767).
 *  - Memory operands: "offset(base)", e.g. "8(R1)", "-8(R2)" or "(R3)" (offset 0).
 *  - Comments: everything after ";" or "//". Also after "#", unless the "#" is an immediate
 *    (followed by a number, or right after a comma), so "#8" is a number but "# add one" is a comment.
 *
 * If something is wrong, the parser doesn't stop at the first mistake. It keeps going and
 * collects every mistake, then throws one IllegalArgumentException whose message lists them
 * all, one per line, e.g.
 *     Line 3: too few operands for MUL.D: expected 3 but found 2 (usage: MUL.D F2, F0, F4)   [MUL.D F2, F0]
 * The same list is also available from getErrors(), e.g. to show it in the GUI:
 *
 *     try {
 *         Program program = parser.parseFile(file);
 *     } catch (IllegalArgumentException e) {
 *         showErrors(parser.getErrors());   // or just e.getMessage()
 *     }
 */
public final class InstructionParser {

    // One mistake found while reading the file. Kept as a record so we can sort mistakes by line.
    private record LineError(int lineNumber, String lineText, String message) {

        @Override
        public String toString() {
            if (lineNumber <= 0) {
                return message;   // a problem with the whole file, not one line
            }
            return "Line " + lineNumber + ": " + message + "   [" + lineText + "]";
        }
    }

    // The mistakes found by the last parse (empty if it succeeded).
    private List<String> lastErrors = List.of();

    // A label at the start of a line: a name, then a colon, then the rest of the line.
    private static final Pattern LABEL_AT_START = Pattern.compile("([A-Za-z_][A-Za-z0-9_]*)\\s*:(.*)");
    // A whole number, optionally signed, in decimal or hex (0x10).
    private static final Pattern NUMBER = Pattern.compile("[+-]?(0[xX][0-9a-fA-F]+|\\d+)");
    // A memory operand: "offset(base)".
    private static final Pattern MEMORY = Pattern.compile("([^()]*)\\(([^()]*)\\)");
    // A label name: starts with a letter or _, then letters, digits or _.
    private static final Pattern LABEL_NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

    // Immediates and offsets are 16-bit signed numbers in MIPS.
    static final long MIN_16_BIT = -32768;
    static final long MAX_16_BIT = 32767;

    /**
     * Reads and parses a code file.
     *
     * @throws IOException              if the file can't be read
     * @throws IllegalArgumentException if the code has mistakes (the message lists all of them)
     */
    public Program parseFile(Path path) throws IOException {
        String source = Files.readString(path, StandardCharsets.UTF_8);
        return parse(source, path.getFileName().toString());
    }

    /** Same as above, for the File you get from a JavaFX FileChooser. */
    public Program parseFile(File file) throws IOException {
        return parseFile(file.toPath());
    }

    /**
     * The mistakes found by the last parse, one message per mistake, sorted by line.
     * Empty if the last parse succeeded.
     */
    public List<String> getErrors() {
        return lastErrors;
    }

    /**
     * Parses code given as text.
     *
     * @param source     the code
     * @param sourceName a name to show the user, usually the file name
     * @throws IllegalArgumentException if the code has mistakes (the message lists all of them)
     */
    public Program parse(String source, String sourceName) {
        lastErrors = List.of();
        if (source == null) {
            source = "";
        }
        // Some Windows editors put an invisible marker (BOM) at the start of the file. Drop it.
        // Written as an escape (not the character itself) so it works whatever encoding javac uses.
        if (source.startsWith("\uFEFF")) {
            source = source.substring(1);
        }

        List<LineError> errors = new ArrayList<>();
        List<Instruction> instructions = new ArrayList<>();
        Map<String, Integer> labels = new LinkedHashMap<>();        // label as written -> instruction index
        Map<String, String> labelByUpperCase = new LinkedHashMap<>(); // "LOOP" -> label as written
        Map<String, Integer> labelLine = new LinkedHashMap<>();       // "LOOP" -> line it was defined on

        // ---- Pass 1: read every line, remember labels, build the instructions ----
        String[] lines = source.split("\\R", -1);   // \R handles both Windows and Unix line endings
        for (int i = 0; i < lines.length; i++) {
            int lineNumber = i + 1;
            String code = stripComment(lines[i]).trim();

            // Take off any labels at the start of the line ("A: B: ADDI ..." is allowed).
            Matcher label = LABEL_AT_START.matcher(code);
            while (label.matches()) {
                String name = label.group(1);
                String key = name.toUpperCase(Locale.ROOT);
                if (labelByUpperCase.containsKey(key)) {
                    errors.add(new LineError(lineNumber, code, "duplicate label '" + name
                            + "' (already defined on line " + labelLine.get(key) + ")"));
                } else {
                    // The label points to the next instruction we will add.
                    labels.put(name, instructions.size());
                    labelByUpperCase.put(key, name);
                    labelLine.put(key, lineNumber);
                }
                code = label.group(2).trim();
                label = LABEL_AT_START.matcher(code);
            }
            if (code.isEmpty()) {
                continue;   // blank line, comment line, or a label on its own
            }

            try {
                instructions.add(parseInstruction(code, instructions.size(), lineNumber));
            } catch (IllegalArgumentException e) {
                errors.add(new LineError(lineNumber, code, e.getMessage()));
            }
        }

        // ---- Pass 2: now that all labels are known, give each branch its target ----
        List<Instruction> finished = new ArrayList<>(instructions.size());
        for (Instruction in : instructions) {
            if (!in.isBranch()) {
                finished.add(in);
                continue;
            }
            String written = labelByUpperCase.get(in.getBranchLabel().toUpperCase(Locale.ROOT));
            if (written == null) {
                errors.add(new LineError(in.getLineNumber(), in.getSourceText(),
                        "branch to undefined label '" + in.getBranchLabel() + "'"));
                finished.add(in);
            } else {
                finished.add(in.withBranchTarget(labels.get(written)));
            }
        }

        if (finished.isEmpty() && errors.isEmpty()) {
            errors.add(new LineError(0, "", "the program contains no instructions"));
        }
        // If anything was wrong, report every mistake at once, sorted by line number.
        if (!errors.isEmpty()) {
            errors.sort(Comparator.comparingInt(LineError::lineNumber));
            lastErrors = errors.stream().map(LineError::toString).toList();
            throw new IllegalArgumentException(String.join(System.lineSeparator(), lastErrors));
        }
        return new Program(sourceName, finished, labels, warnings(finished));
    }

    /** Turns one line (label and comment already removed) into an Instruction. Throws if it's wrong. */
    Instruction parseInstruction(String code, int index, int lineNumber) {
        String[] parts = code.split("\\s+", 2);   // first word = instruction name, the rest = operands
        String mnemonic = parts[0];
        String operandText = parts.length > 1 ? parts[1] : "";
        Opcode op = Opcode.fromMnemonic(mnemonic);
        if (op == null) {
            throw new IllegalArgumentException(unknownInstructionMessage(mnemonic, operandText));
        }
        List<String> ops = splitOperands(operandText);

        // "ADD F2, F0, F4" written without ".D" means the FP instruction ADD.D (same for SUB, MUL, DIV).
        if (op.format() == Opcode.Format.INTEGER_REGISTER && !ops.isEmpty()
                && ops.get(0).toUpperCase(Locale.ROOT).startsWith("F")) {
            Opcode fpVersion = Opcode.fromMnemonic(mnemonic + ".D");
            if (fpVersion != null) {
                op = fpVersion;
            }
        }
        checkOperandCount(op, ops);

        Instruction parsed;
        try {
            parsed = switch (op.format()) {
                case FP_ARITHMETIC -> Instruction.fpArithmetic(op,
                        parseRegister(ops.get(0), Register.Type.FLOATING),
                        parseRegister(ops.get(1), Register.Type.FLOATING),
                        parseRegister(ops.get(2), Register.Type.FLOATING),
                        index, lineNumber, code);
                case INTEGER_IMMEDIATE -> Instruction.integerImmediate(op,
                        parseRegister(ops.get(0), Register.Type.INTEGER),
                        parseRegister(ops.get(1), Register.Type.INTEGER),
                        parseImmediate(ops.get(2), op),
                        index, lineNumber, code);
                case INTEGER_UPPER -> Instruction.upperImmediate(op,
                        parseRegister(ops.get(0), Register.Type.INTEGER),
                        parseImmediate(ops.get(1)),
                        index, lineNumber, code);
                case INTEGER_REGISTER -> Instruction.integerRegister(op,
                        parseRegister(ops.get(0), Register.Type.INTEGER),
                        parseRegister(ops.get(1), Register.Type.INTEGER),
                        parseRegister(ops.get(2), Register.Type.INTEGER),
                        index, lineNumber, code);
                case LOAD -> {
                    Register destination = parseRegister(ops.get(0), op.dataRegisterType());
                    MemoryOperand mem = parseMemoryOperand(ops.get(1));
                    yield Instruction.load(op, destination, mem.offset(), mem.base(), index, lineNumber, code);
                }
                case STORE -> {
                    Register value = parseRegister(ops.get(0), op.dataRegisterType());
                    MemoryOperand mem = parseMemoryOperand(ops.get(1));
                    yield Instruction.store(op, value, mem.offset(), mem.base(), index, lineNumber, code);
                }
                case BRANCH_COMPARE -> Instruction.branchCompare(op,
                        parseRegister(ops.get(0), Register.Type.INTEGER),
                        parseRegister(ops.get(1), Register.Type.INTEGER),
                        parseLabel(ops.get(2)),
                        index, lineNumber, code);
                case BRANCH_ZERO -> Instruction.branchZero(op,
                        parseRegister(ops.get(0), Register.Type.INTEGER),
                        parseLabel(ops.get(1)),
                        index, lineNumber, code);
            };
        } catch (IllegalArgumentException e) {
            // Add a hint for the common LD-vs-L.D mix-up.
            throw new IllegalArgumentException(e.getMessage() + loadStoreHint(op, ops.get(0)), e);
        }
        // Keep the name the user wrote (e.g. DADDIU, not ADDI) so the GUI and tables match the code file.
        return parsed.withWrittenMnemonic(mnemonic);
    }

    // =====================================================================
    // Reading operands
    // =====================================================================

    /** A memory operand like 8(R1): the offset (8) and the base register (R1). */
    record MemoryOperand(int offset, Register base) {
    }

    /**
     * Splits "F2, F0, F4" into ["F2", "F0", "F4"].
     * Spaces inside brackets are removed ("16 ( R1 )" becomes "16(R1)").
     * Operands separated by spaces only ("F2 F0 F4") are accepted too.
     * An empty operand ("F2,,F4", or a comma at the start or end) is a mistake.
     */
    static List<String> splitOperands(String operandText) {
        List<String> tokens = new ArrayList<>();
        String text = operandText == null ? "" : operandText.trim();
        if (text.isEmpty()) {
            return tokens;
        }
        text = text.replaceAll("\\s*\\(\\s*", "(").replaceAll("\\s*\\)", ")");
        // "# 8" (a space after the #) means the immediate #8.
        text = text.replaceAll("#\\s+", "#");
        for (String piece : text.split(",", -1)) {
            String p = piece.trim();
            if (p.isEmpty()) {
                throw new IllegalArgumentException("empty operand (check for an extra comma)");
            }
            for (String part : p.split("\\s+")) {
                tokens.add(part);
            }
        }
        return tokens;
    }

    /** Reads a register like "R1" or "f12", and checks it's from the right register file (R or F). */
    static Register parseRegister(String token, Register.Type expected) {
        if (!Register.looksLikeRegister(token)) {
            throw new IllegalArgumentException(wrongRegisterMessage(expected, token));
        }
        Register r = Register.parse(token);   // throws "does not exist" for R32, F40, ...
        if (r.type() != expected) {
            throw new IllegalArgumentException(wrongRegisterMessage(expected, token));
        }
        return r;
    }

    /** Reads the constant of an instruction. A shift amount (DSLL, DSRL, DSRA) must be 0-63. */
    static long parseImmediate(String token, Opcode op) {
        long value = parseImmediate(token);
        if (op.isShiftImmediate() && (value < 0 || value > 63)) {
            throw new IllegalArgumentException("shift amount must be between 0 and 63 but found '" + token + "'");
        }
        return value;
    }

    /** Reads a number like "#8", "#-4", "#0x10" or "8". */
    static long parseImmediate(String token) {
        String text = token.startsWith("#") ? token.substring(1) : token;
        if (!NUMBER.matcher(text).matches()) {
            throw new IllegalArgumentException("expected an immediate value like #8 but found '" + token + "'");
        }
        long value = parseNumber(text, token);
        checkRange(value, "immediate", token);
        return value;
    }

    /** Reads a memory operand like "8(R1)", "-16(R2)" or "(R3)". The base must be an R register. */
    static MemoryOperand parseMemoryOperand(String token) {
        Matcher m = MEMORY.matcher(token);
        if (!m.matches()) {
            throw new IllegalArgumentException("expected a memory operand like 8(R1) but found '" + token + "'");
        }

        String offsetText = m.group(1).trim();
        if (offsetText.startsWith("#")) {
            offsetText = offsetText.substring(1);
        }
        int offset = 0;   // "(R3)" means offset 0
        if (!offsetText.isEmpty()) {
            if (!NUMBER.matcher(offsetText).matches()) {
                throw new IllegalArgumentException("invalid offset '" + offsetText + "' in '" + token + "'");
            }
            long value = parseNumber(offsetText, token);
            checkRange(value, "offset", token);
            offset = (int) value;
        }

        String baseText = m.group(2).trim();
        if (baseText.isEmpty()) {
            throw new IllegalArgumentException("missing base register in '" + token + "'");
        }
        try {
            return new MemoryOperand(offset, parseRegister(baseText, Register.Type.INTEGER));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("base register of '" + token + "': " + e.getMessage());
        }
    }

    /** Checks a branch target is a label name (it can't be a number). */
    static String parseLabel(String token) {
        if (!LABEL_NAME.matcher(token).matches()) {
            throw new IllegalArgumentException("expected a label name but found '" + token + "'");
        }
        return token;
    }

    private static long parseNumber(String text, String token) {
        boolean negative = text.startsWith("-");
        String digits = (text.startsWith("-") || text.startsWith("+")) ? text.substring(1) : text;
        try {
            long magnitude = digits.toLowerCase(Locale.ROOT).startsWith("0x")
                    ? Long.parseLong(digits.substring(2), 16)
                    : Long.parseLong(digits);
            return negative ? -magnitude : magnitude;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("number '" + token + "' is too large");
        }
    }

    private static void checkRange(long value, String what, String token) {
        if (value < MIN_16_BIT || value > MAX_16_BIT) {
            throw new IllegalArgumentException(what + " '" + token + "' is out of range (must be between "
                    + MIN_16_BIT + " and " + MAX_16_BIT + ")");
        }
    }

    // =====================================================================
    // Checks, warnings and error messages
    // =====================================================================

    /** Makes sure the instruction has the right number of operands. */
    static void checkOperandCount(Opcode op, List<String> operands) {
        int expected = op.format().operandCount();
        if (operands.size() != expected) {
            String problem = operands.size() < expected ? "too few operands" : "too many operands";
            throw new IllegalArgumentException(problem + " for " + op.mnemonic() + ": expected "
                    + expected + " but found " + operands.size() + " (usage: " + usage(op) + ")");
        }
    }

    /** An example of how to write an instruction, shown in error messages. */
    static String usage(Opcode op) {
        String m = op.mnemonic();
        String r = op.dataRegisterType() == Register.Type.FLOATING ? "F" : "R";
        return switch (op.format()) {
            case FP_ARITHMETIC -> m + " F2, F0, F4";
            case INTEGER_IMMEDIATE -> m + " R1, R2, #8";
            case INTEGER_REGISTER -> m + " R1, R2, R3";
            case INTEGER_UPPER -> m + " R1, #42";
            case LOAD, STORE -> m + " " + r + "2, 8(R1)";
            case BRANCH_COMPARE -> m + " R1, R2, LABEL";
            case BRANCH_ZERO -> m + " R1, LABEL";
        };
    }

    /** Things that are allowed but probably a mistake. Right now: writing to R0, which always stays 0. */
    static List<String> warnings(List<Instruction> instructions) {
        List<String> warnings = new ArrayList<>();
        for (Instruction in : instructions) {
            if (in.getDestination() != null && in.getDestination().isZeroRegister()) {
                warnings.add("Line " + in.getLineNumber() + ": " + in
                        + " writes R0, which always stays 0, so the result is discarded");
            }
        }
        return warnings;
    }

    /**
     * Cuts the comment off a line. ";" and "//" always start a comment.
     * "#" starts a comment unless it's an immediate. It is an immediate when:
     *  - it is written right after a comma, where an operand belongs ("ADDI R1, R2, #8", and also
     *    "ADDI R1, R2, #abc", which is a bad immediate, not a comment, so the user gets a clear error), or
     *  - it is followed by a whole number that ends the operand ("ADDI R1 R2 #8", "#8(R1)").
     * So in "ADDI R1, R1, #8 #8 times" the second "#" starts a comment ("8 times" is not a number).
     */
    static String stripComment(String line) {
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == ';') {
                return line.substring(0, i);
            }
            if (c == '/' && i + 1 < line.length() && line.charAt(i + 1) == '/') {
                return line.substring(0, i);
            }
            if (c == '#' && !comesAfterComma(line, i) && !isWholeNumberAt(line, i + 1)) {
                return line.substring(0, i);
            }
        }
        return line;
    }

    private static boolean comesAfterComma(String line, int pos) {
        for (int i = pos - 1; i >= 0; i--) {
            if (!Character.isWhitespace(line.charAt(i))) {
                return line.charAt(i) == ',';
            }
        }
        return false;
    }

    /**
     * True if a number ("8", "-8", "0x10") starts at pos and the operand ends right after it:
     * at the end of the line, or before a comma, a "(", or another comment.
     */
    private static boolean isWholeNumberAt(String line, int pos) {
        if (pos < line.length() && (line.charAt(pos) == '-' || line.charAt(pos) == '+')) {
            pos++;
        }
        if (pos >= line.length() || !Character.isDigit(line.charAt(pos))) {
            return false;
        }
        boolean hex = line.charAt(pos) == '0' && pos + 1 < line.length()
                && Character.toLowerCase(line.charAt(pos + 1)) == 'x';
        if (hex) {
            pos += 2;
        }
        while (pos < line.length() && (hex ? Character.digit(line.charAt(pos), 16) >= 0
                : Character.isDigit(line.charAt(pos)))) {
            pos++;
        }
        while (pos < line.length() && Character.isWhitespace(line.charAt(pos))) {
            pos++;
        }
        if (pos >= line.length()) {
            return true;
        }
        char next = line.charAt(pos);
        return next == ',' || next == '(' || next == ';' || next == '#'
                || (next == '/' && pos + 1 < line.length() && line.charAt(pos + 1) == '/');
    }

    private static String wrongRegisterMessage(Register.Type expected, String token) {
        String article = expected == Register.Type.INTEGER ? "an" : "a";
        return "expected " + article + " " + expected.description() + " but found '" + token + "'";
    }

    /** Explains an unknown instruction, with a hint when we can guess what was meant. */
    private static String unknownInstructionMessage(String mnemonic, String rest) {
        // "ADD_D" -> did you mean ADD.D?
        Opcode withDot = Opcode.fromMnemonic(mnemonic.toUpperCase(Locale.ROOT).replace('_', '.'));
        if (withDot != null) {
            return "unsupported instruction '" + mnemonic + "' (did you mean " + withDot.mnemonic() + "?)";
        }
        // "LOOP L.D F0, 0(R1)" -> probably a label that's missing its colon
        String nextWord = rest.trim().split("\\s+", 2)[0];
        if (LABEL_NAME.matcher(mnemonic).matches() && Opcode.fromMnemonic(nextWord) != null) {
            return "unsupported instruction '" + mnemonic + "' (if it is a label, add a colon: " + mnemonic + ":)";
        }
        return "unsupported instruction '" + mnemonic + "'";
    }

    /**
     * People often mix up LD (loads an R register) and L.D (loads an F register).
     * If the register type is wrong, suggest the other one.
     */
    private static String loadStoreHint(Opcode op, String firstOperand) {
        if (!op.isMemory() || !Register.looksLikeRegister(firstOperand)) {
            return "";
        }
        boolean usedFRegister = Character.toUpperCase(firstOperand.trim().charAt(0)) == 'F';
        Opcode suggestion = switch (op) {
            case LD -> usedFRegister ? Opcode.L_D : null;
            case LW -> usedFRegister ? Opcode.L_S : null;
            case SD -> usedFRegister ? Opcode.S_D : null;
            case SW -> usedFRegister ? Opcode.S_S : null;
            case L_D -> usedFRegister ? null : Opcode.LD;
            case L_S -> usedFRegister ? null : Opcode.LW;
            case S_D -> usedFRegister ? null : Opcode.SD;
            case S_S -> usedFRegister ? null : Opcode.SW;
            default -> null;
        };
        return suggestion == null ? "" : " (did you mean " + suggestion.mnemonic() + "?)";
    }
}
