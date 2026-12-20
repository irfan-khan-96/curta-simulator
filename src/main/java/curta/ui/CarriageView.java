package curta.ui;

import curta.model.Change;
import curta.model.CurtaMachine;
import curta.model.WheelMotion;
import curta.ui.Sounds.Sound;
import javafx.animation.AnimationTimer;
import javafx.geometry.VPos;
import javafx.scene.Cursor;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.image.Image;
import javafx.scene.image.PixelWriter;
import javafx.scene.image.WritableImage;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.RadialGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.ArcType;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

import java.util.Random;

/**
 * Top view of the machine, operated by hand:
 * <ul>
 *   <li>grab the crank knob and turn it clockwise (a ratchet blocks it from going back; a turn only
 *       counts once the crank is back at its stop)</li>
 *   <li>click the crank hub to pull the crank up (subtract) or push it down (add)</li>
 *   <li>grab the carriage ring and twist it to lift it into another position</li>
 *   <li>pull the clearing lever: it lifts the carriage, and every wheel it passes is wiped to zero</li>
 *   <li>slide the small white decimal-marker buttons along their groove</li>
 * </ul>
 * The carriage (wheels, clearing ring) really rotates relative to the body; the white arrow on the
 * body marks the result place that receives the units of the setting.
 */
public final class CarriageView extends Region {

    /** What the view asks of the rest of the application. */
    public interface Actions {
        /** Starts a turn; returns the change, or {@code null} when the mechanism is locked. */
        Change beginTurn();

        void turnCompleted();

        boolean beginSweep();

        void sweepResult(int place);

        void sweepCounter(int place);

        void endSweep();

        boolean beginCarriageLift();

        void endCarriageLift(int position);

        void toggleCrankPull();

        /** Decimal marker of the result register slid to after {@code decimals} places (0 = none). */
        void setResultDecimals(int decimals);

        void setCounterDecimals(int decimals);

        void hint(String text);
    }

    /** Which register(s) an automatic clearing sweep should cross. */
    public enum SweepTarget { RESULT, COUNTER, BOTH }

    // ------------------------------------------------------------------ geometry (1000-unit space)

    static final double WHEEL_RADIUS = 350;
    private static final double WINDOW_W = 58;
    private static final double WINDOW_H = 74;
    private static final double RESULT_START_DEG = 195;   // place 15, carriage at position 1
    private static final double RESULT_STEP_DEG = 15;
    private static final double COUNTER_START_DEG = 222;  // place 8
    private static final double COUNTER_STEP_DEG = 96.0 / 7;
    static final double LEFT_STOP = 208.5;                 // clearing-lever stops between the registers
    static final double RIGHT_STOP = 331.5;
    private static final double INDICATOR_DEG = RESULT_START_DEG - 14 * RESULT_STEP_DEG; // -15 deg
    static final double CRANK_REST_DEG = 62;              // screen angle, clockwise from 3 o'clock
    static final double CRANK_LENGTH = 205;

    private static final double TURN_SECONDS = 0.45;
    private static final double LEVER_SPEED = 620;        // deg/s for automatic sweeps
    private static final int RATCHET_TEETH = 12;

    private static final Color RESULT_DIGIT = Color.web("#f4f0e4");
    private static final Color COUNTER_DIGIT = Color.web("#141516");
    private static final Color ACCENT = Color.web("#e0a23a");
    private static final Color SUBTRACT_RED = Color.web("#c62f26");
    private static final Color ENGRAVING = Color.web("#b9b4a8");

    private final CurtaMachine machine;
    private final Actions actions;
    private final Sounds sounds = Sounds.get();
    private final Canvas canvas = new Canvas();
    private final Image grain = makeGrain(256, 7);

    private final Font wheelFont = Font.font("Bahnschrift", FontWeight.SEMI_BOLD, 48);
    private final Font placeFont = Font.font("Bahnschrift", FontWeight.NORMAL, 18);
    private final Font plateFont = Font.font("Bahnschrift", FontWeight.BOLD, 21);
    private final Font smallFont = Font.font("Bahnschrift", FontWeight.NORMAL, 15);

    private boolean guides;
    private Runnable frameListener = () -> { };

    // ------------------------------------------------------------------ crank state

    private enum CrankMode { IDLE, MANUAL, AUTO }

    private CrankMode crankMode = CrankMode.IDLE;
    private double crankProgress;          // 0..1 of the current turn
    private Change turnChange;
    private Runnable autoDone;
    private boolean carriesPlayed;
    private double shownPull;

    // ------------------------------------------------------------------ carriage state

    private double carriageOffset;         // degrees, counter-clockwise positive
    private boolean carriageLifted;
    private double liftAmount;
    private boolean carriageSettling;

    // ------------------------------------------------------------------ clearing lever state

    private enum LeverMode { REST, MANUAL, AUTO }

    private LeverMode leverMode = LeverMode.REST;
    private double leverAngle = LEFT_STOP; // carriage-local degrees (unbounded while moving)
    private double leverTarget;
    private Runnable leverDone;
    private boolean sweepOpen;

    // ------------------------------------------------------------------ wheel animations

    private final double[] resultRollFrom = new double[CurtaMachine.RESULT_DIGITS + 1];
    private final long[] resultRollStart = new long[CurtaMachine.RESULT_DIGITS + 1];
    private final double[] counterRollFrom = new double[CurtaMachine.COUNTER_DIGITS + 1];
    private final long[] counterRollStart = new long[CurtaMachine.COUNTER_DIGITS + 1];
    private static final long ROLL_NANOS = 140_000_000L;

    private Change registerAnim;           // used for undo
    private long registerAnimStart;
    private Runnable registerAnimDone;
    private static final long UNDO_NANOS = 260_000_000L;

    // ------------------------------------------------------------------ input state

    private enum Grab { NONE, CRANK, HUB, LEVER, CARRIAGE, RESULT_MARKER, COUNTER_MARKER }

    private static final double MARKER_RADIUS = 401;
    private static final double CRANK_MAX_SPEED = 1100;   // deg/s the hand can drive an unloaded crank

    // turn kinematics: direct steps, then carries rippling upward
    private WheelMotion resultMotion;
    private WheelMotion counterMotion;
    private int directWheels;
    private double crankMouseAngle;
    private boolean crankHasMouse;
    private long bounceStart;
    private double bounceAmplitude;

    private Grab grab = Grab.NONE;
    private double pressX;
    private double pressY;
    private double pressAngle;
    private double pressOffset;
    private boolean dragged;
    private int detentPosition;

    private double originX;
    private double originY;
    private double unit = 1;

    private long lastFrame;
    private boolean timerRunning;
    private final AnimationTimer timer = new AnimationTimer() {
        @Override
        public void handle(long now) {
            step(now);
        }
    };

