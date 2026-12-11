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

public final class InstructionParser {

    private record LineError(int lineNumber, String lineText, String message) {

        @Override
        public String toString() {
            if (lineNumber <= 0) {
                return message;
            }
            return "Line " + lineNumber + ": " + message + "   [" + lineText + "]";
        }
    }

    private List<String> lastErrors = List.of();

    private static final Pattern LABEL_AT_START = Pattern.compile("([A-Za-z_][A-Za-z0-9_]*)\\s*:(.*)");
    private static final Pattern NUMBER = Pattern.compile("[+-]?(0[xX][0-9a-fA-F]+|\\d+)");
    private static final Pattern MEMORY = Pattern.compile("([^()]*)\\(([^()]*)\\)");
    private static final Pattern LABEL_NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

    static final long MIN_16_BIT = -32768;
    static final long MAX_16_BIT = 32767;

    public Program parseFile(Path path) throws IOException {
        String source = Files.readString(path, StandardCharsets.UTF_8);
        return parse(source, path.getFileName().toString());
    }

    public Program parseFile(File file) throws IOException {
        return parseFile(file.toPath());
    }

    public List<String> getErrors() {
        return lastErrors;
    }

    public Program parse(String source, String sourceName) {
        lastErrors = List.of();
        if (source == null) {
            source = "";
        }
        if (source.startsWith("\uFEFF")) {
            source = source.substring(1);
        }

        List<LineError> errors = new ArrayList<>();
        List<Instruction> instructions = new ArrayList<>();
        Map<String, Integer> labels = new LinkedHashMap<>();
        Map<String, String> labelByUpperCase = new LinkedHashMap<>();
        Map<String, Integer> labelLine = new LinkedHashMap<>();

        String[] lines = source.split("\\R", -1);
        for (int i = 0; i < lines.length; i++) {
            int lineNumber = i + 1;
            String code = stripComment(lines[i]).trim();

            Matcher label = LABEL_AT_START.matcher(code);
            while (label.matches()) {
                String name = label.group(1);
                String key = name.toUpperCase(Locale.ROOT);
                if (labelByUpperCase.containsKey(key)) {
                    errors.add(new LineError(lineNumber, code, "duplicate label '" + name
                            + "' (already defined on line " + labelLine.get(key) + ")"));
                } else {
                    labels.put(name, instructions.size());
                    labelByUpperCase.put(key, name);
                    labelLine.put(key, lineNumber);
                }
                code = label.group(2).trim();
                label = LABEL_AT_START.matcher(code);
            }
            if (code.isEmpty()) {
                continue;
            }

            try {
                instructions.add(parseInstruction(code, instructions.size(), lineNumber));
            } catch (IllegalArgumentException e) {
                errors.add(new LineError(lineNumber, code, e.getMessage()));
            }
        }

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
        if (!errors.isEmpty()) {
            errors.sort(Comparator.comparingInt(LineError::lineNumber));
            lastErrors = errors.stream().map(LineError::toString).toList();
            throw new IllegalArgumentException(String.join(System.lineSeparator(), lastErrors));
        }
        return new Program(sourceName, finished, labels, warnings(finished));
    }

    Instruction parseInstruction(String code, int index, int lineNumber) {
        String[] parts = code.split("\\s+", 2);
        String mnemonic = parts[0];
        String operandText = parts.length > 1 ? parts[1] : "";
        Opcode op = Opcode.fromMnemonic(mnemonic);
        if (op == null) {
            throw new IllegalArgumentException(unknownInstructionMessage(mnemonic, operandText));
        }
        List<String> ops = splitOperands(operandText);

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
            throw new IllegalArgumentException(e.getMessage() + loadStoreHint(op, ops.get(0)), e);
        }
        return parsed.withWrittenMnemonic(mnemonic);
    }

    record MemoryOperand(int offset, Register base) {
    }

    static List<String> splitOperands(String operandText) {
        List<String> tokens = new ArrayList<>();
        String text = operandText == null ? "" : operandText.trim();
        if (text.isEmpty()) {
            return tokens;
        }
        text = text.replaceAll("\\s*\\(\\s*", "(").replaceAll("\\s*\\)", ")");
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

    static Register parseRegister(String token, Register.Type expected) {
        if (!Register.looksLikeRegister(token)) {
            throw new IllegalArgumentException(wrongRegisterMessage(expected, token));
        }
        Register r = Register.parse(token);
        if (r.type() != expected) {
            throw new IllegalArgumentException(wrongRegisterMessage(expected, token));
        }
        return r;
    }

    static long parseImmediate(String token, Opcode op) {
        long value = parseImmediate(token);
        if (op.isShiftImmediate() && (value < 0 || value > 63)) {
            throw new IllegalArgumentException("shift amount must be between 0 and 63 but found '" + token + "'");
        }
        return value;
    }

    static long parseImmediate(String token) {
        String text = token.startsWith("#") ? token.substring(1) : token;
        if (!NUMBER.matcher(text).matches()) {
            throw new IllegalArgumentException("expected an immediate value like #8 but found '" + token + "'");
        }
        long value = parseNumber(text, token);
        checkRange(value, "immediate", token);
        return value;
    }

    static MemoryOperand parseMemoryOperand(String token) {
        Matcher m = MEMORY.matcher(token);
        if (!m.matches()) {
            throw new IllegalArgumentException("expected a memory operand like 8(R1) but found '" + token + "'");
        }

        String offsetText = m.group(1).trim();
        if (offsetText.startsWith("#")) {
            offsetText = offsetText.substring(1);
        }
        int offset = 0;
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

    static void checkOperandCount(Opcode op, List<String> operands) {
        int expected = op.format().operandCount();
        if (operands.size() != expected) {
            String problem = operands.size() < expected ? "too few operands" : "too many operands";
            throw new IllegalArgumentException(problem + " for " + op.mnemonic() + ": expected "
                    + expected + " but found " + operands.size() + " (usage: " + usage(op) + ")");
        }
    }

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

    private static String unknownInstructionMessage(String mnemonic, String rest) {
        Opcode withDot = Opcode.fromMnemonic(mnemonic.toUpperCase(Locale.ROOT).replace('_', '.'));
        if (withDot != null) {
            return "unsupported instruction '" + mnemonic + "' (did you mean " + withDot.mnemonic() + "?)";
        }
        String nextWord = rest.trim().split("\\s+", 2)[0];
        if (LABEL_NAME.matcher(mnemonic).matches() && Opcode.fromMnemonic(nextWord) != null) {
            return "unsupported instruction '" + mnemonic + "' (if it is a label, add a colon: " + mnemonic + ":)";
        }
        return "unsupported instruction '" + mnemonic + "'";
    }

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
