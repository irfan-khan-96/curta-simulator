package curta.ui;

import curta.model.Change;
import curta.model.CurtaMachine;
import curta.model.NumberEntry;
import curta.model.Registers;

import java.util.function.Consumer;

/**
 * Mediates between the hands (mouse, keyboard, assist panel) and the machine, enforcing the
 * mechanical interlocks: while the crank is away from its stop, the carriage is lifted or the clearing
 * lever is moving, nothing else can be operated.
 */
public final class MachineController {

    private static final int MAX_QUEUED_TURNS = 2;
    private static final String[] POWERS = {
        "\u00d71", "\u00d710", "\u00d7100", "\u00d71\u2009000", "\u00d710\u2009000",
        "\u00d7100\u2009000", "\u00d71\u2009000\u2009000", "\u00d710\u2009000\u2009000"
    };

    private final CurtaMachine machine;
    private final Consumer<String> status;
    private CarriageView view;
    private boolean busy;
    private int queuedTurns;

    public MachineController(CurtaMachine machine, Consumer<String> status) {
        this.machine = machine;
        this.status = status;
    }

    public void attach(CarriageView carriageView) {
        this.view = carriageView;
    }

    public static String powerLabel(int position) {
        return POWERS[position - 1];
    }

    public boolean isBusy() {
        return busy;
    }

