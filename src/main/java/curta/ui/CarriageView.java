package curta.ui;

import curta.model.Change;
import curta.model.CurtaMachine;
import javafx.animation.AnimationTimer;
import javafx.geometry.VPos;
import javafx.scene.Cursor;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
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

/**
 * Top view of the machine: the carriage with the 15 result wheels (dark) and the 8 counter wheels
 * (light), the crank, the clearing lever and the carriage position arrow. Everything is drawn in a
 * 1000 x 1000 unit space centred on the crank axis and scaled to the available size.
 */
public final class CarriageView extends Region {

    /** Callbacks for interactions on the drawing. */
    public interface Actions {
        void turnCrank();

        void clearAll();

        void toggleResultMarker(int place);

        void toggleCounterMarker(int place);

        void moveCarriage(int position);

        void hint(String text);
    }

    private static final double WHEEL_RADIUS = 350;
    private static final double WINDOW_W = 60;
    private static final double WINDOW_H = 78;
    private static final double RESULT_START_DEG = 195;   // place 15
    private static final double RESULT_STEP_DEG = 15;
    private static final double COUNTER_START_DEG = 222;  // place 8
    private static final double COUNTER_STEP_DEG = 96.0 / 7;
    private static final double LEVER_REST_DEG = 208.5;
    private static final double CRANK_REST_DEG = 50;      // screen rotation, clockwise from 3 o'clock
    private static final double CRANK_LENGTH = 205;

    private static final long TURN_NANOS = 290_000_000L;
    private static final long CLEAR_NANOS = 700_000_000L;
    private static final long UNDO_NANOS = 260_000_000L;

    private static final Color RESULT_DIGIT = Color.web("#f3efe4");
    private static final Color COUNTER_DIGIT = Color.web("#17181a");
    private static final Color ACCENT = Color.web("#e0a23a");
    private static final Color SUBTRACT_RED = Color.web("#c8372d");
    private static final Color LABEL = Color.web("#8d939b");

    private final CurtaMachine machine;
    private final Actions actions;
    private final Canvas canvas = new Canvas();

    private final Font wheelFont = Font.font("Bahnschrift", FontWeight.SEMI_BOLD, 50);
    private final Font placeFont = Font.font("Bahnschrift", FontWeight.NORMAL, 19);
    private final Font plateFont = Font.font("Bahnschrift", FontWeight.BOLD, 22);

    // animated state
    private double shownPosition;
    private double shownPull;
    private Change registerAnim;
    private long registerAnimStart;
    private long registerAnimLength;
    private Runnable registerAnimDone;
    private double crankAngle = CRANK_REST_DEG;
    private double leverAngle = LEVER_REST_DEG;
    private long lastFrame;

    private final AnimationTimer timer = new AnimationTimer() {
        @Override
        public void handle(long now) {
            step(now);
        }
    };
    private boolean timerRunning;

    // geometry of the last draw (for hit testing)
    private double originX;
    private double originY;
    private double unit = 1;

    public CarriageView(CurtaMachine machine, Actions actions) {
        this.machine = machine;
        this.actions = actions;
        this.shownPosition = machine.getCarriagePosition();
        this.shownPull = machine.isCrankPulled() ? 1 : 0;
        getChildren().add(canvas);
        getStyleClass().add("carriage-view");
        setMinSize(360, 360);
        setPrefSize(640, 640);

        canvas.addEventHandler(MouseEvent.MOUSE_MOVED, this::onMove);
        canvas.addEventHandler(MouseEvent.MOUSE_EXITED, e -> {
            canvas.setCursor(Cursor.DEFAULT);
            actions.hint(null);
        });
        canvas.addEventHandler(MouseEvent.MOUSE_CLICKED, this::onClick);
        canvas.addEventHandler(ScrollEvent.SCROLL, this::onScroll);

        machine.addListener(this::onModelChange);
    }

    // ------------------------------------------------------------------ layout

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

    // ------------------------------------------------------------------ animation

    private void onModelChange(Change change) {
        if (change.kind() == Change.Kind.CARRIAGE || change.kind() == Change.Kind.LEVERS) {
            ensureTimer();
        } else if (!change.movesRegisters()) {
            draw();
        }
    }

    /** Animates a register change and calls {@code done} when the mechanism is at rest again. */
    public void animate(Change change, Runnable done) {
        registerAnim = change;
        registerAnimStart = System.nanoTime();
        registerAnimLength = switch (change.kind()) {
            case TURN -> TURN_NANOS;
            case UNDO -> UNDO_NANOS;
            default -> CLEAR_NANOS;
        };
        registerAnimDone = done;
        ensureTimer();
    }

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

