package curta.model;

import java.math.BigDecimal;

/** Formatting helpers for register contents. */
public final class Registers {

    public static final char GROUP_SEPARATOR = '\u2009'; // thin space

    private Registers() {
    }

    /** Zero-padded digits exactly as the number wheels show them. */
    public static String digits(long value, int width) {
        String s = Long.toString(value);
        if (s.length() >= width) {
            return s;
        }
        return "0".repeat(width - s.length()) + s;
    }

    /**
     * The full register as wheels, with the decimal marker and digit grouping,
     * e.g. {@code 000 000 273.916 368}.
     */
    public static String machine(long value, int width, int decimals) {
        String d = digits(value, width);
        String intPart = d.substring(0, width - decimals);
        String fracPart = d.substring(width - decimals);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < intPart.length(); i++) {
            if (i > 0 && (intPart.length() - i) % 3 == 0) {
                sb.append(GROUP_SEPARATOR);
            }
            sb.append(intPart.charAt(i));
        }
        if (decimals > 0) {
            sb.append('.');
            for (int i = 0; i < fracPart.length(); i++) {
                if (i > 0 && i % 3 == 0) {
                    sb.append(GROUP_SEPARATOR);
                }
                sb.append(fracPart.charAt(i));
            }
        }
        return sb.toString();
    }

    /**
     * Number of leading characters of {@link #machine} output that are insignificant leading zeros
     * (and their separators). The last integer digit is always significant.
     */
    public static int insignificantPrefix(long value, int width, int decimals) {
        String formatted = machine(value, width, decimals);
        int integerDigits = width - decimals;
        String d = digits(value, width);
        int zeros = 0;
        while (zeros < integerDigits - 1 && d.charAt(zeros) == '0') {
            zeros++;
        }
        int seen = 0;
        int i = 0;
        while (i < formatted.length() && seen < zeros) {
            if (Character.isDigit(formatted.charAt(i))) {
                seen++;
            }
            i++;
        }
        while (i < formatted.length() && formatted.charAt(i) == GROUP_SEPARATOR) {
            i++;
        }
        return i;
    }

    /** Human reading of a register: leading zeros removed, grouped, decimals honoured. */
    public static String reading(long value, int decimals) {
        return group(BigDecimal.valueOf(value, decimals).toPlainString());
    }

    /** Registers hold complements of negative numbers; this treats the upper half as negative. */
    public static boolean looksNegative(long value, long modulus) {
        return value >= modulus / 2;
    }

    /** Reading of the register interpreted as a negative (complement) number. */
    public static String negativeReading(long value, long modulus, int decimals) {
        return group(BigDecimal.valueOf(-(modulus - value), decimals).toPlainString());
    }

    private static String group(String plain) {
        boolean negative = plain.startsWith("-");
        String body = negative ? plain.substring(1) : plain;
        int dot = body.indexOf('.');
        String intPart = dot < 0 ? body : body.substring(0, dot);
        String frac = dot < 0 ? "" : body.substring(dot);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < intPart.length(); i++) {
            if (i > 0 && (intPart.length() - i) % 3 == 0) {
                sb.append(GROUP_SEPARATOR);
            }
            sb.append(intPart.charAt(i));
        }
        return (negative ? "\u2212" : "") + sb + frac;
    }
}
