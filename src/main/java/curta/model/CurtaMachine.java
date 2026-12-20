package curta.model;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Behavioural model of a Curta Type II.
 *
 * <ul>
 *   <li>11 setting sliders (index 0 = units slider, numbered "1" on the machine)</li>
 *   <li>15-place result register with continuous tens-carry, arithmetic modulo 10^15</li>
 *   <li>8-place revolution counter with continuous tens-carry, arithmetic modulo 10^8</li>
 *   <li>8 carriage positions: at position p the setting is entered multiplied by 10^(p-1)
 *       and the counter is stepped in its p-th place</li>
 *   <li>crank pushed down = additive turn, pulled up = subtractive turn (nines complement plus one,
 *       which is why negative results appear as leading nines)</li>
 *   <li>reversing lever: normally the counter counts +1 for additive and -1 for subtractive turns;
 *       reversed it counts the opposite way (used for subtractive division)</li>
 * </ul>
 *
 * Digits that would land beyond the 15th result place are lost, exactly as on the machine
 * where the stepped drums have no result wheel to engage.
 */
public final class CurtaMachine {

    public static final int SETTING_DIGITS = 11;
    public static final int RESULT_DIGITS = 15;
    public static final int COUNTER_DIGITS = 8;
    public static final int CARRIAGE_POSITIONS = 8;

    private static final long[] POW10 = new long[19];

    static {
        POW10[0] = 1;
        for (int i = 1; i < POW10.length; i++) {
            POW10[i] = POW10[i - 1] * 10;
        }
    }

    public static final long SETTING_MODULUS = POW10[SETTING_DIGITS];
    public static final long RESULT_MODULUS = POW10[RESULT_DIGITS];
    public static final long COUNTER_MODULUS = POW10[COUNTER_DIGITS];

    private static final int UNDO_LIMIT = 500;

    private final int[] setting = new int[SETTING_DIGITS];
    private long result;
    private long counter;
    private int carriagePosition = 1;
    private boolean crankPulled;
    private boolean counterReversed;
    private int settingDecimals;
    private int resultDecimals;
    private int counterDecimals;

    private final List<JournalEntry> journal = new ArrayList<>();
    private int nextSequence = 1;
    private final Deque<Snapshot> undoStack = new ArrayDeque<>();
    private final List<Consumer<Change>> listeners = new CopyOnWriteArrayList<>();

    private record Snapshot(long result, long counter, List<JournalEntry> journal, int nextSequence) {
    }

    public static long pow10(int exponent) {
        return POW10[exponent];
    }

    // ------------------------------------------------------------------ listeners

    public void addListener(Consumer<Change> listener) {
        listeners.add(Objects.requireNonNull(listener));
    }

    private void fire(Change change) {
        for (Consumer<Change> l : listeners) {
            l.accept(change);
        }
    }

    private void fireSimple(Change.Kind kind) {
        fire(new Change(kind, result, result, counter, counter, 0, 0));
    }

    // ------------------------------------------------------------------ setting sliders

    /** @param slot 0 = units slider (marked 1) ... 10 = highest slider (marked 11) */
    public int getSettingDigit(int slot) {
        checkIndex(slot, SETTING_DIGITS, "slot");
        return setting[slot];
    }

    public void setSettingDigit(int slot, int digit) {
        checkIndex(slot, SETTING_DIGITS, "slot");
        checkIndex(digit, 10, "digit");
        if (setting[slot] != digit) {
            setting[slot] = digit;
            fireSimple(Change.Kind.SETTING);
        }
    }

    public long getSettingValue() {
        long v = 0;
        for (int i = SETTING_DIGITS - 1; i >= 0; i--) {
            v = v * 10 + setting[i];
        }
        return v;
    }

    public void setSettingValue(long value) {
        if (value < 0 || value >= SETTING_MODULUS) {
            throw new IllegalArgumentException("Setting must have at most " + SETTING_DIGITS + " digits");
        }
        for (int i = 0; i < SETTING_DIGITS; i++) {
            setting[i] = (int) (value / POW10[i] % 10);
        }
        fireSimple(Change.Kind.SETTING);
    }

    /** Pushes every slider back to the top of its slot (zero). */
    public void clearSetting() {
        setSettingValue(0);
    }

    // ------------------------------------------------------------------ carriage & levers