    public CarriageView(CurtaMachine machine, Actions actions) {
        this.machine = machine;
        this.actions = actions;
        this.carriageOffset = offsetFor(machine.getCarriagePosition());
        this.shownPull = machine.isCrankPulled() ? 1 : 0;
        getChildren().add(canvas);
        getStyleClass().add("carriage-view");
        setMinSize(300, 300);
        setPrefSize(640, 640);
        setFocusTraversable(true);

        canvas.addEventHandler(MouseEvent.MOUSE_PRESSED, this::onPress);
        canvas.addEventHandler(MouseEvent.MOUSE_DRAGGED, this::onDrag);
        canvas.addEventHandler(MouseEvent.MOUSE_RELEASED, this::onRelease);
        canvas.addEventHandler(MouseEvent.MOUSE_MOVED, this::onMove);
        canvas.addEventHandler(MouseEvent.MOUSE_EXITED, e -> {
            if (grab == Grab.NONE) {
                canvas.setCursor(Cursor.DEFAULT);
                actions.hint(null);
            }
        });
        canvas.addEventHandler(ScrollEvent.SCROLL, this::onScroll);
        machine.addListener(this::onModelChange);
    }

    // ------------------------------------------------------------------ public state for the side view

    /** Screen angle of the crank arm (degrees clockwise from 3 o'clock). */
    public double crankScreenAngle() {
        return rawCrankAngle() + bounceOffset(System.nanoTime());
    }

    private double rawCrankAngle() {
        return CRANK_REST_DEG + 360 * crankProgress;
    }

    /** The crank springs a few degrees past its stop and back when it arrives with speed. */
    private double bounceOffset(long now) {
        if (bounceAmplitude == 0) {
            return 0;
        }
        double t = (now - bounceStart) / 1e9;
        if (t > 0.35) {
            return 0;
        }
        return bounceAmplitude * Math.exp(-t / 0.06) * Math.sin(2 * Math.PI * t / 0.11);
    }

    private void startTurn(Change change) {
        turnChange = change;
        resultMotion = WheelMotion.of(change.resultBefore(), change.resultAfter(), CurtaMachine.RESULT_DIGITS,
                CurtaMachine.RESULT_MODULUS, change.resultDirection() < 0 ? -1 : 1);
        counterMotion = WheelMotion.of(change.counterBefore(), change.counterAfter(), CurtaMachine.COUNTER_DIGITS,
                CurtaMachine.COUNTER_MODULUS, change.counterDirection() < 0 ? -1 : 1);
        directWheels = 0;
        for (int p = 1; p <= CurtaMachine.RESULT_DIGITS; p++) {
            directWheels += resultMotion.directSteps(p) > 0 ? 1 : 0;
        }
        directWheels++; // the counter wheel of the carriage position
        carriesPlayed = false;
    }

    /** How hard the crank is to turn at this point: the drums engaging and every carry add load. */
    private double load(double progress) {
        if (resultMotion == null) {
            return 0;
        }
        double l = 0;
        if (progress > WheelMotion.DIRECT_START && progress < WheelMotion.DIRECT_END) {
            l += 0.05 * directWheels;
        }
        for (int p = 1; p <= CurtaMachine.RESULT_DIGITS; p++) {
            double s = WheelMotion.carryStart(p);
            if (resultMotion.hasCarry(p) && progress > s && progress < s + WheelMotion.CARRY_LENGTH) {
                l += 0.4;
            }
        }
        for (int p = 1; p <= CurtaMachine.COUNTER_DIGITS; p++) {
            double s = WheelMotion.carryStart(p);
            if (counterMotion.hasCarry(p) && progress > s && progress < s + WheelMotion.CARRY_LENGTH) {
                l += 0.3;
            }
        }
        return l;
    }

    public double pullAmount() {
        return shownPull;
    }

    public double carriageOffset() {
        return carriageOffset;
    }

    public double liftAmount() {
        return liftAmount;
    }

    /** Clearing lever angle in screen degrees (clockwise from 3 o'clock). */
    public double leverScreenAngle() {
        return -(leverAngle + carriageOffset);
    }

    public void setFrameListener(Runnable listener) {
        this.frameListener = listener == null ? () -> { } : listener;
    }

    /** Shows the amber reach band and the reversing-lever arrows (assist mode). */
    public void setGuides(boolean guides) {
        this.guides = guides;
        draw();
    }

    public boolean hasPartialTurn() {
        return crankMode == CrankMode.MANUAL && turnChange != null;
    }

    // ------------------------------------------------------------------ operations requested by the controller

    /** Turns the crank once by itself (keyboard or button). */
    public void autoTurn(Change change, Runnable done) {
        startTurn(change);
        crankProgress = 0;
        crankMode = CrankMode.AUTO;
        autoDone = done;
        ensureTimer();
    }

    /** Finishes a turn that was started by hand and left part-way. */
    public void finishPartialTurn() {
        if (hasPartialTurn()) {
            crankMode = CrankMode.AUTO;
            autoDone = actions::turnCompleted;
            grab = Grab.NONE;
            ensureTimer();
        }
    }

    /** Swings the clearing lever across the given register(s) to the next stop. */
    public void autoSweep(SweepTarget target, Runnable done) {
        if (leverMode != LeverMode.REST || !actions.beginSweep()) {
            return;
        }
        sweepOpen = true;
        sounds.play(Sound.LIFT);
        long fromLeft = Math.floorMod(Math.round(leverAngle - LEFT_STOP), 360L);
        boolean atLeft = fromLeft < 2 || fromLeft > 358;
        double delta = switch (target) {
            case BOTH -> -360;
            case RESULT -> atLeft ? -237 : 237;
            case COUNTER -> atLeft ? 123 : -123;
        };
        leverTarget = leverAngle + delta;
        leverMode = LeverMode.AUTO;
        leverDone = done;
        ensureTimer();
    }

    /** Animates the wheels for an undo. */
    public void animate(Change change, Runnable done) {
        registerAnim = change;
        registerAnimStart = System.nanoTime();
        registerAnimDone = done;
        ensureTimer();
    }

    // ------------------------------------------------------------------ model events (sounds for remote changes)

    private void onModelChange(Change change) {
        switch (change.kind()) {
            case CARRIAGE -> {
                if (!carriageLifted && grab != Grab.CARRIAGE) {
                    sounds.play(Sound.LIFT, 0.8f);
                    carriageSettling = true;
                }
                ensureTimer();
            }
            case LEVERS -> {
                double targetPull = machine.isCrankPulled() ? 1 : 0;
                if ((targetPull > 0.5) != (shownPull > 0.5) && Math.abs(targetPull - shownPull) > 0.5) {
                    sounds.play(machine.isCrankPulled() ? Sound.PULL : Sound.PUSH);
                }
                ensureTimer();
            }
            case MARKERS, SETTING, JOURNAL -> draw();
            default -> { }
        }
    }

    // ------------------------------------------------------------------ animation loop

