package curta.ui;

import curta.model.Change;
import curta.model.CurtaMachine;
import curta.ui.Sounds.Sound;
import javafx.animation.AnimationTimer;
import javafx.geometry.VPos;
import javafx.scene.Cursor;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.image.Image;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.RadialGradient;
import javafx.scene.paint.Stop;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Side view of the machine, seen slightly from above, as when it is held in the hand. Drag the body
 * sideways to turn the machine; pull the slider knobs down their slots to set digits; read the set
 * value in the check windows on the shoulder; pull the crank up or push it down by its shaft; the
 * counter reversing lever sits at the back, opposite the units slider.
 */
public final class CylinderView extends Region {

    /** What the view asks of the rest of the application. */
    public interface Actions {
        void setDigit(int slot, int digit);

        void toggleSettingMarker(int slider);

        void setCrankPulled(boolean pulled);

        void toggleReversing();

        void hint(String text);
    }

    // logical drawing space: x in [-420, 420], y in [-610, 560]
    private static final double SPACE_W = 840;
    private static final double SPACE_H = 1170;
    private static final double SPACE_CY = -25;

    private static final double R = 300;          // body radius
    private static final double RC = 322;         // carriage radius
    private static final double TILT = 0.17;      // ellipse ratio of horizontal circles
    private static final double CAR_TOP = -440;
    private static final double CAR_BOTTOM = -322;
    private static final double BODY_BOTTOM = 470;
    private static final double CHECK_Y = -288;
    private static final double SLOT_TOP = -246;
    private static final double DIGIT_Y0 = -214;
    private static final double DIGIT_STEP = 58;
    private static final double SLOT_BOTTOM = DIGIT_Y0 + 9 * DIGIT_STEP + 30;
    private static final double SLIDER_SPACING = 22;  // degrees between sliders
    private static final double REVERSING_AZIMUTH = 270;
    private static final double CRANK_ARM = 150;

    private final CurtaMachine machine;
    private final CarriageView top;
    private final Actions actions;
    private final Sounds sounds = Sounds.get();
    private final Canvas canvas = new Canvas();
    private final Image grain = CarriageView.makeGrain(256, 11);

    private final Font digitFont = Font.font("Bahnschrift", FontWeight.SEMI_BOLD, 17);
    private final Font checkFont = Font.font("Bahnschrift", FontWeight.SEMI_BOLD, 28);
    private final Font numberFont = Font.font("Bahnschrift", FontWeight.NORMAL, 15);

    /** Viewing azimuth: the top-view screen angle of the point facing the viewer. */
    private double psi = 58;
    private double spin;            // deg/s, for a little inertia after a flick

    private double originX;
    private double originY;
    private double unit = 1;

    private enum Grab { NONE, BODY, SLIDER, SHAFT }

    private Grab grab = Grab.NONE;
    private int grabbedSlider;      // 1..11
    private double pressX;
    private double pressY;
    private double lastX;
    private long lastDragNanos;
    private boolean dragged;

    private final int[] lastSetting = new int[CurtaMachine.SETTING_DIGITS];
    private boolean lastReversed;

    private long lastFrame;
    private boolean timerRunning;
    private final AnimationTimer timer = new AnimationTimer() {
        @Override
        public void handle(long now) {
            double dt = Math.min(0.05, (now - lastFrame) / 1e9);
            lastFrame = now;
            if (grab != Grab.BODY && Math.abs(spin) > 2) {
                rotate(spin * dt);
                spin *= Math.pow(0.04, dt);
            } else if (grab != Grab.BODY) {
                spin = 0;
                timer.stop();
                timerRunning = false;
            }
            draw();
        }
    };