    public int getCarriagePosition() {
        return carriagePosition;
    }

    public void setCarriagePosition(int position) {
        if (position < 1 || position > CARRIAGE_POSITIONS) {
            throw new IllegalArgumentException("Carriage position must be 1.." + CARRIAGE_POSITIONS);
        }
        if (position != carriagePosition) {
            carriagePosition = position;
            fireSimple(Change.Kind.CARRIAGE);
        }
    }

    public boolean isCrankPulled() {
        return crankPulled;
    }

    public void setCrankPulled(boolean pulled) {
        if (pulled != crankPulled) {
            crankPulled = pulled;
            fireSimple(Change.Kind.LEVERS);
        }
    }

    public boolean isCounterReversed() {
        return counterReversed;
    }

    public void setCounterReversed(boolean reversed) {
        if (reversed != counterReversed) {
            counterReversed = reversed;
            fireSimple(Change.Kind.LEVERS);
        }
    }

    // ------------------------------------------------------------------ decimal markers

    public int getSettingDecimals() {
        return settingDecimals;
    }

    public void setSettingDecimals(int decimals) {
        checkIndex(decimals, SETTING_DIGITS, "decimals");
        if (decimals != settingDecimals) {
            settingDecimals = decimals;
            fireSimple(Change.Kind.MARKERS);
        }
    }

    public int getResultDecimals() {
        return resultDecimals;
    }

    public void setResultDecimals(int decimals) {
        checkIndex(decimals, RESULT_DIGITS, "decimals");
        if (decimals != resultDecimals) {
            resultDecimals = decimals;
            fireSimple(Change.Kind.MARKERS);
        }
    }

    public int getCounterDecimals() {
        return counterDecimals;
    }

    public void setCounterDecimals(int decimals) {
        checkIndex(decimals, COUNTER_DIGITS, "decimals");
        if (decimals != counterDecimals) {
            counterDecimals = decimals;
            fireSimple(Change.Kind.MARKERS);
        }
    }

    // ------------------------------------------------------------------ registers

    public long getResult() {
        return result;
    }

    public long getCounter() {
        return counter;
    }

    /** @param place 1 = units ... 15 */
    public int getResultDigit(int place) {
        checkIndex(place - 1, RESULT_DIGITS, "place");
        return (int) (result / POW10[place - 1] % 10);
    }

    /** @param place 1 = units ... 8 */
    public int getCounterDigit(int place) {
        checkIndex(place - 1, COUNTER_DIGITS, "place");
        return (int) (counter / POW10[place - 1] % 10);
    }

    // ------------------------------------------------------------------ operations

    /** One full turn of the crank in the current mode. */
    public Change turn() {
        pushUndo();
        long resultBefore = result;
        long counterBefore = counter;
        long settingValue = getSettingValue();
        long shift = POW10[carriagePosition - 1];

        // settingValue < 10^11 and shift <= 10^7, so the product stays below 10^18 < Long.MAX_VALUE.
        long amount = settingValue * shift % RESULT_MODULUS;
        int resultDirection = crankPulled ? -1 : 1;
        result = Math.floorMod(result + resultDirection * amount, RESULT_MODULUS);

        int counterDirection = (crankPulled != counterReversed) ? -1 : 1;
        counter = Math.floorMod(counter + counterDirection * shift, COUNTER_MODULUS);

        JournalEntry last = journal.isEmpty() ? null : journal.get(journal.size() - 1);
        if (last != null && last.continues(carriagePosition, crankPulled, counterReversed, settingValue, settingDecimals)) {
            journal.set(journal.size() - 1, last.withAnotherTurn(result, counter));
        } else {
            journal.add(new JournalEntry(nextSequence++, JournalEntry.Kind.TURN, carriagePosition, crankPulled,
                    counterReversed, settingValue, settingDecimals, 1, result, counter));
        }

        Change change = new Change(Change.Kind.TURN, resultBefore, result, counterBefore, counter,
                resultDirection, counterDirection);
        fire(change);
        return change;
    }

    public Change clearResult() {
        return clear(true, false, Change.Kind.CLEAR_RESULT, JournalEntry.Kind.CLEAR_RESULT);
    }

    public Change clearCounter() {
        return clear(false, true, Change.Kind.CLEAR_COUNTER, JournalEntry.Kind.CLEAR_COUNTER);
    }