    private void ensureTimer() {
        if (!timerRunning) {
            timerRunning = true;
            lastFrame = System.nanoTime();
            timer.start();
        }
    }

    private void step(long now) {
        double dt = Math.min(0.05, (now - lastFrame) / 1e9);
        lastFrame = now;
        boolean active = false;

        // crank driven by the hand: it follows the mouse, more slowly while it is under load
        if (grab == Grab.CRANK && crankHasMouse && crankMode != CrankMode.AUTO) {
            driveCrankByHand(dt);
        }
        if (bounceAmplitude != 0) {
            if ((now - bounceStart) / 1e9 > 0.35) {
                bounceAmplitude = 0;
            } else {
                active = true;
            }
        }

        // automatic crank motion
        if (crankMode == CrankMode.AUTO) {
            active = true;
            if (advanceCrank(dt / TURN_SECONDS / (1 + load(crankProgress)))) {
                crankMode = CrankMode.IDLE;
                Runnable done = autoDone;
                autoDone = null;
                if (done != null) {
                    done.run();
                }
            }
        }

        // crank pulled up / pushed down
        double targetPull = machine.isCrankPulled() ? 1 : 0;
        if (shownPull != targetPull) {
            shownPull = approach(shownPull, targetPull, dt * 10);
            active = true;
        }

        // carriage settling into its niche
        double targetOffset = offsetFor(machine.getCarriagePosition());
        if (grab != Grab.CARRIAGE && carriageOffset != targetOffset) {
            carriageOffset = approach(carriageOffset, targetOffset, dt * 12);
            if (carriageOffset == targetOffset && carriageSettling) {
                carriageSettling = false;
                sounds.play(Sound.DROP, 0.8f);
            }
            active = true;
        } else if (carriageSettling && grab != Grab.CARRIAGE && !carriageLifted) {
            carriageSettling = false;
            sounds.play(Sound.DROP, 0.8f);
        }
        // the carriage is up while it is being twisted, settling, or while the clearing lever works
        double targetLift = (grab == Grab.CARRIAGE && dragged) || carriageSettling || leverMode != LeverMode.REST ? 1 : 0;
        if (liftAmount != targetLift) {
            liftAmount = approach(liftAmount, targetLift, dt * 14);
            active = true;
        }

        // clearing lever moving by itself
        if (leverMode == LeverMode.AUTO) {
            active = true;
            double remaining = leverTarget - leverAngle;
            double stepDeg = Math.signum(remaining) * Math.min(Math.abs(remaining), LEVER_SPEED * dt);
            moveLever(leverAngle + stepDeg);
            if (Math.abs(leverTarget - leverAngle) < 1e-6) {
                leverArrived();
            }
        }

        // wheel rolls (clearing) and undo animation
        if (anyRoll(now)) {
            active = true;
        }
        if (registerAnim != null) {
            if (now - registerAnimStart >= UNDO_NANOS) {
                registerAnim = null;
                Runnable done = registerAnimDone;
                registerAnimDone = null;
                if (done != null) {
                    done.run();
                }
            } else {
                active = true;
            }
        }

        draw();
        frameListener.run();
        if (!active && grab == Grab.NONE) {
            timer.stop();
            timerRunning = false;
        }
    }

    private boolean anyRoll(long now) {
        for (int p = 1; p <= CurtaMachine.RESULT_DIGITS; p++) {
            if (resultRollStart[p] != 0 && now - resultRollStart[p] < ROLL_NANOS) {
                return true;
            }
        }
        for (int p = 1; p <= CurtaMachine.COUNTER_DIGITS; p++) {
            if (counterRollStart[p] != 0 && now - counterRollStart[p] < ROLL_NANOS) {
                return true;
            }
        }
        return false;
    }

    private static double approach(double value, double target, double rate) {
        double moved = value + (target - value) * Math.min(1, rate);
        return Math.abs(target - moved) < 0.003 ? target : moved;
    }

    private static double offsetFor(int position) {
        return -(position - 1) * RESULT_STEP_DEG;
    }

    private static int positionFor(double offset) {
        int p = (int) Math.round(-offset / RESULT_STEP_DEG) + 1;
        return Math.max(1, Math.min(CurtaMachine.CARRIAGE_POSITIONS, p));
    }

    // ------------------------------------------------------------------ crank mechanics

    /**
     * Moves the crank forward. Returns true when a turn has just been completed (crank back at its stop).
     */
    private boolean advanceCrank(double amount) {
        if (amount <= 0) {
            return false;
        }
        double before = crankProgress;
        double after = Math.min(1, before + amount);
        crankProgress = after;

        // ratchet teeth
        int teethBefore = (int) Math.floor(before * RATCHET_TEETH);
        int teethAfter = (int) Math.floor(after * RATCHET_TEETH);
        for (int t = teethBefore; t < teethAfter && t < RATCHET_TEETH - 1; t++) {
            sounds.play(Sound.TICK, 0.55f);
        }
        // the stepped drums engage: the wheels that receive a digit step together
        double mid = (WheelMotion.DIRECT_START + WheelMotion.DIRECT_END) / 2;
        if (!carriesPlayed && before < mid && after >= mid && resultMotion != null) {
            carriesPlayed = true;
            for (int i = 0; i < Math.min(directWheels, 6); i++) {
                sounds.play(Sound.CARRY, 0.5f, i * 6);
            }
        }
        // then each tens-carry clicks in, from the units upward
        if (resultMotion != null) {
            for (int p = 1; p <= CurtaMachine.RESULT_DIGITS; p++) {
                double s = WheelMotion.carryStart(p);
                if (before < s && after >= s && (resultMotion.hasCarry(p)
                        || (p <= CurtaMachine.COUNTER_DIGITS && counterMotion.hasCarry(p)))) {
                    sounds.play(Sound.CARRY, 0.8f);
                }
            }
        }
        if (after >= 1) {
            sounds.play(Sound.CLUNK);
            crankProgress = 0;
            turnChange = null;
            resultMotion = null;
            counterMotion = null;
            carriesPlayed = false;
            bounceStart = System.nanoTime();
            bounceAmplitude = Math.min(9, 2.5 + amount * 360 * 0.25);
            return true;
        }
        return false;
    }

    /** One frame of the hand pulling the crank towards the mouse. */
    private void driveCrankByHand(double dt) {
        double delta = normalize180(crankMouseAngle - rawCrankAngle());
        if (delta <= 0) {
            return; // the ratchet only lets the crank go clockwise
        }
        if (turnChange == null) {
            if (delta < 8) {
                return; // the crank sits in its stop until it is pushed on deliberately
            }
            Change change = actions.beginTurn();
            if (change == null) {
                grab = Grab.NONE;
                crankHasMouse = false;
                canvas.setCursor(Cursor.DEFAULT);
                return;
            }
            startTurn(change);
            crankMode = CrankMode.MANUAL;
        }
        double speed = CRANK_MAX_SPEED / (1 + load(crankProgress));
        double move = Math.min(delta, speed * dt);
        if (advanceCrank(move / 360.0)) {
            // back in its stop; keep pushing to start the next turn
            crankMode = CrankMode.IDLE;
            actions.turnCompleted();
        }
    }