        double targetPos = machine.getCarriagePosition();
        if (shownPosition != targetPos) {
            shownPosition = approach(shownPosition, targetPos, dt * 14);
            active = true;
        }
        double targetPull = machine.isCrankPulled() ? 1 : 0;
        if (shownPull != targetPull) {
            shownPull = approach(shownPull, targetPull, dt * 9);
            active = true;
        }

        Runnable finished = null;
        if (registerAnim != null) {
            double t = Math.min(1, (now - registerAnimStart) / (double) registerAnimLength);
            updateMechanismAngles(t);
            if (t >= 1) {
                finished = registerAnimDone;
                registerAnim = null;
                registerAnimDone = null;
                crankAngle = CRANK_REST_DEG;
                leverAngle = LEVER_REST_DEG;
            } else {
                active = true;
            }
        }

        draw();
        if (!active) {
            timer.stop();
            timerRunning = false;
        }
        if (finished != null) {
            finished.run();
        }
    }

    private static double approach(double value, double target, double rate) {
        double diff = target - value;
        double moved = value + diff * Math.min(1, rate);
        if (Math.abs(target - moved) < 0.004) {
            return target;
        }
        return moved;
    }

    private void updateMechanismAngles(double t) {
        switch (registerAnim.kind()) {
            case TURN -> crankAngle = CRANK_REST_DEG + 360 * easeInOut(t);
            case CLEAR_ALL -> leverAngle = LEVER_REST_DEG - 360 * easeInOut(t);
            case CLEAR_RESULT -> leverAngle = LEVER_REST_DEG - 237 * pingPong(t);
            case CLEAR_COUNTER -> leverAngle = LEVER_REST_DEG + 123 * pingPong(t);
            default -> { }
        }
    }

    private static double easeInOut(double t) {
        return t < 0.5 ? 2 * t * t : 1 - Math.pow(-2 * t + 2, 2) / 2;
    }

    private static double pingPong(double t) {
        return t < 0.6 ? easeInOut(t / 0.6) : 1 - easeInOut((t - 0.6) / 0.4);
    }

    /** Fractional wheel value (0..10) for animation of one digit wheel. */
    private double wheelValue(long before, long after, int place, int direction, double t, boolean clearing) {
        long p = CurtaMachine.pow10(place - 1);
        int from = (int) (before / p % 10);
        int to = (int) (after / p % 10);
        if (from == to) {
            return to;
        }
        int dir = direction;
        if (clearing) {
            dir = -1;
        } else if (dir == 0) {
            int up = Math.floorMod(to - from, 10);
            dir = up <= 5 ? 1 : -1;
        }
        int steps = dir > 0 ? Math.floorMod(to - from, 10) : Math.floorMod(from - to, 10);
        double progress = clearing ? easeInOut(Math.min(1, t / 0.6)) : easeInOut(t);
        return from + dir * steps * progress;
    }

    // ------------------------------------------------------------------ geometry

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

    // ------------------------------------------------------------------ drawing

    private void draw() {
        double w = canvas.getWidth();
        double h = canvas.getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        GraphicsContext g = canvas.getGraphicsContext2D();
        g.clearRect(0, 0, w, h);
        double size = Math.min(w, h);
        unit = size / 1010.0;
        originX = w / 2;
        originY = h / 2;

        g.save();
        g.translate(originX, originY);
        g.scale(unit, unit);

        drawBody(g);
        drawCarriage(g);
        drawRegisters(g);
        drawIndicator(g);
        drawClearingLever(g);
        drawTopPlate(g);
        drawCrank(g);

        g.restore();
    }

    private void drawBody(GraphicsContext g) {
        // soft shadow
        g.setFill(new RadialGradient(0, 0, 0, 14, 505, false, CycleMethod.NO_CYCLE,
                new Stop(0.88, Color.rgb(0, 0, 0, 0.55)), new Stop(1, Color.rgb(0, 0, 0, 0))));
        g.fillOval(-505, -491, 1010, 1010);

        // knurled grip edge
        g.setFill(new RadialGradient(0, 0, -120, -160, 640, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#3a3d42")), new Stop(1, Color.web("#151618"))));
        g.fillOval(-482, -482, 964, 964);
        g.setLineWidth(2.2);
        for (int i = 0; i < 240; i++) {
            double a = i * 1.5;
            double light = 0.5 + 0.5 * Math.cos(Math.toRadians(a + 125));
            g.setStroke(Color.gray(0.10 + 0.22 * light, 0.9));
            g.strokeLine(px(468, a), py(468, a), px(481, a), py(481, a));
        }
        // flat body ring that carries the position arrow
        g.setFill(new LinearGradient(0, -470, 0, 470, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#2c2f33")), new Stop(1, Color.web("#18191b"))));
        g.fillOval(-466, -466, 932, 932);
        g.setStroke(Color.rgb(255, 255, 255, 0.06));
        g.setLineWidth(1.5);
        g.strokeOval(-466, -466, 932, 932);
    }

    private void drawCarriage(GraphicsContext g) {
        g.setFill(new RadialGradient(0, 0, 0, -60, 520, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#2a2d31")), new Stop(1, Color.web("#1a1b1e"))));
        g.fillOval(-438, -438, 876, 876);
        g.setStroke(Color.rgb(0, 0, 0, 0.7));
        g.setLineWidth(3);
        g.strokeOval(-438, -438, 876, 876);

        // dark band holding the wheels
        g.setStroke(Color.web("#0f1012"));
        g.setLineWidth(112);
        g.strokeOval(-WHEEL_RADIUS, -WHEEL_RADIUS, 2 * WHEEL_RADIUS, 2 * WHEEL_RADIUS);

        // highlight the result places reached by the setting, and the counter place being stepped
        double pos = shownPosition;
        double top = Math.min(pos + CurtaMachine.SETTING_DIGITS - 1, CurtaMachine.RESULT_DIGITS);
        double start = resultDeg(pos) - RESULT_STEP_DEG / 2;
        double extent = resultDeg(top) - resultDeg(pos) + RESULT_STEP_DEG;
        g.setLineCap(StrokeLineCap.BUTT);
        g.setStroke(Color.rgb(224, 162, 58, 0.16));
        g.setLineWidth(108);
        g.strokeArc(-WHEEL_RADIUS, -WHEEL_RADIUS, 2 * WHEEL_RADIUS, 2 * WHEEL_RADIUS, start, extent, ArcType.OPEN);
        g.setStroke(Color.rgb(224, 162, 58, 0.30));
        g.strokeArc(-WHEEL_RADIUS, -WHEEL_RADIUS, 2 * WHEEL_RADIUS, 2 * WHEEL_RADIUS,
                counterDeg(pos) - COUNTER_STEP_DEG / 2, COUNTER_STEP_DEG, ArcType.OPEN);

        // place numbers
        g.setFont(placeFont);
        g.setTextAlign(TextAlignment.CENTER);
        g.setTextBaseline(VPos.CENTER);
        int current = machine.getCarriagePosition();
        for (int p = 1; p <= CurtaMachine.RESULT_DIGITS; p++) {
            double a = resultDeg(p);
            g.setFill(p == current ? ACCENT : LABEL);
            g.fillText(Integer.toString(p), px(420, a), py(420, a));
        }
        for (int p = 1; p <= CurtaMachine.COUNTER_DIGITS; p++) {
            double a = counterDeg(p);
            g.setFill(p == current ? ACCENT : LABEL);
            g.fillText(Integer.toString(p), px(420, a), py(420, a));
        }

        // counter reversing indicator in the right-hand gap
        drawReversingIndicator(g, (resultDeg(1) + 360 + counterDeg(1)) / 2);
    }

    private void drawReversingIndicator(GraphicsContext g, double deg) {
        double cx = px(WHEEL_RADIUS, deg);
        double cy = py(WHEEL_RADIUS, deg);
        boolean reversed = machine.isCounterReversed();
        Color c = reversed ? ACCENT : LABEL;
        g.setFill(c);
        drawArrow(g, cx - 11, cy, true);
        drawArrow(g, cx + 11, cy, !reversed);
    }

    private static void drawArrow(GraphicsContext g, double x, double y, boolean up) {
        double s = up ? -1 : 1;
        g.fillPolygon(new double[]{x - 8, x + 8, x},
                new double[]{y + s * 2, y + s * 2, y + s * 16}, 3);
        g.fillRect(x - 2.5, y - (up ? 2 : 14), 5, 16);
    }

    private void drawRegisters(GraphicsContext g) {
        Change anim = registerAnim;
        double t = anim == null ? 1 : Math.min(1, (System.nanoTime() - registerAnimStart) / (double) registerAnimLength);
        boolean clearing = anim != null && (anim.kind() == Change.Kind.CLEAR_ALL
                || anim.kind() == Change.Kind.CLEAR_RESULT || anim.kind() == Change.Kind.CLEAR_COUNTER);

        long result = machine.getResult();
        long counter = machine.getCounter();
        for (int p = 1; p <= CurtaMachine.RESULT_DIGITS; p++) {
            double v = anim == null ? (result / CurtaMachine.pow10(p - 1) % 10)
                    : wheelValue(anim.resultBefore(), anim.resultAfter(), p, anim.resultDirection(), t, clearing);
            double a = resultDeg(p);
            drawWheel(g, px(WHEEL_RADIUS, a), py(WHEEL_RADIUS, a), v, true);
        }
        for (int p = 1; p <= CurtaMachine.COUNTER_DIGITS; p++) {
            double v = anim == null ? (counter / CurtaMachine.pow10(p - 1) % 10)
                    : wheelValue(anim.counterBefore(), anim.counterAfter(), p, anim.counterDirection(), t, clearing);
            double a = counterDeg(p);
            drawWheel(g, px(WHEEL_RADIUS, a), py(WHEEL_RADIUS, a), v, false);
        }

        // decimal markers
        int rd = machine.getResultDecimals();
        if (rd > 0) {
            drawMarker(g, (resultDeg(rd) + resultDeg(rd + 1)) / 2);
        }
        int cd = machine.getCounterDecimals();
        if (cd > 0) {
            drawMarker(g, (counterDeg(cd) + counterDeg(cd + 1)) / 2);
        }
    }

    private void drawMarker(GraphicsContext g, double deg) {
        double x = px(WHEEL_RADIUS - 2, deg);
        double y = py(WHEEL_RADIUS - 2, deg);
        g.setFill(Color.rgb(0, 0, 0, 0.6));
        g.fillOval(x - 9, y - 7, 18, 18);
        g.setFill(Color.web("#fbf8f0"));
        g.fillOval(x - 7, y - 8, 14, 14);
    }

    private void drawWheel(GraphicsContext g, double cx, double cy, double value, boolean dark) {
        double x = cx - WINDOW_W / 2;
        double y = cy - WINDOW_H / 2;

        // recess
        g.setFill(Color.rgb(0, 0, 0, 0.85));
        g.fillRoundRect(x - 4, y - 4, WINDOW_W + 8, WINDOW_H + 8, 14, 14);

        g.save();
        g.beginPath();
        g.rect(x, y, WINDOW_W, WINDOW_H);
        g.closePath();
        g.clip();

        // wheel surface (cylinder shading)
        Color mid = dark ? Color.web("#1d1e21") : Color.web("#ece6d6");
        Color edge = dark ? Color.web("#050506") : Color.web("#9c968a");
        g.setFill(new LinearGradient(0, y, 0, y + WINDOW_H, false, CycleMethod.NO_CYCLE,
                new Stop(0, edge), new Stop(0.5, mid), new Stop(1, edge)));
        g.fillRect(x, y, WINDOW_W, WINDOW_H);

        double base = Math.floor(value);
        double frac = value - base;
        int digit = (int) Math.floorMod((long) base, 10L);
        int next = (digit + 1) % 10;
        double pitch = WINDOW_H * 0.92;

        g.setFont(wheelFont);
        g.setTextAlign(TextAlignment.CENTER);
        g.setTextBaseline(VPos.CENTER);
        g.setFill(dark ? RESULT_DIGIT : COUNTER_DIGIT);
        g.fillText(Integer.toString(digit), cx, cy + 2 - frac * pitch);
        if (frac > 0.0001) {
            g.fillText(Integer.toString(next), cx, cy + 2 + (1 - frac) * pitch);
        }

        // glass reflection
        g.setFill(new LinearGradient(0, y, 0, y + WINDOW_H * 0.5, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.rgb(255, 255, 255, dark ? 0.10 : 0.25)), new Stop(1, Color.rgb(255, 255, 255, 0))));
        g.fillRect(x, y, WINDOW_W, WINDOW_H * 0.5);
        g.restore();
    }

    private void drawIndicator(GraphicsContext g) {
        double a = resultDeg(shownPosition);
        double ca = Math.cos(Math.toRadians(a));
        double sa = -Math.sin(Math.toRadians(a));
        // tangent direction
        double tx = -sa;
        double ty = ca;
        double tipR = 441;
        double baseR = 462;
        double half = 12;
        double[] xs = {ca * tipR, ca * baseR + tx * half, ca * baseR - tx * half};
        double[] ys = {sa * tipR, sa * baseR + ty * half, sa * baseR - ty * half};
        g.setFill(Color.web("#f6f2e8"));
        g.fillPolygon(xs, ys, 3);
    }

    private void drawClearingLever(GraphicsContext g) {
        // clearing ring
        g.setStroke(Color.web("#4a4e55"));
        g.setLineWidth(5);
        g.strokeOval(-440, -440, 880, 880);

        double a = leverAngle;
        g.save();
        g.rotate(-a); // canvas rotation is clockwise; our angles are counter-clockwise
        g.setFill(Color.rgb(0, 0, 0, 0.5));
        g.fillRoundRect(414, -15, 64, 34, 14, 14);
        g.setFill(new LinearGradient(0, -14, 0, 14, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#d9dce1")), new Stop(0.5, Color.web("#8e939b")), new Stop(1, Color.web("#5a5f66"))));
        g.fillRoundRect(410, -14, 64, 28, 12, 12);
        g.setStroke(Color.rgb(0, 0, 0, 0.35));
        g.setLineWidth(1.5);
        for (int i = 0; i < 4; i++) {
            g.strokeLine(440 + i * 7, -9, 440 + i * 7, 9);
        }
        g.restore();
    }

    private void drawTopPlate(GraphicsContext g) {
        g.setFill(new RadialGradient(0, 0, -60, -90, 360, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#3b3e44")), new Stop(0.7, Color.web("#222428")), new Stop(1, Color.web("#18191c"))));
        g.fillOval(-282, -282, 564, 564);
        g.setLineWidth(1);
        for (int r = 120; r < 282; r += 9) {
            g.setStroke(Color.rgb(255, 255, 255, 0.025));
            g.strokeOval(-r, -r, 2 * r, 2 * r);
        }
        g.setStroke(Color.rgb(0, 0, 0, 0.8));
        g.setLineWidth(3);
        g.strokeOval(-282, -282, 564, 564);

        g.setFont(plateFont);
        g.setTextAlign(TextAlignment.CENTER);
        g.setTextBaseline(VPos.CENTER);
        g.setFill(Color.rgb(230, 225, 214, 0.55));
        g.fillText("TYPE  II", 0, -150);
        g.setFont(placeFont);
        g.setFill(Color.rgb(230, 225, 214, 0.35));
        g.fillText(machine.isCrankPulled() ? "SUBTRACT" : "ADD", 0, 150);
    }

    private void drawCrank(GraphicsContext g) {
        double pull = shownPull;
        // red collar revealed when the crank is pulled up
        if (pull > 0.001) {
            double r = 64 + 18 * pull;
            g.setFill(SUBTRACT_RED.deriveColor(0, 1, 1, 0.35 + 0.65 * pull));
            g.fillOval(-r, -r, 2 * r, 2 * r);
        }

        double lift = 8 + 14 * pull;
        g.save();
        g.rotate(crankAngle);

        // shadow of arm and knob
        g.setFill(Color.rgb(0, 0, 0, 0.45));
        g.fillRoundRect(-30 + lift * 0.6, -21 + lift, CRANK_LENGTH + 60, 42, 40, 40);
        g.fillOval(CRANK_LENGTH - 42 + lift * 0.6, -42 + lift, 84, 84);

        // arm
        g.setFill(new LinearGradient(0, -20, 0, 20, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#5b5f66")), new Stop(0.45, Color.web("#2c2e33")), new Stop(1, Color.web("#141518"))));
        g.fillRoundRect(-30, -20, CRANK_LENGTH + 60, 40, 40, 40);
        g.setStroke(Color.rgb(255, 255, 255, 0.12));
        g.setLineWidth(1.5);
        g.strokeRoundRect(-30, -20, CRANK_LENGTH + 60, 40, 40, 40);

        // knob
        double kr = 40 * (1 + 0.06 * pull);
        g.setFill(new RadialGradient(0, 0, CRANK_LENGTH - 12, -12, kr * 1.3, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#55585e")), new Stop(1, Color.web("#0d0e10"))));
        g.fillOval(CRANK_LENGTH - kr, -kr, 2 * kr, 2 * kr);
        g.setStroke(Color.rgb(255, 255, 255, 0.10));
        g.strokeOval(CRANK_LENGTH - kr, -kr, 2 * kr, 2 * kr);
        g.restore();

        // hub
        g.setFill(new RadialGradient(0, 0, -14, -18, 80, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#c9ccd2")), new Stop(0.55, Color.web("#6c7078")), new Stop(1, Color.web("#2b2d31"))));
        g.fillOval(-62, -62, 124, 124);
        g.setStroke(Color.rgb(0, 0, 0, 0.6));
        g.setLineWidth(2);
        g.strokeOval(-62, -62, 124, 124);
        g.setFill(Color.web("#1b1c1f"));
        g.fillOval(-14, -14, 28, 28);
    }

    // ------------------------------------------------------------------ interaction

    private enum Target { NONE, CRANK, LEVER, RESULT_WHEEL, COUNTER_WHEEL, RESULT_PLACE }

    private record Hit(Target target, int index) {
    }

    private Hit hitTest(double mx, double my) {
        double x = (mx - originX) / unit;
        double y = (my - originY) / unit;
        double r = Math.hypot(x, y);

        double kx = Math.cos(Math.toRadians(CRANK_REST_DEG)) * CRANK_LENGTH;
        double ky = Math.sin(Math.toRadians(CRANK_REST_DEG)) * CRANK_LENGTH;
        if (r < 80 || Math.hypot(x - kx, y - ky) < 52) {
            return new Hit(Target.CRANK, 0);
        }
        double lx = px(444, LEVER_REST_DEG);
        double ly = py(444, LEVER_REST_DEG);
        if (Math.hypot(x - lx, y - ly) < 42) {
            return new Hit(Target.LEVER, 0);
        }
        for (int p = 1; p <= CurtaMachine.RESULT_DIGITS; p++) {
            double a = resultDeg(p);
            if (inWindow(x, y, a)) {
                return new Hit(Target.RESULT_WHEEL, p);
            }
            if (p <= CurtaMachine.CARRIAGE_POSITIONS && Math.hypot(x - px(420, a), y - py(420, a)) < 20) {
                return new Hit(Target.RESULT_PLACE, p);
            }
        }
        for (int p = 1; p <= CurtaMachine.COUNTER_DIGITS; p++) {
            if (inWindow(x, y, counterDeg(p))) {
                return new Hit(Target.COUNTER_WHEEL, p);
            }
        }
        return new Hit(Target.NONE, 0);
    }

    private static boolean inWindow(double x, double y, double deg) {
        double cx = px(WHEEL_RADIUS, deg);
        double cy = py(WHEEL_RADIUS, deg);
        return Math.abs(x - cx) <= WINDOW_W / 2 + 4 && Math.abs(y - cy) <= WINDOW_H / 2 + 4;
    }

    private void onMove(MouseEvent e) {
        Hit hit = hitTest(e.getX(), e.getY());
        canvas.setCursor(hit.target() == Target.NONE ? Cursor.DEFAULT : Cursor.HAND);
        actions.hint(switch (hit.target()) {
            case CRANK -> "Click the crank to make one full turn ("
                    + (machine.isCrankPulled() ? "subtractive" : "additive") + ").";
            case LEVER -> "Click the clearing lever to sweep it once around: clears result and counter.";
            case RESULT_WHEEL -> "Click to place the result decimal marker to the right of place " + hit.index() + ".";
            case COUNTER_WHEEL -> "Click to place the counter decimal marker to the right of place " + hit.index() + ".";
            case RESULT_PLACE -> "Click to lift and set the carriage to position " + hit.index() + ".";
            case NONE -> null;
        });
    }

    private void onClick(MouseEvent e) {
        if (!e.isStillSincePress()) {
            return;
        }
        Hit hit = hitTest(e.getX(), e.getY());
        switch (hit.target()) {
            case CRANK -> actions.turnCrank();
            case LEVER -> actions.clearAll();
            case RESULT_WHEEL -> actions.toggleResultMarker(hit.index());
            case COUNTER_WHEEL -> actions.toggleCounterMarker(hit.index());
            case RESULT_PLACE -> actions.moveCarriage(hit.index());
            case NONE -> { }
        }
    }

    private void onScroll(ScrollEvent e) {
        if (e.getDeltaY() == 0) {
            return;
        }
        int next = machine.getCarriagePosition() + (e.getDeltaY() > 0 ? 1 : -1);
        if (next >= 1 && next <= CurtaMachine.CARRIAGE_POSITIONS) {
            actions.moveCarriage(next);
        }
        e.consume();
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
        g.rotate(CRANK_REST_DEG);
        g.fillRoundRect(-40, -45, 300, 90, 90, 90);
        g.fillOval(190, -85, 170, 170);
        g.restore();
        g.restore();
    }

}
