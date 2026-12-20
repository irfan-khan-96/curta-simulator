package curta.ui;

import curta.model.Change;
import curta.model.CurtaMachine;
import curta.model.NumberEntry;
import curta.model.Registers;

import java.util.function.Consumer;

/**
 * Mediates between user input and the machine, enforcing the mechanical interlocks: while the crank
 * or the clearing lever is in motion nothing else can be operated. Quick repeated turns are queued
 * (up to two ahead) so holding the turn key works like steady cranking.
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

    private boolean refuseWhileBusy() {
        if (busy) {
            status.accept("The mechanism is moving \u2014 wait until the crank is back at its stop.");
            return true;
        }
        return false;
    }

    private void runAnimated(Change change) {
        busy = true;
        view.animate(change, this::mechanismAtRest);
    }

    private void mechanismAtRest() {
        if (queuedTurns > 0) {
            queuedTurns--;
            doTurn();
        } else {
            busy = false;
        }
    }

    // ------------------------------------------------------------------ crank

    public void turn() {
        if (busy) {
            if (queuedTurns < MAX_QUEUED_TURNS) {
                queuedTurns++;
            }
            return;
        }
        doTurn();
    }

    private void doTurn() {
        Change change = machine.turn();
        boolean subtract = machine.isCrankPulled();
        long setting = machine.getSettingValue();
        status.accept((subtract ? "Subtractive" : "Additive") + " turn at position " + machine.getCarriagePosition()
                + ":  " + (subtract ? "\u2212 " : "+ ") + Registers.reading(setting, machine.getSettingDecimals())
                + " " + powerLabel(machine.getCarriagePosition())
                + (setting == 0 ? "   (sliders are at zero \u2014 only the counter moves)" : ""));
        runAnimated(change);
    }

    public void setCrankPulled(boolean pulled) {
        if (pulled == machine.isCrankPulled() || refuseWhileBusy()) {
            return;
        }
        machine.setCrankPulled(pulled);
        status.accept(pulled
                ? "Crank pulled up \u2014 turns now subtract the setting (red collar visible)."
                : "Crank pushed down \u2014 turns now add the setting.");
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
                ? "Reversing lever down \u2014 subtractive turns now count up (use for division)."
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
        status.accept("Carriage lifted and set to position " + position + " \u2014 the setting now enters "
                + powerLabel(position) + ".");
    }

    public void shiftCarriage(int delta) {
        int next = machine.getCarriagePosition() + delta;
        if (next < 1 || next > CurtaMachine.CARRIAGE_POSITIONS) {
            status.accept("The carriage stops at positions 1 and " + CurtaMachine.CARRIAGE_POSITIONS + ".");
            return;
        }
        setCarriage(next);
    }

    // ------------------------------------------------------------------ clearing & undo

    public void clearResult() {
        if (refuseWhileBusy()) {
            return;
        }
        status.accept("Clearing lever swept across the result register.");
        runAnimated(machine.clearResult());
    }

    public void clearCounter() {
        if (refuseWhileBusy()) {
            return;
        }
        status.accept("Clearing lever swept across the revolution counter.");
        runAnimated(machine.clearCounter());
    }

    public void clearAll() {
        if (refuseWhileBusy()) {
            return;
        }
        status.accept("Clearing lever turned once around \u2014 result and counter cleared.");
        runAnimated(machine.clearAll());
    }

    public void undo() {
        if (refuseWhileBusy()) {
            return;
        }
        Change change = machine.undo();
        if (change == null) {
            status.accept("Nothing to undo.");
            return;
        }
        status.accept("Last operation undone.");
        runAnimated(change);
    }

    // ------------------------------------------------------------------ setting

    public void setDigit(int slot, int digit) {
        if (machine.getSettingDigit(slot) == digit) {
            return;
        }
        if (refuseWhileBusy()) {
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
            return "The sliders are locked while the crank turns.";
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

    public void toggleCounterMarker(int place) {
        int d = place - 1;
        machine.setCounterDecimals(machine.getCounterDecimals() == d ? 0 : d);
    }

    public void clearJournal() {
        machine.clearJournal();
        status.accept("Journal cleared.");
    }
}