    // ------------------------------------------------------------------ clearing lever mechanics

    private void moveLever(double newAngle) {
        double from = leverAngle;
        leverAngle = newAngle;
        if (!sweepOpen || from == newAngle) {
            return;
        }
        double lo = Math.min(from, newAngle);
        double hi = Math.max(from, newAngle);
        boolean forward = newAngle > from;
        for (int p = 1; p <= CurtaMachine.RESULT_DIGITS; p++) {
            if (crossed(resultDeg(p), lo, hi, forward)) {
                long now = System.nanoTime();
                resultRollFrom[p] = machine.getResultDigit(p);
                resultRollStart[p] = now;
                actions.sweepResult(p);
                sounds.play(Sound.SWEEP, 0.6f);
            }
        }
        for (int p = 1; p <= CurtaMachine.COUNTER_DIGITS; p++) {
            if (crossed(counterDeg(p), lo, hi, forward)) {
                long now = System.nanoTime();
                counterRollFrom[p] = machine.getCounterDigit(p);
                counterRollStart[p] = now;
                actions.sweepCounter(p);
                sounds.play(Sound.SWEEP, 0.6f);
            }
        }
    }

    private static boolean crossed(double wheelDeg, double lo, double hi, boolean forward) {
        double w = Math.floorMod((long) Math.floor(wheelDeg * 1000), 360_000L) / 1000.0;
        double k = Math.ceil((lo - w) / 360.0);
        double c = w + 360 * k;
        if (c == lo && forward) {
            c += 360;
        }
        return forward ? (c > lo && c <= hi) : (c >= lo && c < hi);
    }

    private double nearestStop(double angle) {
        double best = angle;
        double bestDist = Double.MAX_VALUE;
        for (double stop : new double[]{LEFT_STOP, RIGHT_STOP}) {
            double k = Math.round((angle - stop) / 360.0);
            for (double kk = k - 1; kk <= k + 1; kk++) {
                double s = stop + 360 * kk;
                double d = Math.abs(s - angle);
                if (d < bestDist) {
                    bestDist = d;
                    best = s;
                }
            }
        }
        return best;
    }

    private void leverArrived() {
        leverMode = LeverMode.REST;
        double norm = leverAngle % 360;
        if (norm < 0) {
            norm += 360;
        }
        leverAngle = norm;
        sounds.play(Sound.SNAP, 0.8f);
        sounds.play(Sound.DROP, 0.7f, 80); // the carriage drops back into its niche
        if (sweepOpen) {
            sweepOpen = false;
            actions.endSweep();
        }
        Runnable done = leverDone;
        leverDone = null;
        if (done != null) {
            done.run();
        }
    }

    // ------------------------------------------------------------------ angles

    private static double resultDeg(double place) {
        return RESULT_START_DEG - (CurtaMachine.RESULT_DIGITS - place) * RESULT_STEP_DEG;
    }

    private static double counterDeg(double place) {
        return COUNTER_START_DEG + (CurtaMachine.COUNTER_DIGITS - place) * COUNTER_STEP_DEG;
    }

    private static double px(double radius, double deg) {
        return radius * Math.cos(Math.toRadians(deg));
    }

    private static double py(double radius, double deg) {
        return -radius * Math.sin(Math.toRadians(deg));
    }

    private static double normalize180(double deg) {
        double d = deg % 360;
        if (d > 180) {
            d -= 360;
        } else if (d <= -180) {
            d += 360;
        }
        return d;
    }

    // ------------------------------------------------------------------ layout & drawing

    @Override
    protected void layoutChildren() {
        double w = getWidth();
        double h = getHeight();
        if (canvas.getWidth() != w || canvas.getHeight() != h) {
            canvas.setWidth(w);
            canvas.setHeight(h);
        }
        draw();
    }

    private void draw() {
        double w = canvas.getWidth();
        double h = canvas.getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        GraphicsContext g = canvas.getGraphicsContext2D();
        g.clearRect(0, 0, w, h);
        unit = Math.min(w, h) / 1040.0;
        originX = w / 2;
        originY = h / 2;

        g.save();
        g.translate(originX, originY);
        g.scale(unit, unit);

        drawBody(g);
        drawIndicator(g);

        g.save();
        double lift = liftAmount;
        if (lift > 0) {
            g.translate(-6 * lift, -10 * lift);
            g.scale(1 + 0.012 * lift, 1 + 0.012 * lift);
        }
        drawCarriage(g, lift);
        drawRegisters(g);
        drawClearingLever(g);
        g.restore();

        drawTopPlate(g);
        drawCrank(g);
        g.restore();
    }