    /** A full turn of the clearing ring: both registers to zero. */
    public Change clearAll() {
        return clear(true, true, Change.Kind.CLEAR_ALL, JournalEntry.Kind.CLEAR_ALL);
    }

    private Change clear(boolean clearResult, boolean clearCounter, Change.Kind kind, JournalEntry.Kind entryKind) {
        pushUndo();
        long resultBefore = result;
        long counterBefore = counter;
        if (clearResult) {
            result = 0;
        }
        if (clearCounter) {
            counter = 0;
        }
        journal.add(new JournalEntry(nextSequence++, entryKind, carriagePosition, false, counterReversed,
                0, 0, 0, result, counter));
        Change change = new Change(kind, resultBefore, result, counterBefore, counter, -1, -1);
        fire(change);
        return change;
    }

    // ------------------------------------------------------------------ clearing lever sweep (wheel by wheel)

    private boolean sweeping;
    private boolean sweptResult;
    private boolean sweptCounter;

    /** The clearing lever starts to move. Wheels it passes are zeroed one by one. */
    public void beginClearSweep() {
        if (sweeping) {
            return;
        }
        pushUndo();
        sweeping = true;
        sweptResult = false;
        sweptCounter = false;
    }

    public boolean isSweeping() {
        return sweeping;
    }

    /** The lever passes the result wheel at {@code place}; returns the digit it showed before. */
    public int sweepResultPlace(int place) {
        requireSweep();
        int digit = getResultDigit(place);
        long before = result;
        result -= digit * POW10[place - 1];
        sweptResult = true;
        fire(new Change(Change.Kind.SWEEP, before, result, counter, counter, -1, -1));
        return digit;
    }

    /** The lever passes the counter wheel at {@code place}; returns the digit it showed before. */
    public int sweepCounterPlace(int place) {
        requireSweep();
        int digit = getCounterDigit(place);
        long before = counter;
        counter -= digit * POW10[place - 1];
        sweptCounter = true;
        fire(new Change(Change.Kind.SWEEP, result, result, before, counter, -1, -1));
        return digit;
    }

    /** The lever has come to rest at one of its stops. */
    public void endClearSweep() {
        if (!sweeping) {
            return;
        }
        sweeping = false;
        if (!sweptResult && !sweptCounter) {
            undoStack.poll(); // nothing happened
            return;
        }
        JournalEntry.Kind kind = sweptResult && sweptCounter ? JournalEntry.Kind.CLEAR_ALL
                : sweptResult ? JournalEntry.Kind.CLEAR_RESULT : JournalEntry.Kind.CLEAR_COUNTER;
        journal.add(new JournalEntry(nextSequence++, kind, carriagePosition, false, counterReversed,
                0, 0, 0, result, counter));
        fireSimple(Change.Kind.JOURNAL);
    }

    private void requireSweep() {
        if (!sweeping) {
            throw new IllegalStateException("beginClearSweep() first");
        }
    }

    // ------------------------------------------------------------------ undo & journal

    private void pushUndo() {
        undoStack.push(new Snapshot(result, counter, List.copyOf(journal), nextSequence));
        while (undoStack.size() > UNDO_LIMIT) {
            undoStack.removeLast();
        }
    }

    public boolean canUndo() {
        return !undoStack.isEmpty();
    }

    /** Reverts the last turn or clear. Returns {@code null} when there is nothing to undo. */
    public Change undo() {
        Snapshot s = undoStack.poll();
        if (s == null) {
            return null;
        }
        long resultBefore = result;
        long counterBefore = counter;
        result = s.result();
        counter = s.counter();
        journal.clear();
        journal.addAll(s.journal());
        nextSequence = s.nextSequence();
        Change change = new Change(Change.Kind.UNDO, resultBefore, result, counterBefore, counter, 0, 0);
        fire(change);
        return change;
    }

    public List<JournalEntry> getJournal() {
        return Collections.unmodifiableList(new ArrayList<>(journal));
    }

    public void clearJournal() {
        journal.clear();
        nextSequence = 1;
        undoStack.clear();
        fireSimple(Change.Kind.JOURNAL);
    }

    private static void checkIndex(int value, int bound, String name) {
        if (value < 0 || value >= bound) {
            throw new IllegalArgumentException(name + " out of range: " + value);
        }
    }
}