    private boolean refuseWhileBusy() {
        if (busy) {
            status.accept(view.hasPartialTurn()
                    ? "The crank is part-way round \u2014 finish the turn first."
                    : "The mechanism is moving \u2014 wait until it is at rest.");
            return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ crank

    /** One full turn by itself (Space, Enter, Turn button). Finishes a hand-started turn first. */
    public void turn() {
        if (view.hasPartialTurn()) {
            view.finishPartialTurn();
            return;
        }
        if (busy) {
            if (queuedTurns < MAX_QUEUED_TURNS) {
                queuedTurns++;
            }
            return;
        }
        doTurn();
    }

    private void doTurn() {
        busy = true;
        Change change = machine.turn();
        reportTurn();
        view.autoTurn(change, this::mechanismAtRest);
    }

    /** The hand has started to move the crank. */
    public Change beginManualTurn() {
        if (refuseWhileBusy()) {
            return null;
        }
        busy = true;
        Change change = machine.turn();
        reportTurn();
        return change;
    }

    public void manualTurnCompleted() {
        mechanismAtRest();
    }

    private void mechanismAtRest() {
        if (queuedTurns > 0) {
            queuedTurns--;
            doTurn();
        } else {
            busy = false;
        }
    }

    private void reportTurn() {
        boolean subtract = machine.isCrankPulled();
        long setting = machine.getSettingValue();
        status.accept((subtract ? "Subtractive" : "Additive") + " turn at position " + machine.getCarriagePosition()
                + ":  " + (subtract ? "\u2212 " : "+ ") + Registers.reading(setting, machine.getSettingDecimals())
                + " " + powerLabel(machine.getCarriagePosition())
                + (setting == 0 ? "   (all sliders at zero \u2014 only the counter moves)" : ""));
    }

    public void setCrankPulled(boolean pulled) {
        if (pulled == machine.isCrankPulled() || refuseWhileBusy()) {
            return;
        }
        machine.setCrankPulled(pulled);
        status.accept(pulled
                ? "Crank pulled up \u2014 turns now subtract (red collar visible)."
                : "Crank pushed down \u2014 turns now add.");
    }

    public void toggleCrank() {
        setCrankPulled(!machine.isCrankPulled());
    }

    public void setCounterReversed(boolean reversed) {
        if (reversed == machine.isCounterReversed() || refuseWhileBusy()) {
            return;
        }
        machine.setCounterReversed(reversed);
        status.accept(reversed
                ? "Reversing lever down \u2014 subtractive turns now count up (division)."
                : "Reversing lever up \u2014 additive turns count up, subtractive turns count down.");
    }

    public void toggleReversing() {
        setCounterReversed(!machine.isCounterReversed());
    }

    // ------------------------------------------------------------------ carriage

    public void setCarriage(int position) {
        if (position == machine.getCarriagePosition() || refuseWhileBusy()) {
            return;
        }
        machine.setCarriagePosition(position);
        reportCarriage(position);
    }

    public void shiftCarriage(int delta) {
        int next = machine.getCarriagePosition() + delta;
        if (next < 1 || next > CurtaMachine.CARRIAGE_POSITIONS) {
            status.accept("The carriage stops at positions 1 and " + CurtaMachine.CARRIAGE_POSITIONS + ".");
            return;
        }
        setCarriage(next);
    }

    public boolean beginCarriageLift() {
        if (refuseWhileBusy()) {
            return false;
        }
        busy = true;
        status.accept("Carriage lifted \u2014 twist it to the position you want and let go.");
        return true;
    }

    public void endCarriageLift(int position) {
        machine.setCarriagePosition(position);
        busy = false;
        reportCarriage(position);
    }

    private void reportCarriage(int position) {
        status.accept("Carriage in position " + position + " \u2014 the setting now enters " + powerLabel(position) + ".");
    }

    // ------------------------------------------------------------------ clearing lever

    public boolean beginSweep() {
        if (refuseWhileBusy()) {
            return false;
        }
        busy = true;
        machine.beginClearSweep();
        return true;
    }

    public void sweepResult(int place) {
        machine.sweepResultPlace(place);
    }

    public void sweepCounter(int place) {
        machine.sweepCounterPlace(place);
    }

    public void endSweep() {
        machine.endClearSweep();
        busy = false;
        status.accept("Clearing lever back in its stop.");
    }

    public void clearResult() {
        if (!refuseWhileBusy()) {
            view.autoSweep(CarriageView.SweepTarget.RESULT, null);
        }
    }

    public void clearCounter() {
        if (!refuseWhileBusy()) {
            view.autoSweep(CarriageView.SweepTarget.COUNTER, null);
        }
    }

    public void clearAll() {
        if (!refuseWhileBusy()) {
            view.autoSweep(CarriageView.SweepTarget.BOTH, null);
        }
    }

    // ------------------------------------------------------------------ undo

    public void undo() {
        if (refuseWhileBusy()) {
            return;
        }
        Change change = machine.undo();
        if (change == null) {
            status.accept("Nothing to undo.");
            return;
        }
        busy = true;
        status.accept("Last operation undone.");
        view.animate(change, () -> busy = false);
    }

    // ------------------------------------------------------------------ setting

    public void setDigit(int slot, int digit) {
        if (machine.getSettingDigit(slot) == digit) {
            return;
        }
        if (busy) {
            status.accept("The sliders are locked while the mechanism moves.");
            return;
        }
        machine.setSettingDigit(slot, digit);
    }

    public void clearSetting() {
        if (refuseWhileBusy()) {
            return;
        }
        machine.clearSetting();
        status.accept("All sliders pushed back to zero.");
    }

    /** @return an error message, or {@code null} when the value was set. */
    public String enterSetting(String text) {
        if (busy) {
            return "The sliders are locked while the mechanism moves.";
        }
        try {
            NumberEntry.Parsed parsed = NumberEntry.parse(text);
            machine.setSettingValue(parsed.value());
            machine.setSettingDecimals(parsed.decimals());
            status.accept("Sliders set to " + Registers.reading(parsed.value(), parsed.decimals()) + ".");
            return null;
        } catch (IllegalArgumentException ex) {
            return ex.getMessage();
        }
    }

    // ------------------------------------------------------------------ decimal markers

    public void toggleSettingMarker(int slider) {
        int d = slider - 1;
        machine.setSettingDecimals(machine.getSettingDecimals() == d ? 0 : d);
    }

    public void toggleResultMarker(int place) {
        int d = place - 1;
        machine.setResultDecimals(machine.getResultDecimals() == d ? 0 : d);
    }

    public void setResultDecimals(int decimals) {
        machine.setResultDecimals(decimals);
    }

    public void setCounterDecimals(int decimals) {
        machine.setCounterDecimals(decimals);
    }

    public void toggleCounterMarker(int place) {
        int d = place - 1;
        machine.setCounterDecimals(machine.getCounterDecimals() == d ? 0 : d);
    }

    public void clearJournal() {
        machine.clearJournal();
        status.accept("Journal cleared.");
    }
}
