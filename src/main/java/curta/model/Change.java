package curta.model;

/**
 * Describes one state change of the machine. Register values before and after are included so the
 * view can animate the number wheels; directions are +1 (wheels roll up), -1 (roll down) or 0
 * (take the shortest way, used for undo).
 */
public record Change(Kind kind,
                     long resultBefore, long resultAfter,
                     long counterBefore, long counterAfter,
                     int resultDirection, int counterDirection) {

    public enum Kind {
        TURN, CLEAR_RESULT, CLEAR_COUNTER, CLEAR_ALL, UNDO, SWEEP,
        SETTING, CARRIAGE, LEVERS, MARKERS, JOURNAL
    }

    /** True for changes that move the number wheels and should be animated. */
    public boolean movesRegisters() {
        return switch (kind) {
            case TURN, CLEAR_RESULT, CLEAR_COUNTER, CLEAR_ALL, UNDO -> true;
            default -> false;
        };
    }
}