    public CylinderView(CurtaMachine machine, CarriageView top, Actions actions) {
        this.machine = machine;
        this.top = top;
        this.actions = actions;
        for (int i = 0; i < lastSetting.length; i++) {
            lastSetting[i] = machine.getSettingDigit(i);
        }
        lastReversed = machine.isCounterReversed();
        getChildren().add(canvas);
        getStyleClass().add("cylinder-view");
        setMinSize(260, 360);
        setPrefSize(520, 720);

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
        canvas.addEventHandler(ScrollEvent.SCROLL, e -> {
            rotate(e.getDeltaY() > 0 ? 8 : -8);
            draw();
            e.consume();
        });
        machine.addListener(this::onModelChange);
    }

    /** Called by the top view on every animation frame (crank, carriage, lever move here too). */
    public void refresh() {
        draw();
    }

    private void onModelChange(Change change) {
        if (change.kind() == Change.Kind.SETTING) {
            int changed = 0;
            for (int i = 0; i < lastSetting.length; i++) {
                int d = machine.getSettingDigit(i);
                if (d != lastSetting[i]) {
                    changed += Math.abs(d - lastSetting[i]);
                    lastSetting[i] = d;
                }
            }
            for (int i = 0; i < Math.min(changed, 6); i++) {
                sounds.play(Sound.DETENT, 0.55f, i * 22);
            }
        } else if (change.kind() == Change.Kind.LEVERS && machine.isCounterReversed() != lastReversed) {
            lastReversed = machine.isCounterReversed();
            sounds.play(Sound.SWITCH);
        }
        draw();
    }

    private void rotate(double degrees) {
        psi = ((psi + degrees) % 360 + 360) % 360;
    }

    // ------------------------------------------------------------------ projection

    private static double sliderAzimuth(int slider) {
        return 90 - (6 - slider) * SLIDER_SPACING;
    }

    private double rel(double azimuth) {
        double d = (psi - azimuth) % 360;
        if (d > 180) {
            d -= 360;
        } else if (d <= -180) {
            d += 360;
        }
        return Math.toRadians(d);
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
        unit = Math.min(w / SPACE_W, h / SPACE_H);
        originX = w / 2;
        originY = h / 2 - SPACE_CY * unit;

        g.save();
        g.translate(originX, originY);
        g.scale(unit, unit);
        g.setTextAlign(TextAlignment.CENTER);
        g.setTextBaseline(VPos.CENTER);

        drawShadow(g);
        drawBody(g);
        drawSliders(g);
        drawReversingLever(g);
        drawIndicator(g);
        double lift = top.liftAmount();
        g.save();
        g.translate(0, -16 * lift);
        drawCarriage(g);
        drawCrank(g);
        g.restore();
        g.restore();
    }

    private void drawShadow(GraphicsContext g) {
        double ry = TILT * R;
        g.setFill(new RadialGradient(0, 0, 0, BODY_BOTTOM + ry * 0.6, R * 1.25, false, CycleMethod.NO_CYCLE,
                new Stop(0.55, Color.rgb(0, 0, 0, 0.6)), new Stop(1, Color.rgb(0, 0, 0, 0))));
        g.fillOval(-R * 1.25, BODY_BOTTOM - ry * 0.7, R * 2.5, ry * 2.6);
    }

    /** Polygon of the visible side of a vertical cylinder between two heights. */
    private void sidePath(GraphicsContext g, double radius, double yTop, double yBottom) {
        double ry = TILT * radius;
        g.beginPath();
        g.moveTo(-radius, yTop);
        for (int i = 0; i <= 60; i++) {
            double t = Math.PI * i / 60;            // from left (pi) to right (0) along the front
            double x = -radius * Math.cos(t);
            g.lineTo(x, yBottom + ry * Math.sin(t));
        }
        for (int i = 60; i >= 0; i--) {
            double t = Math.PI * i / 60;
            double x = -radius * Math.cos(t);
            g.lineTo(x, yTop + ry * Math.sin(t));
        }
        g.closePath();
    }