    private void drawBody(GraphicsContext g) {
        // shadow on the table
        g.setFill(new RadialGradient(0, 0, 18, 34, 530, false, CycleMethod.NO_CYCLE,
                new Stop(0.80, Color.rgb(0, 0, 0, 0.6)), new Stop(1, Color.rgb(0, 0, 0, 0))));
        g.fillOval(-512, -496, 1060, 1060);

        // body shoulder (crinkle black) with knurled grip
        g.setFill(new RadialGradient(0, 0, -150, -190, 720, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#3b3e43")), new Stop(0.6, Color.web("#1d1e21")), new Stop(1, Color.web("#0c0c0d"))));
        g.fillOval(-488, -488, 976, 976);
        texture(g, 488, 0.35);
        g.setLineWidth(2.4);
        for (int i = 0; i < 260; i++) {
            double a = i * (360.0 / 260);
            double light = 0.5 + 0.5 * Math.cos(Math.toRadians(a + 130));
            g.setStroke(Color.gray(0.07 + 0.26 * light, 0.95));
            g.strokeLine(px(474, a), py(474, a), px(487, a), py(487, a));
        }
        g.setStroke(Color.rgb(255, 255, 255, 0.07));
        g.setLineWidth(1.5);
        g.strokeOval(-472, -472, 944, 944);
        rimLight(g, 487, 0.32);
    }

    /** A thin highlight where the key light (upper left) catches an edge. */
    private static void rimLight(GraphicsContext g, double radius, double strength) {
        g.setLineCap(StrokeLineCap.ROUND);
        for (int i = 0; i < 3; i++) {
            g.setStroke(Color.rgb(255, 250, 240, strength / (1 + i * 1.6)));
            g.setLineWidth(2.2 + i * 3);
            g.strokeArc(-radius, -radius, 2 * radius, 2 * radius, 105 - i * 6, 95 + i * 12, ArcType.OPEN);
        }
        g.setLineCap(StrokeLineCap.BUTT);
    }

    private void texture(GraphicsContext g, double radius, double alpha) {
        g.save();
        g.beginPath();
        g.arc(0, 0, radius, radius, 0, 360);
        g.closePath();
        g.clip();
        g.setGlobalAlpha(alpha);
        for (double x = -radius; x < radius; x += 256) {
            for (double y = -radius; y < radius; y += 256) {
                g.drawImage(grain, x, y);
            }
        }
        g.setGlobalAlpha(1);
        g.restore();
    }

    private void drawIndicator(GraphicsContext g) {
        double a = INDICATOR_DEG;
        double ca = Math.cos(Math.toRadians(a));
        double sa = -Math.sin(Math.toRadians(a));
        double tx = -sa;
        double ty = ca;
        double tipR = 446;
        double baseR = 468;
        double half = 12;
        g.setFill(Color.web("#f6f2e8"));
        g.fillPolygon(new double[]{ca * tipR, ca * baseR + tx * half, ca * baseR - tx * half},
                new double[]{sa * tipR, sa * baseR + ty * half, sa * baseR - ty * half}, 3);
    }

    private void drawCarriage(GraphicsContext g, double lift) {
        double off = carriageOffset;
        // carriage disc, with a stronger shadow when lifted
        g.setFill(Color.rgb(0, 0, 0, 0.45 + 0.25 * lift));
        g.fillOval(-446 + 6 * lift, -446 + 14 * lift, 892, 892);
        g.setFill(new RadialGradient(0, 0, -110, -150, 600, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#34373c")), new Stop(0.65, Color.web("#1b1c1f")), new Stop(1, Color.web("#0f1011"))));
        g.fillOval(-442, -442, 884, 884);
        texture(g, 442, 0.3);
        rimLight(g, 441, 0.22);

        // engraved ring for the wheels
        g.setStroke(Color.web("#0a0a0b"));
        g.setLineWidth(110);
        g.strokeOval(-WHEEL_RADIUS, -WHEEL_RADIUS, 2 * WHEEL_RADIUS, 2 * WHEEL_RADIUS);
        g.setStroke(Color.rgb(255, 255, 255, 0.05));
        g.setLineWidth(1.5);
        g.strokeOval(-WHEEL_RADIUS - 56, -WHEEL_RADIUS - 56, 2 * (WHEEL_RADIUS + 56), 2 * (WHEEL_RADIUS + 56));
        g.strokeOval(-WHEEL_RADIUS + 56, -WHEEL_RADIUS + 56, 2 * (WHEEL_RADIUS - 56), 2 * (WHEEL_RADIUS - 56));

        if (guides) {
            int pos = positionFor(off);
            double top = Math.min(pos + CurtaMachine.SETTING_DIGITS - 1, CurtaMachine.RESULT_DIGITS);
            double start = resultDeg(pos) + off - RESULT_STEP_DEG / 2;
            double extent = resultDeg(top) - resultDeg(pos) + RESULT_STEP_DEG;
            g.setLineCap(StrokeLineCap.BUTT);
            g.setStroke(Color.rgb(224, 162, 58, 0.16));
            g.setLineWidth(106);
            g.strokeArc(-WHEEL_RADIUS, -WHEEL_RADIUS, 2 * WHEEL_RADIUS, 2 * WHEEL_RADIUS, start, extent, ArcType.OPEN);
            g.setStroke(Color.rgb(224, 162, 58, 0.28));
            g.strokeArc(-WHEEL_RADIUS, -WHEEL_RADIUS, 2 * WHEEL_RADIUS, 2 * WHEEL_RADIUS,
                    counterDeg(pos) + off - COUNTER_STEP_DEG / 2, COUNTER_STEP_DEG, ArcType.OPEN);
        }

        // engraved place numbers
        g.setFont(placeFont);
        g.setTextAlign(TextAlignment.CENTER);
        g.setTextBaseline(VPos.CENTER);
        g.setFill(ENGRAVING);
        for (int p = 1; p <= CurtaMachine.RESULT_DIGITS; p++) {
            double a = resultDeg(p) + off;
            g.fillText(Integer.toString(p), px(424, a), py(424, a));
        }
        g.setFont(smallFont);
        for (int p = 1; p <= CurtaMachine.COUNTER_DIGITS; p++) {
            double a = counterDeg(p) + off;
            g.fillText(Integer.toString(p), px(424, a), py(424, a));
        }

        if (guides) {
            double gap = (resultDeg(1) + 360 + counterDeg(1)) / 2 + off;
            double cx = px(WHEEL_RADIUS, gap);
            double cy = py(WHEEL_RADIUS, gap);
            boolean reversed = machine.isCounterReversed();
            g.setFill(reversed ? ACCENT : Color.web("#8d939b"));
            drawArrow(g, cx - 11, cy, true);
            drawArrow(g, cx + 11, cy, !reversed);
        }
    }

    private static void drawArrow(GraphicsContext g, double x, double y, boolean up) {
        double s = up ? -1 : 1;
        g.fillPolygon(new double[]{x - 8, x + 8, x}, new double[]{y + s * 2, y + s * 2, y + s * 16}, 3);
        g.fillRect(x - 2.5, y - (up ? 2 : 14), 5, 16);
    }

    private void drawRegisters(GraphicsContext g) {
        long now = System.nanoTime();
        double off = carriageOffset;
        long result = machine.getResult();
        long counter = machine.getCounter();
        Change turn = turnChange;
        double progress = crankProgress;
        Change undo = registerAnim;
        double undoT = undo == null ? 1 : Math.min(1, (now - registerAnimStart) / (double) UNDO_NANOS);

        // JavaFX canvas quirk: the first clipped, gradient-filled shape after the textured carriage is
        // rendered washed out. A throw-away clipped draw absorbs it so every wheel looks the same.
        g.save();
        g.beginPath();
        g.rect(0, 0, 1, 1);
        g.closePath();
        g.clip();
        g.setFill(Color.TRANSPARENT);
        g.fillRect(0, 0, 1, 1);
        g.restore();

        for (int p = 1; p <= CurtaMachine.RESULT_DIGITS; p++) {
            double v;
            if (turn != null) {
                v = resultMotion.value(p, progress);
            } else if (undo != null) {
                v = wheelValue(undo.resultBefore(), undo.resultAfter(), p, 0, smooth(undoT));
            } else if (resultRollStart[p] != 0 && now - resultRollStart[p] < ROLL_NANOS) {
                double t = (now - resultRollStart[p]) / (double) ROLL_NANOS;
                v = resultRollFrom[p] * (1 - smooth(t));
            } else {
                v = result / CurtaMachine.pow10(p - 1) % 10;
            }
            double a = resultDeg(p) + off;
            drawWheel(g, px(WHEEL_RADIUS, a), py(WHEEL_RADIUS, a), v, true);
        }
        for (int p = 1; p <= CurtaMachine.COUNTER_DIGITS; p++) {
            double v;
            if (turn != null) {
                v = counterMotion.value(p, progress);
            } else if (undo != null) {
                v = wheelValue(undo.counterBefore(), undo.counterAfter(), p, 0, smooth(undoT));
            } else if (counterRollStart[p] != 0 && now - counterRollStart[p] < ROLL_NANOS) {
                double t = (now - counterRollStart[p]) / (double) ROLL_NANOS;
                v = counterRollFrom[p] * (1 - smooth(t));
            } else {
                v = counter / CurtaMachine.pow10(p - 1) % 10;
            }
            double a = counterDeg(p) + off;
            drawWheel(g, px(WHEEL_RADIUS, a), py(WHEEL_RADIUS, a), v, false);
        }

        drawMarker(g, resultMarkerDeg(machine.getResultDecimals()) + off, grab == Grab.RESULT_MARKER);
        drawMarker(g, counterMarkerDeg(machine.getCounterDecimals()) + off, grab == Grab.COUNTER_MARKER);
    }

    private static double smooth(double t) {
        t = Math.max(0, Math.min(1, t));
        return t * t * (3 - 2 * t);
    }

    private static double wheelValue(long before, long after, int place, int direction, double t) {
        long q = CurtaMachine.pow10(place - 1);
        int from = (int) (before / q % 10);
        int to = (int) (after / q % 10);
        if (from == to) {
            return to;
        }
        int dir = direction;
        if (dir == 0) {
            dir = Math.floorMod(to - from, 10) <= 5 ? 1 : -1;
        }
        int steps = dir > 0 ? Math.floorMod(to - from, 10) : Math.floorMod(from - to, 10);
        return from + dir * steps * t;
    }

    private void drawMarker(GraphicsContext g, double deg, boolean held) {
        g.save();
        g.translate(px(MARKER_RADIUS, deg), py(MARKER_RADIUS, deg));
        g.rotate(-deg + 90); // long side along the groove
        g.setFill(Color.rgb(0, 0, 0, 0.6));
        g.fillRoundRect(-11, -5, 24, 13, 7, 7);
        g.setFill(new LinearGradient(0, -7, 0, 7, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web(held ? "#ffffff" : "#fbf8f0")), new Stop(1, Color.web("#a9a397"))));
        g.fillRoundRect(-12, -7, 24, 13, 7, 7);
        g.setStroke(Color.rgb(0, 0, 0, 0.35));
        g.setLineWidth(1);
        g.strokeLine(0, -4, 0, 4);
        g.restore();
    }
    private void drawWheel(GraphicsContext g, double cx, double cy, double value, boolean dark) {
        double x = cx - WINDOW_W / 2;
        double y = cy - WINDOW_H / 2;
        g.setGlobalAlpha(1);

        // bezel
        g.setFill(new LinearGradient(0, y - 6, 0, y + WINDOW_H + 6, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#000000")), new Stop(1, Color.web("#2a2c30"))));
        g.fillRoundRect(x - 5, y - 5, WINDOW_W + 10, WINDOW_H + 10, 16, 16);

        g.save();
        g.beginPath();
        g.rect(x, y, WINDOW_W, WINDOW_H);
        g.closePath();
        g.clip();

        Color mid = dark ? Color.web("#1e1f22") : Color.web("#ede7d6");
        Color edge = dark ? Color.web("#030303") : Color.web("#8f897c");
        g.setFill(new LinearGradient(0, y, 0, y + WINDOW_H, false, CycleMethod.NO_CYCLE,
                new Stop(0, edge), new Stop(0.5, mid), new Stop(1, edge)));
        g.fillRect(x, y, WINDOW_W, WINDOW_H);

        double base = Math.floor(value);
        double frac = value - base;
        int digit = (int) Math.floorMod((long) base, 10L);
        int next = (digit + 1) % 10;
        double pitch = WINDOW_H * 0.9;
        g.setFont(wheelFont);
        g.setTextAlign(TextAlignment.CENTER);
        g.setTextBaseline(VPos.CENTER);
        g.setFill(dark ? RESULT_DIGIT : COUNTER_DIGIT);
        g.fillText(Integer.toString(digit), cx, cy + 2 - frac * pitch);
        if (frac > 0.0001) {
            g.fillText(Integer.toString(next), cx, cy + 2 + (1 - frac) * pitch);
        }
        // cylinder shading over the digits
        g.setFill(new LinearGradient(0, y, 0, y + WINDOW_H, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.rgb(0, 0, 0, 0.55)), new Stop(0.28, Color.rgb(0, 0, 0, 0)),
                new Stop(0.72, Color.rgb(0, 0, 0, 0)), new Stop(1, Color.rgb(0, 0, 0, 0.55))));
        g.fillRect(x, y, WINDOW_W, WINDOW_H);
        // glass
        g.setFill(new LinearGradient(0, y, 0, y + WINDOW_H * 0.45, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.rgb(255, 255, 255, dark ? 0.12 : 0.28)), new Stop(1, Color.rgb(255, 255, 255, 0))));
        g.fillRect(x, y, WINDOW_W, WINDOW_H * 0.45);
        g.restore();
    }

    private void drawClearingLever(GraphicsContext g) {
        double a = leverAngle + carriageOffset;
        // clearing ring
        g.setStroke(new LinearGradient(-440, -440, 440, 440, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#7b8088")), new Stop(1, Color.web("#2f3237"))));
        g.setLineWidth(6);
        g.strokeOval(-436, -436, 872, 872);

        g.save();
        g.rotate(-a);
        boolean held = grab == Grab.LEVER;
        g.setFill(Color.rgb(0, 0, 0, 0.55));
        g.fillRoundRect(408, -13, 72, 36, 14, 14);
        g.setFill(new LinearGradient(0, -16, 0, 16, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web(held ? "#f1f3f6" : "#dfe2e7")), new Stop(0.5, Color.web("#8e939b")),
                new Stop(1, Color.web("#50555c"))));
        g.fillRoundRect(404, -16, 74, 32, 14, 14);
        g.setStroke(Color.rgb(0, 0, 0, 0.35));
        g.setLineWidth(1.6);
        for (int i = 0; i < 5; i++) {
            g.strokeLine(436 + i * 7, -10, 436 + i * 7, 10);
        }
        g.restore();
    }

    private void drawTopPlate(GraphicsContext g) {
        g.setFill(new RadialGradient(0, 0, -70, -100, 380, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#45484e")), new Stop(0.6, Color.web("#232529")), new Stop(1, Color.web("#151619"))));
        g.fillOval(-288, -288, 576, 576);
        // machined concentric finish
        g.setLineWidth(1);
        for (int r = 100; r < 288; r += 6) {
            g.setStroke(Color.rgb(255, 255, 255, (r / 6) % 2 == 0 ? 0.03 : 0.012));
            g.strokeOval(-r, -r, 2 * r, 2 * r);
        }
        g.setStroke(Color.rgb(0, 0, 0, 0.85));
        g.setLineWidth(3);
        g.strokeOval(-288, -288, 576, 576);
        g.setStroke(Color.rgb(255, 255, 255, 0.08));
        g.setLineWidth(1.2);
        g.strokeOval(-284, -284, 568, 568);

        g.setFont(plateFont);
        g.setTextAlign(TextAlignment.CENTER);
        g.setTextBaseline(VPos.CENTER);
        g.setFill(Color.rgb(230, 225, 214, 0.5));
        g.fillText("T Y P E   I I", 0, -170);
    }

    private void drawCrank(GraphicsContext g) {
        double pull = shownPull;
        // red collar revealed when the crank is pulled up
        if (pull > 0.001) {
            double r = 66 + 20 * pull;
            g.setFill(SUBTRACT_RED.deriveColor(0, 1, 1, 0.3 + 0.7 * pull));
            g.fillOval(-r, -r, 2 * r, 2 * r);
            g.setStroke(Color.rgb(0, 0, 0, 0.4));
            g.setLineWidth(2);
            g.strokeOval(-r, -r, 2 * r, 2 * r);
        }

        double lift = 8 + 16 * pull;
        double angle = crankScreenAngle();
        g.save();
        g.rotate(angle);

        // shadows
        g.setFill(Color.rgb(0, 0, 0, 0.45));
        g.fillRoundRect(-30 + lift * 0.7, -22 + lift, CRANK_LENGTH + 60, 44, 44, 44);
        g.fillOval(CRANK_LENGTH - 44 + lift * 0.7, -44 + lift, 88, 88);

        // arm
        g.setFill(new LinearGradient(0, -22, 0, 22, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#686c73")), new Stop(0.35, Color.web("#30333a")), new Stop(1, Color.web("#101114"))));
        g.fillRoundRect(-30, -21, CRANK_LENGTH + 60, 42, 42, 42);
        g.setStroke(Color.rgb(255, 255, 255, 0.14));
        g.setLineWidth(1.5);
        g.strokeRoundRect(-30, -21, CRANK_LENGTH + 60, 42, 42, 42);

        // knurled knob
        double kr = 42 * (1 + 0.06 * pull);
        boolean held = grab == Grab.CRANK;
        g.setFill(new RadialGradient(0, 0, CRANK_LENGTH - 14, -14, kr * 1.35, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web(held ? "#6a6e75" : "#585b61")), new Stop(1, Color.web("#0b0c0d"))));
        g.fillOval(CRANK_LENGTH - kr, -kr, 2 * kr, 2 * kr);
        g.setStroke(Color.rgb(255, 255, 255, 0.07));
        g.setLineWidth(1.2);
        for (int i = 0; i < 28; i++) {
            double a = i * (360.0 / 28);
            g.strokeLine(CRANK_LENGTH + px(kr - 7, a), py(kr - 7, a), CRANK_LENGTH + px(kr - 1, a), py(kr - 1, a));
        }
        g.setFill(new RadialGradient(0, 0, CRANK_LENGTH - 6, -8, 26, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#4a4d53")), new Stop(1, Color.web("#16171a"))));
        g.fillOval(CRANK_LENGTH - 24, -24, 48, 48);
        g.restore();

        // hub
        g.setFill(new RadialGradient(0, 0, -16, -20, 84, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#d5d8de")), new Stop(0.5, Color.web("#727780")), new Stop(1, Color.web("#2a2c31"))));
        g.fillOval(-62, -62, 124, 124);
        g.setStroke(Color.rgb(0, 0, 0, 0.6));
        g.setLineWidth(2);
        g.strokeOval(-62, -62, 124, 124);
        g.setFill(Color.web("#1a1b1e"));
        g.fillOval(-14, -14, 28, 28);
    }

    // ------------------------------------------------------------------ input

    private double localX(double mx) {
        return (mx - originX) / unit;
    }

    private double localY(double my) {
        return (my - originY) / unit;
    }

    /** Screen angle (degrees, clockwise from 3 o'clock) of a point. */
    private static double screenAngle(double x, double y) {
        return Math.toDegrees(Math.atan2(y, x));
    }

    private Grab hitGrab(double x, double y) {
        double r = Math.hypot(x, y);
        double ka = Math.toRadians(crankScreenAngle());
        double kx = Math.cos(ka) * CRANK_LENGTH;
        double ky = Math.sin(ka) * CRANK_LENGTH;
        if (Math.hypot(x - kx, y - ky) < 56) {
            return Grab.CRANK;
        }
        if (r < 72) {
            return Grab.HUB;
        }
        double la = leverAngle + carriageOffset;
        if (Math.hypot(x - px(441, la), y - py(441, la)) < 46) {
            return Grab.LEVER;
        }
        if (nearMarker(x, y, resultMarkerDeg(machine.getResultDecimals()))) {
            return Grab.RESULT_MARKER;
        }
        if (nearMarker(x, y, counterMarkerDeg(machine.getCounterDecimals()))) {
            return Grab.COUNTER_MARKER;
        }
        if (r >= 290 && r <= 446) {
            return Grab.CARRIAGE;
        }
        return Grab.NONE;
    }

    private void onPress(MouseEvent e) {
        if (e.getButton() != MouseButton.PRIMARY) {
            return;
        }
        requestFocus();
        double x = localX(e.getX());
        double y = localY(e.getY());
        pressX = e.getX();
        pressY = e.getY();
        dragged = false;
        grab = hitGrab(x, y);
        pressAngle = screenAngle(x, y);
        pressOffset = carriageOffset;
        detentPosition = machine.getCarriagePosition();
        if (grab == Grab.CRANK && crankMode == CrankMode.AUTO) {
            grab = Grab.NONE;
        }
        crankHasMouse = false;
        if (grab == Grab.LEVER && leverMode == LeverMode.AUTO) {
            grab = Grab.NONE;
        }
        if (grab != Grab.NONE) {
            canvas.setCursor(Cursor.CLOSED_HAND);
            ensureTimer();
        }
    }

    private void onDrag(MouseEvent e) {
        if (grab == Grab.NONE) {
            return;
        }
        double x = localX(e.getX());
        double y = localY(e.getY());
        if (!dragged && Math.hypot(e.getX() - pressX, e.getY() - pressY) < 4) {
            return;
        }
        boolean firstMove = !dragged;
        dragged = true;
        switch (grab) {
            case CRANK -> dragCrank(x, y);
            case LEVER -> dragLever(x, y, firstMove);
            case CARRIAGE -> dragCarriage(x, y, firstMove);
            case RESULT_MARKER, COUNTER_MARKER -> dragMarker(x, y);
            default -> { }
        }
    }

    private void dragCrank(double x, double y) {
        if (Math.hypot(x, y) < 30) {
            return; // too close to the axis to read a direction
        }
        crankMouseAngle = screenAngle(x, y);
        crankHasMouse = true;
        ensureTimer();
    }

    private void dragLever(double x, double y, boolean firstMove) {
        if (firstMove) {
            if (!actions.beginSweep()) {
                grab = Grab.NONE;
                canvas.setCursor(Cursor.DEFAULT);
                return;
            }
            sweepOpen = true;
            leverMode = LeverMode.MANUAL;
            sounds.play(Sound.LIFT); // pulling the lever lifts the carriage off its niche
        }
        double local = -screenAngle(x, y) - carriageOffset; // to counter-clockwise carriage degrees
        double delta = normalize180(local - leverAngle);
        delta = Math.max(-40, Math.min(40, delta));
        moveLever(leverAngle + delta);
        draw();
    }

    private void dragCarriage(double x, double y, boolean firstMove) {
        if (firstMove) {
            if (!actions.beginCarriageLift()) {
                grab = Grab.NONE;
                canvas.setCursor(Cursor.DEFAULT);
                return;
            }
            carriageLifted = true;
            sounds.play(Sound.LIFT);
        }
        double delta = -normalize180(screenAngle(x, y) - pressAngle); // screen clockwise -> negative offset
        double offset = pressOffset + delta;
        double min = offsetFor(CurtaMachine.CARRIAGE_POSITIONS);
        offset = Math.max(min - 4, Math.min(4, offset));
        carriageOffset = offset;
        int pos = positionFor(offset);
        if (pos != detentPosition) {
            detentPosition = pos;
            sounds.play(Sound.DETENT, 0.8f);
        }
        draw();
        frameListener.run();
    }

    private void onRelease(MouseEvent e) {
        if (e.getButton() != MouseButton.PRIMARY) {
            return;
        }
        Grab released = grab;
        grab = Grab.NONE;
        crankHasMouse = false;
        canvas.setCursor(Cursor.DEFAULT);
        double x = localX(e.getX());
        double y = localY(e.getY());

        switch (released) {
            case HUB -> {
                if (!dragged) {
                    actions.toggleCrankPull();
                }
            }
            case LEVER -> {
                if (dragged && leverMode == LeverMode.MANUAL) {
                    leverTarget = nearestStop(leverAngle);
                    leverMode = LeverMode.AUTO;
                    leverDone = null;
                }
            }
            case CARRIAGE -> {
                if (dragged && carriageLifted) {
                    carriageSettling = true;
                    actions.endCarriageLift(positionFor(carriageOffset)); // model fires while still "lifted"
                    carriageLifted = false;
                }
            }
            case CRANK -> {
                if (hasPartialTurn()) {
                    actions.hint("Finish the turn \u2014 the crank must come round to its stop before anything else moves.");
                }
            }
            default -> { }
        }
        ensureTimer();
    }

    /** Carriage-local angle of the result marker after {@code decimals} places (0 = right of the units). */
    private static double resultMarkerDeg(int decimals) {
        return resultDeg(decimals + 0.5);
    }

    private static double counterMarkerDeg(int decimals) {
        return counterDeg(decimals + 0.5);
    }

    private boolean nearMarker(double x, double y, double localDeg) {
        double a = localDeg + carriageOffset;
        return Math.hypot(x - px(MARKER_RADIUS, a), y - py(MARKER_RADIUS, a)) < 20;
    }

    /** Slides a decimal marker along its groove; it clicks into the gap between two wheels. */
    private void dragMarker(double x, double y) {
        double local = -screenAngle(x, y) - carriageOffset;
        boolean result = grab == Grab.RESULT_MARKER;
        int max = result ? CurtaMachine.RESULT_DIGITS - 1 : CurtaMachine.COUNTER_DIGITS - 1;
        int best = 0;
        double bestDist = Double.MAX_VALUE;
        for (int d = 0; d <= max; d++) {
            double dist = Math.abs(normalize180((result ? resultMarkerDeg(d) : counterMarkerDeg(d)) - local));
            if (dist < bestDist) {
                bestDist = dist;
                best = d;
            }
        }
        int current = result ? machine.getResultDecimals() : machine.getCounterDecimals();
        if (best != current) {
            sounds.play(Sound.DETENT, 0.45f);
            if (result) {
                actions.setResultDecimals(best);
            } else {
                actions.setCounterDecimals(best);
            }
        }
    }
    private void onMove(MouseEvent e) {
        double x = localX(e.getX());
        double y = localY(e.getY());
        Grab g = hitGrab(x, y);
        canvas.setCursor(g == Grab.NONE ? Cursor.DEFAULT : Cursor.OPEN_HAND);
        actions.hint(switch (g) {
            case CRANK -> hasPartialTurn()
                    ? "Keep turning clockwise until the crank reaches its stop."
                    : "Grab the knob and turn the crank clockwise one full revolution ("
                    + (machine.isCrankPulled() ? "subtracts" : "adds") + " the setting).";
            case HUB -> machine.isCrankPulled()
                    ? "Click the hub to push the crank down (add)."
                    : "Click the hub to pull the crank up (subtract) \u2014 the red ring shows.";
            case LEVER -> "Pull the clearing lever round: it lifts the carriage and wipes every wheel it passes to zero.";
            case CARRIAGE -> "Twist the carriage to lift it into another position.";
            case RESULT_MARKER -> "Result decimal marker \u2014 slide it along the groove into the gap you want.";
            case COUNTER_MARKER -> "Counter decimal marker \u2014 slide it along the groove into the gap you want.";
            case NONE -> null;
        });
    }

    private void onScroll(ScrollEvent e) {
        e.consume();
    }

    // ------------------------------------------------------------------ textures & icon

    static Image makeGrain(int size, long seed) {
        WritableImage img = new WritableImage(size, size);
        PixelWriter pw = img.getPixelWriter();
        Random r = new Random(seed);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                double n = r.nextDouble();
                int a = (int) (n * n * 70);
                int c = r.nextBoolean() ? 255 : 0;
                pw.setArgb(x, y, (a << 24) | (c << 16) | (c << 8) | c);
            }
        }
        return img;
    }

    /** Draws a small rendition of the machine for the window icon. */
    public static void drawIcon(GraphicsContext g, double size) {
        double s = size / 1000.0;
        g.save();
        g.translate(size / 2, size / 2);
        g.scale(s, s);
        g.setFill(Color.web("#141518"));
        g.fillOval(-480, -480, 960, 960);
        g.setStroke(Color.web("#e0a23a"));
        g.setLineWidth(70);
        g.strokeOval(-340, -340, 680, 680);
        g.setFill(Color.web("#9aa0a8"));
        g.fillOval(-110, -110, 220, 220);
        g.save();
        g.rotate(50);
        g.fillRoundRect(-40, -45, 300, 90, 90, 90);
        g.fillOval(190, -85, 170, 170);
        g.restore();
        g.restore();
    }
}
