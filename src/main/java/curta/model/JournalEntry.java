package curta.model;

/**
 * One line of the operation journal. Consecutive identical turns are merged into one entry with a
 * turn count, the way an operator would note "4 turns at position 1".
 */
public record JournalEntry(int sequence, Kind kind, int position, boolean subtract, boolean counterReversed,
                           long setting, int settingDecimals, int turns,
                           long resultAfter, long counterAfter) {

    public enum Kind { TURN, CLEAR_RESULT, CLEAR_COUNTER, CLEAR_ALL }

    boolean continues(int position, boolean subtract, boolean counterReversed, long setting, int settingDecimals) {
        return kind == Kind.TURN
                && this.position == position
                && this.subtract == subtract
                && this.counterReversed == counterReversed
                && this.setting == setting
                && this.settingDecimals == settingDecimals;
    }

    JournalEntry withAnotherTurn(long resultAfter, long counterAfter) {
        return new JournalEntry(sequence, kind, position, subtract, counterReversed, setting, settingDecimals,
                turns + 1, resultAfter, counterAfter);
    }
}