    private void drawBody(GraphicsContext g) {
        sidePath(g, R, CAR_BOTTOM, BODY_BOTTOM);
        g.setFill(new LinearGradient(-R, 0, R, 0, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#050506")), new Stop(0.22, Color.web("#2a2c30")),
                new Stop(0.36, Color.web("#3a3d42")), new Stop(0.55, Color.web("#1e2023")),
                new Stop(0.9, Color.web("#0d0e0f")), new Stop(1, Color.web("#030303"))));
        g.fill();
        g.save();
        sidePath(g, R, CAR_BOTTOM, BODY_BOTTOM);
        g.clip();
        g.setGlobalAlpha(0.45);
        for (double x = -R; x < R; x += 256) {
            for (double y = CAR_BOTTOM; y < BODY_BOTTOM + 60; y += 256) {
                g.drawImage(grain, x, y);
            }
        }
        g.restore();

        // bottom bevel
        double ry = TILT * R;
        g.setStroke(Color.rgb(255, 255, 255, 0.10));
        g.setLineWidth(2);
        g.beginPath();
        for (int i = 0; i <= 60; i++) {
            double t = Math.PI * i / 60;
            double x = -R * Math.cos(t);
            double y = BODY_BOTTOM - 14 + ry * Math.sin(t);
            if (i == 0) {
                g.moveTo(x, y);
            } else {
                g.lineTo(x, y);
            }
        }
        g.stroke();
        rimEdge(g, R, CAR_BOTTOM, BODY_BOTTOM, 0.30);
    }

    /** Key light from the upper left catching the left silhouette edge of a cylinder. */
    private static void rimEdge(GraphicsContext g, double radius, double yTop, double yBottom, double strength) {
        for (int i = 0; i < 3; i++) {
            double x = -radius + 2.5 + i * 2.5;
            g.setStroke(new LinearGradient(0, yTop, 0, yBottom, false, CycleMethod.NO_CYCLE,
                    new Stop(0, Color.rgb(255, 250, 240, strength / (1 + i * 1.8))),
                    new Stop(1, Color.rgb(255, 250, 240, 0.02))));
            g.setLineWidth(2 + i * 2);
            g.strokeLine(x, yTop + 6, x, yBottom - 6);
        }
    }

    private record SliderDraw(int slider, double s, double c) {
    }

    private void drawSliders(GraphicsContext g) {
        List<SliderDraw> list = new ArrayList<>();
        for (int k = 1; k <= CurtaMachine.SETTING_DIGITS; k++) {
            double r = rel(sliderAzimuth(k));
            double c = Math.cos(r);
            if (c > 0.03) {
                list.add(new SliderDraw(k, Math.sin(r), c));
            }
        }
        list.sort(Comparator.comparingDouble(SliderDraw::c));
        for (SliderDraw sd : list) {
            drawSlider(g, sd.slider(), sd.s(), sd.c());
        }

        // setting decimal marker on the shoulder, between two check windows
        int decimals = machine.getSettingDecimals();
        if (decimals > 0) {
            double az = (sliderAzimuth(decimals) + sliderAzimuth(decimals + 1)) / 2;
            double r = rel(az);
            double c = Math.cos(r);
            if (c > 0.05) {
                double x = R * Math.sin(r);
                double y = CHECK_Y - 30 + TILT * R * c;
                g.setFill(Color.web("#fbf8f0"));
                g.fillOval(x - 6 * c, y - 6, 12 * c, 12);
            }
        }
    }

