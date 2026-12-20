package curta.model;

/** Parses a typed number into slider digits plus the position of the setting decimal marker. */
public final class NumberEntry {

    public record Parsed(long value, int decimals) {
    }

    private NumberEntry() {
    }

    public static Parsed parse(String text) {
        if (text == null) {
            throw new IllegalArgumentException("Enter a number.");
        }
        String s = text.strip().replace("_", "").replace(" ", "")
                .replace(String.valueOf(Registers.GROUP_SEPARATOR), "").replace(',', '.');
        if (s.startsWith("+")) {
            s = s.substring(1);
        }
        if (s.isEmpty()) {
            throw new IllegalArgumentException("Enter a number.");
        }
        if (s.startsWith("-") || s.startsWith("\u2212")) {
            throw new IllegalArgumentException(
                    "Sliders only hold positive values \u2014 pull the crank up to subtract instead.");
        }
        int dot = s.indexOf('.');
        if (dot != s.lastIndexOf('.')) {
            throw new IllegalArgumentException("Only one decimal point is allowed.");
        }
        String digits = dot < 0 ? s : s.substring(0, dot) + s.substring(dot + 1);
        int decimals = dot < 0 ? 0 : s.length() - dot - 1;
        if (digits.isEmpty() || !digits.chars().allMatch(Character::isDigit)) {
            throw new IllegalArgumentException("Use digits and an optional decimal point only.");
        }
        String significant = digits.replaceFirst("^0+(?=.)", "");
        if (significant.length() > CurtaMachine.SETTING_DIGITS) {
            throw new IllegalArgumentException(
                    "The Type II has " + CurtaMachine.SETTING_DIGITS + " sliders \u2014 that is too many digits.");
        }
        if (decimals >= CurtaMachine.SETTING_DIGITS) {
            throw new IllegalArgumentException("At most " + (CurtaMachine.SETTING_DIGITS - 1) + " decimal places.");
        }
        return new Parsed(Long.parseLong(significant), decimals);
    }
}
