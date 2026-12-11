package simulator.model;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public record Register(Type type, int number) implements Comparable<Register> {

    public enum Type {
        INTEGER('R', "integer register (R0-R31)"),
        FLOATING('F', "floating-point register (F0-F31)");

        public static final int COUNT = 32;

        private final char prefix;
        private final String description;

        Type(char prefix, String description) {
            this.prefix = prefix;
            this.description = description;
        }

        public char prefix() {
            return prefix;
        }

        public String description() {
            return description;
        }
    }

    private static final Pattern NAME = Pattern.compile("([RrFf])(\\d{1,9})");

    private static final Register[] INTEGER_REGS = new Register[Type.COUNT];
    private static final Register[] FLOATING_REGS = new Register[Type.COUNT];

    static {
        for (int i = 0; i < Type.COUNT; i++) {
            INTEGER_REGS[i] = new Register(Type.INTEGER, i);
            FLOATING_REGS[i] = new Register(Type.FLOATING, i);
        }
    }

    public static final Register R0 = INTEGER_REGS[0];

    public Register {
        if (type == null) {
            throw new IllegalArgumentException("register type must not be null");
        }
        if (number < 0 || number >= Type.COUNT) {
            throw new IllegalArgumentException("register " + type.prefix() + number + " does not exist (only "
                    + type.prefix() + "0-" + type.prefix() + (Type.COUNT - 1) + ")");
        }
    }

    public static Register of(Type type, int number) {
        if (type == null || number < 0 || number >= Type.COUNT) {
            return new Register(type, number);
        }
        return type == Type.INTEGER ? INTEGER_REGS[number] : FLOATING_REGS[number];
    }

    public static Register integer(int number) {
        return of(Type.INTEGER, number);
    }

    public static Register floating(int number) {
        return of(Type.FLOATING, number);
    }

    public static Register parse(String text) {
        String t = text == null ? "" : text.trim();
        Matcher m = NAME.matcher(t);
        if (!m.matches()) {
            throw new IllegalArgumentException("'" + t + "' is not a register name (expected R0-R31 or F0-F31)");
        }
        Type type = Character.toUpperCase(m.group(1).charAt(0)) == 'R' ? Type.INTEGER : Type.FLOATING;
        int number = Integer.parseInt(m.group(2));
        if (number >= Type.COUNT) {
            char p = type.prefix();
            throw new IllegalArgumentException("register '" + t + "' does not exist (only " + p + "0-" + p + "31)");
        }
        return of(type, number);
    }

    public static boolean looksLikeRegister(String text) {
        return text != null && NAME.matcher(text.trim()).matches();
    }

    public boolean isInteger() {
        return type == Type.INTEGER;
    }

    public boolean isFloating() {
        return type == Type.FLOATING;
    }

    public boolean isZeroRegister() {
        return type == Type.INTEGER && number == 0;
    }

    @Override
    public int compareTo(Register other) {
        int byType = type.compareTo(other.type);
        return byType != 0 ? byType : Integer.compare(number, other.number);
    }

    @Override
    public String toString() {
        return String.valueOf(type.prefix()) + number;
    }
}