    private void drawSlider(GraphicsContext g, int slider, double s, double c) {
        double dy = TILT * R * c;
        double x = R * s;
        double fade = Math.min(1, c * 2.2);
        int digit = machine.getSettingDigit(slider - 1);
        boolean held = grab == Grab.SLIDER && grabbedSlider == slider;

        // printed scale 0..9
        g.save();
        g.setGlobalAlpha(fade);
        g.setFont(digitFont);
        for (int d = 0; d <= 9; d++) {
            double yy = DIGIT_Y0 + d * DIGIT_STEP + dy;
            g.save();
            g.translate(x - 28 * c, yy);
            g.scale(c, 1);
            g.setFill(d == digit ? Color.web("#f6f1e3") : Color.web("#b9b4a8"));
            g.fillText(Integer.toString(d), 0, 0);
            g.restore();
        }

        // slot
        double sw = 20 * c;
        g.setFill(Color.web("#020202"));
        g.fillRoundRect(x - sw / 2, SLOT_TOP + dy, sw, SLOT_BOTTOM - SLOT_TOP, sw, sw);
        g.setStroke(Color.rgb(255, 255, 255, 0.10));
        g.setLineWidth(1);
        g.strokeLine(x + sw / 2, SLOT_TOP + dy + 6, x + sw / 2, SLOT_BOTTOM + dy - 6);

        // knob (sticks out of the slot: its face sits a little further out on the radius)
        double ky = DIGIT_Y0 + digit * DIGIT_STEP + dy;
        double kx = (R + 16) * s;
        double kw = 34 * c + 6 * Math.abs(s);
        double kh = 30;
        g.setFill(Color.rgb(0, 0, 0, 0.55));
        g.fillRoundRect(kx - kw / 2 + 3, ky - kh / 2 + 5, kw, kh, 10, 10);
        // side of the knob
        g.setFill(Color.web("#1a1b1d"));
        g.fillRoundRect(Math.min(x, kx) - 17 * c, ky - kh / 2 + 2, Math.abs(kx - x) + 34 * c, kh - 2, 10, 10);
        g.setFill(new LinearGradient(0, ky - kh / 2, 0, ky + kh / 2, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web(held ? "#f0f2f5" : "#d8dbe0")), new Stop(0.5, Color.web("#8a8f97")),
                new Stop(1, Color.web("#45494f"))));
        g.fillRoundRect(kx - kw / 2, ky - kh / 2, kw, kh, 10, 10);
        g.setStroke(Color.rgb(0, 0, 0, 0.45));
        g.setLineWidth(1.4);
        for (int i = -1; i <= 1; i++) {
            g.strokeLine(kx - kw * 0.3, ky + i * 6, kx + kw * 0.3, ky + i * 6);
        }

        // check window on the shoulder
        double cy = CHECK_Y + dy;
        double cw = 30 * c;
        g.setFill(Color.web("#000000"));
        g.fillRoundRect(x - cw / 2 - 3 * c, cy - 23, cw + 6 * c, 46, 8, 8);
        g.setFill(new LinearGradient(0, cy - 20, 0, cy + 20, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#050505")), new Stop(0.5, Color.web("#222326")), new Stop(1, Color.web("#050505"))));
        g.fillRect(x - cw / 2, cy - 20, cw, 40);
        g.save();
        g.translate(x, cy + 1);
        g.scale(c, 1);
        g.setFont(checkFont);
        g.setFill(Color.web("#f4f0e4"));
        g.fillText(Integer.toString(digit), 0, 0);
        g.restore();

        // slider number under the slot
        g.save();
        g.translate(x, SLOT_BOTTOM + 26 + dy);
        g.scale(c, 1);
        g.setFont(numberFont);
        g.setFill(Color.web("#8e8a80"));
        g.fillText(Integer.toString(slider), 0, 0);
        g.restore();
        g.restore();
    }

    private void drawReversingLever(GraphicsContext g) {
        double r = rel(REVERSING_AZIMUTH);
        double c = Math.cos(r);
        if (c < 0.05) {
            return;
        }
        double x = R * Math.sin(r);
        double dy = TILT * R * c;
        double y = -150 + dy;
        boolean reversed = machine.isCounterReversed();
        g.save();
        g.setGlobalAlpha(Math.min(1, c * 2));
        // engraved arrows: same direction (normal) and opposed (reversed)
        g.setFill(Color.web("#b9b4a8"));
        arrows(g, x - 4 * c, y - 92, c, true);
        arrows(g, x - 4 * c, y + 92, c, false);
        // pivot plate
        g.setFill(Color.web("#0a0a0b"));
        g.fillRoundRect(x - 22 * c, y - 70, 44 * c, 140, 18, 18);
        // lever
        double tipY = reversed ? y + 52 : y - 52;
        g.setStroke(new LinearGradient(x - 8, 0, x + 8, 0, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#e3e6ea")), new Stop(1, Color.web("#6d727a"))));
        g.setLineWidth(12 * c + 2);
        g.strokeLine(x, y, x, tipY);
        g.setFill(Color.web("#d9dce1"));
        g.fillOval(x - 13 * c - 2, tipY - 13, 26 * c + 4, 26);
        g.setFill(Color.web("#2b2d31"));
        g.fillOval(x - 7 * c, y - 7, 14 * c, 14);
        g.restore();
    }

    private static void arrows(GraphicsContext g, double x, double y, double c, boolean same) {
        drawArrow(g, x - 9 * c, y, c, true);
        drawArrow(g, x + 9 * c, y, c, same);
    }

    private static void drawArrow(GraphicsContext g, double x, double y, double c, boolean up) {
        double s = up ? -1 : 1;
        g.fillPolygon(new double[]{x - 7 * c, x + 7 * c, x}, new double[]{y + s * 2, y + s * 2, y + s * 15}, 3);
        g.fillRect(x - 2 * c, y - (up ? 2 : 13), 4 * c, 15);
    }

    private void drawIndicator(GraphicsContext g) {
        // the white arrow on the body that marks the carriage position (top view: 15 deg clockwise)
        double r = rel(15);
        double c = Math.cos(r);
        if (c < 0.05) {
            return;
        }
        double x = (R + 2) * Math.sin(r);
        double y = CAR_BOTTOM + 14 + TILT * R * c;
        g.setFill(Color.web("#f6f2e8"));
        g.fillPolygon(new double[]{x - 9 * c, x + 9 * c, x}, new double[]{y + 6, y + 6, y - 10}, 3);
    }

    private void drawCarriage(GraphicsContext g) {
        double ryc = TILT * RC;
        // side band
        sidePath(g, RC, CAR_TOP, CAR_BOTTOM);
        g.setFill(new LinearGradient(-RC, 0, RC, 0, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#040405")), new Stop(0.25, Color.web("#2f3236")),
                new Stop(0.38, Color.web("#45484e")), new Stop(0.6, Color.web("#1c1d20")),
                new Stop(1, Color.web("#030303"))));
        g.fill();
        // knurling: fine vertical ridges that move with the carriage rotation
        double off = -top.carriageOffset(); // carriage rotates with the offset (screen clockwise = positive)
        g.setLineWidth(1.6);
        for (int i = 0; i < 120; i++) {
            double az = i * 3 + off;
            double r = rel(az);
            double c = Math.cos(r);
            if (c <= 0.02) {
                continue;
            }
            double x = RC * Math.sin(r);
            double light = 0.5 + 0.5 * Math.sin(r + 0.9);
            g.setStroke(Color.gray(0.05 + 0.2 * light, 0.9 * c));
            g.strokeLine(x, CAR_TOP + ryc * c + 10, x, CAR_BOTTOM + ryc * c - 10);
        }
        // lower edge highlight
        g.setStroke(Color.rgb(255, 255, 255, 0.12));
        g.setLineWidth(2);
        g.beginPath();
        for (int i = 0; i <= 60; i++) {
            double t = Math.PI * i / 60;
            double x = -RC * Math.cos(t);
            double y = CAR_BOTTOM + ryc * Math.sin(t);
            if (i == 0) {
                g.moveTo(x, y);
            } else {
                g.lineTo(x, y);
            }
        }
        g.stroke();

        rimEdge(g, RC, CAR_TOP + TILT * RC * 0.2, CAR_BOTTOM, 0.34);

        // top face
        g.setFill(new RadialGradient(0, 0, -RC * 0.3, CAR_TOP - ryc * 0.5, RC * 1.2, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#3a3d42")), new Stop(1, Color.web("#111214"))));
        g.fillOval(-RC, CAR_TOP - ryc, 2 * RC, 2 * ryc);
        g.setStroke(Color.rgb(0, 0, 0, 0.8));
        g.setLineWidth(2);
        g.strokeOval(-RC, CAR_TOP - ryc, 2 * RC, 2 * ryc);

        // the register windows seen at a glancing angle
        double wr = RC * 0.72;
        for (int i = 0; i < 23; i++) {
            double math = i < 15 ? 195 - i * 15 : 222 + (i - 15) * (96.0 / 7);
            double az = -(math + top.carriageOffset());
            double r = rel(az);
            double x = wr * Math.sin(r);
            double y = CAR_TOP + TILT * wr * Math.cos(r);
            double c = Math.cos(r);
            double ww = 16 + 4 * c;
            g.setFill(i < 15 ? Color.web("#000000") : Color.web("#cfc9b8").deriveColor(0, 1, 0.6 + 0.4 * (c + 1) / 2, 1));
            g.fillRoundRect(x - ww / 2, y - 5, ww, 10, 4, 4);
        }

        // clearing lever tab on the rim
        double la = top.leverScreenAngle();
        double r = rel(la);
        double c = Math.cos(r);
        if (c > -0.2) {
            double x = (RC + 14) * Math.sin(r);
            double y = CAR_TOP + 6 + ryc * c;
            g.setFill(new LinearGradient(0, y - 12, 0, y + 12, false, CycleMethod.NO_CYCLE,
                    new Stop(0, Color.web("#e3e6ea")), new Stop(1, Color.web("#5b6067"))));
            double tw = 30 * Math.max(0.3, c) + 10 * Math.abs(Math.sin(r));
            g.fillRoundRect(x - tw / 2, y - 11, tw, 22, 8, 8);
        }
    }

    private void drawCrank(GraphicsContext g) {
        double pull = top.pullAmount();
        double shaftTop = CAR_TOP - 34 - 36 * pull;
        double armY = shaftTop - 8;
        double ka = top.crankScreenAngle();
        double r = rel(ka);
        double kx = CRANK_ARM * Math.sin(r);
        double kyBase = armY + TILT * CRANK_ARM * Math.cos(r);
        boolean behind = Math.cos(r) < 0;

        if (behind) {
            drawKnob(g, kx, kyBase);
        }
        // shaft with the red collar that shows when the crank is pulled up
        g.setFill(new LinearGradient(-26, 0, 26, 0, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#2b2d31")), new Stop(0.4, Color.web("#b9bdc4")), new Stop(1, Color.web("#2b2d31"))));
        g.fillRect(-24, shaftTop, 48, CAR_TOP - shaftTop);
        if (pull > 0.01) {
            g.setFill(Color.web("#c62f26"));
            g.fillRect(-25, CAR_TOP - 36 * pull - 2, 50, 36 * pull);
        }
        // arm
        g.setStroke(new LinearGradient(0, armY - 14, 0, armY + 14, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#686c73")), new Stop(1, Color.web("#111215"))));
        g.setLineWidth(26);
        g.setLineCap(javafx.scene.shape.StrokeLineCap.ROUND);
        g.strokeLine(0, armY, kx, kyBase);
        // hub cap
        g.setFill(new RadialGradient(0, 0, -10, armY - 10, 40, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#d5d8de")), new Stop(1, Color.web("#3a3d43"))));
        g.fillOval(-32, armY - 16, 64, 32);
        if (!behind) {
            drawKnob(g, kx, kyBase);
        }
    }

    private static void drawKnob(GraphicsContext g, double x, double yBase) {
        double h = 58;
        double rw = 24;
        g.setFill(new LinearGradient(x - rw, 0, x + rw, 0, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#0b0b0c")), new Stop(0.35, Color.web("#4b4e54")), new Stop(1, Color.web("#0b0b0c"))));
        g.fillRect(x - rw, yBase - h, 2 * rw, h);
        g.setStroke(Color.rgb(255, 255, 255, 0.08));
        g.setLineWidth(1.2);
        for (int i = -4; i <= 4; i++) {
            g.strokeLine(x + i * 5, yBase - h + 6, x + i * 5, yBase - 4);
        }
        g.setFill(Color.web("#0d0e10"));
        g.fillOval(x - rw, yBase - 7, 2 * rw, 14);
        g.setFill(new RadialGradient(0, 0, x - 6, yBase - h - 3, 30, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#5a5d63")), new Stop(1, Color.web("#18191b"))));
        g.fillOval(x - rw, yBase - h - 7, 2 * rw, 14);
    }

    // ------------------------------------------------------------------ input

    private double lx(double mx) {
        return (mx - originX) / unit;
    }

    private double ly(double my) {
        return (my - originY) / unit;
    }

    /** Returns the slider (1..11) whose knob, slot or scale is under the point, preferring the front-most. */
    private int sliderAt(double x, double y) {
        int best = 0;
        double bestC = 0;
        for (int k = 1; k <= CurtaMachine.SETTING_DIGITS; k++) {
            double r = rel(sliderAzimuth(k));
            double c = Math.cos(r);
            if (c < 0.25) {
                continue;
            }
            double dy = TILT * R * c;
            double sx = R * Math.sin(r);
            double kx = (R + 16) * Math.sin(r);
            boolean inColumn = Math.abs(x - sx) < 30 * c || Math.abs(x - kx) < 22 * c + 4;
            if (inColumn && y > SLOT_TOP + dy - 20 && y < SLOT_BOTTOM + dy + 10 && c > bestC) {
                best = k;
                bestC = c;
            }
        }
        return best;
    }

    private int checkWindowAt(double x, double y) {
        for (int k = 1; k <= CurtaMachine.SETTING_DIGITS; k++) {
            double r = rel(sliderAzimuth(k));
            double c = Math.cos(r);
            if (c < 0.25) {
                continue;
            }
            double sx = R * Math.sin(r);
            double cy = CHECK_Y + TILT * R * c;
            if (Math.abs(x - sx) < 20 * c + 2 && Math.abs(y - cy) < 26) {
                return k;
            }
        }
        return 0;
    }

    private boolean onReversingLever(double x, double y) {
        double r = rel(REVERSING_AZIMUTH);
        double c = Math.cos(r);
        if (c < 0.3) {
            return false;
        }
        double lxp = R * Math.sin(r);
        double y0 = -150 + TILT * R * c;
        return Math.abs(x - lxp) < 30 && Math.abs(y - y0) < 80;
    }

    private boolean onShaft(double x, double y) {
        double pull = top.pullAmount();
        double shaftTop = CAR_TOP - 34 - 36 * pull;
        return Math.abs(x) < 40 && y > shaftTop - 30 && y < CAR_TOP + 6;
    }

    private int digitForY(int slider, double y) {
        double c = Math.cos(rel(sliderAzimuth(slider)));
        double dy = TILT * R * c;
        int d = (int) Math.round((y - dy - DIGIT_Y0) / DIGIT_STEP);
        return Math.max(0, Math.min(9, d));
    }

    private void onPress(MouseEvent e) {
        if (e.getButton() != MouseButton.PRIMARY) {
            return;
        }
        double x = lx(e.getX());
        double y = ly(e.getY());
        pressX = e.getX();
        pressY = e.getY();
        lastX = e.getX();
        lastDragNanos = System.nanoTime();
        dragged = false;
        spin = 0;
        int slider = sliderAt(x, y);
        if (onShaft(x, y)) {
            grab = Grab.SHAFT;
        } else if (slider > 0) {
            grab = Grab.SLIDER;
            grabbedSlider = slider;
            actions.setDigit(slider - 1, digitForY(slider, y));
        } else {
            grab = Grab.BODY;
        }
        canvas.setCursor(Cursor.CLOSED_HAND);
        draw();
    }

    private void onDrag(MouseEvent e) {
        double x = lx(e.getX());
        double y = ly(e.getY());
        if (Math.hypot(e.getX() - pressX, e.getY() - pressY) > 4) {
            dragged = true;
        }
        switch (grab) {
            case SLIDER -> actions.setDigit(grabbedSlider - 1, digitForY(grabbedSlider, y));
            case SHAFT -> {
                double dyPx = (e.getY() - pressY) / unit;
                if (dyPx < -18 && !machine.isCrankPulled()) {
                    actions.setCrankPulled(true);
                } else if (dyPx > 18 && machine.isCrankPulled()) {
                    actions.setCrankPulled(false);
                }
            }
            case BODY -> {
                double dxLogical = (e.getX() - lastX) / unit;
                double degrees = dxLogical * 0.32;
                long now = System.nanoTime();
                double dt = Math.max(1e-3, (now - lastDragNanos) / 1e9);
                spin = 0.6 * spin + 0.4 * (degrees / dt);
                lastDragNanos = now;
                lastX = e.getX();
                rotate(degrees);
            }
            default -> { }
        }
        draw();
    }

    private void onRelease(MouseEvent e) {
        double x = lx(e.getX());
        double y = ly(e.getY());
        Grab released = grab;
        grab = Grab.NONE;
        canvas.setCursor(Cursor.DEFAULT);
        if (!dragged) {
            if (released == Grab.SHAFT) {
                actions.setCrankPulled(!machine.isCrankPulled());
            } else if (released == Grab.BODY) {
                int check = checkWindowAt(x, y);
                if (check > 0) {
                    actions.toggleSettingMarker(check);
                } else if (onReversingLever(x, y)) {
                    actions.toggleReversing();
                }
                spin = 0;
            }
        }
        if (released == Grab.BODY && dragged && (System.nanoTime() - lastDragNanos) < 80_000_000L
                && Math.abs(spin) > 20 && !timerRunning) {
            timerRunning = true;
            lastFrame = System.nanoTime();
            timer.start();
        }
        draw();
    }

    private void onMove(MouseEvent e) {
        double x = lx(e.getX());
        double y = ly(e.getY());
        if (onShaft(x, y)) {
            canvas.setCursor(Cursor.OPEN_HAND);
            actions.hint(machine.isCrankPulled()
                    ? "Push the crank shaft down (drag down or click) to add."
                    : "Pull the crank shaft up (drag up or click) to subtract \u2014 the red collar appears.");
        } else if (sliderAt(x, y) > 0) {
            int k = sliderAt(x, y);
            canvas.setCursor(Cursor.OPEN_HAND);
            actions.hint("Slider " + k + (k == 1 ? " (units)" : "") + ": pull the knob down its slot to set a digit.");
        } else if (checkWindowAt(x, y) > 0) {
            canvas.setCursor(Cursor.HAND);
            actions.hint("Setting check window \u2014 click to put the setting decimal marker after this slider.");
        } else if (onReversingLever(x, y)) {
            canvas.setCursor(Cursor.HAND);
            actions.hint(machine.isCounterReversed()
                    ? "Counter reversing lever (down): subtractive turns count up. Click to flip."
                    : "Counter reversing lever (up): additive turns count up. Click to flip for division.");
        } else {
            canvas.setCursor(Cursor.OPEN_HAND);
            actions.hint("Drag the body sideways to turn the machine in your hand \u2014 the reversing lever is at the back.");
        }
    }
}
