package curta.ui;

import curta.model.Change;
import curta.model.CurtaMachine;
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
import javafx.scene.paint.Stop;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

/**
 * The eleven setting sliders, unrolled from the side of the cylinder. Slider 11 is on the left,
 * the units slider 1 on the right. Above the slots the check window shows the set digits.
 * Drag or click a knob, or scroll over a slot; click a slider number to place the decimal marker.
 */
public final class SettingPanel extends Region {

    /** Callbacks for interactions. */
    public interface Actions {
        void setDigit(int slot, int digit);

        void toggleSettingMarker(int slider);

        void hint(String text);
    }

    private static final int N = CurtaMachine.SETTING_DIGITS;
    private static final double PITCH = 48;
    private static final double LEFT = 18;
    private static final double WINDOW_TOP = 6;
    private static final double WINDOW_H = 44;
    private static final double TRACK_TOP = 72;
    private static final double STEP = 20;
    private static final double LABEL_Y = 290;
    private static final double WIDTH = LEFT * 2 + PITCH * N;
    private static final double HEIGHT = 304;

    private static final Color ACCENT = Color.web("#e0a23a");

    private final CurtaMachine machine;
    private final Actions actions;
    private final Canvas canvas = new Canvas(WIDTH, HEIGHT);

    private final Font windowFont = Font.font("Bahnschrift", FontWeight.SEMI_BOLD, 27);
    private final Font scaleFont = Font.font("Bahnschrift", FontWeight.NORMAL, 11);
    private final Font labelFont = Font.font("Bahnschrift", FontWeight.NORMAL, 13);

    private int hoverColumn = -1;
    private int dragColumn = -1;

    public SettingPanel(CurtaMachine machine, Actions actions) {
        this.machine = machine;
        this.actions = actions;
        getChildren().add(canvas);
        getStyleClass().add("setting-panel");
        setMinSize(WIDTH, HEIGHT);
        setPrefSize(WIDTH, HEIGHT);
        setMaxSize(WIDTH, HEIGHT);

        canvas.addEventHandler(MouseEvent.MOUSE_PRESSED, this::onPress);
        canvas.addEventHandler(MouseEvent.MOUSE_DRAGGED, this::onDrag);
        canvas.addEventHandler(MouseEvent.MOUSE_RELEASED, e -> dragColumn = -1);
        canvas.addEventHandler(MouseEvent.MOUSE_MOVED, this::onMove);
        canvas.addEventHandler(MouseEvent.MOUSE_EXITED, e -> {
            hoverColumn = -1;
            canvas.setCursor(Cursor.DEFAULT);
            actions.hint(null);
            draw();
        });
        canvas.addEventHandler(ScrollEvent.SCROLL, this::onScroll);

        machine.addListener(this::onChange);
        draw();
    }

    private void onChange(Change change) {
        if (change.kind() == Change.Kind.SETTING || change.kind() == Change.Kind.MARKERS) {
            draw();
        }
    }

    // ------------------------------------------------------------------ geometry

    /** Column 0 is slider 11 (leftmost); returns the setting slot index (0 = units). */
    private static int slotOf(int column) {
        return N - 1 - column;
    }

    private static double columnCenter(int column) {
        return LEFT + PITCH * column + PITCH / 2;
    }

    private static double digitY(int digit) {
        return TRACK_TOP + STEP * digit + STEP / 2;
    }

    private static int columnAt(double x) {
        int c = (int) Math.floor((x - LEFT) / PITCH);
        return c >= 0 && c < N ? c : -1;
    }

    private static int digitAt(double y) {
        int d = (int) Math.round((y - TRACK_TOP - STEP / 2) / STEP);
        return Math.max(0, Math.min(9, d));
    }

    // ------------------------------------------------------------------ drawing

    private void draw() {
        GraphicsContext g = canvas.getGraphicsContext2D();
        g.clearRect(0, 0, WIDTH, HEIGHT);
        g.setTextAlign(TextAlignment.CENTER);
        g.setTextBaseline(VPos.CENTER);

        int decimals = machine.getSettingDecimals();

        // body (unrolled cylinder)
        g.setFill(new LinearGradient(0, 0, WIDTH, 0, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#16171a")), new Stop(0.5, Color.web("#25282c")), new Stop(1, Color.web("#16171a"))));
        g.fillRoundRect(0, TRACK_TOP - 14, WIDTH, STEP * 10 + 28, 14, 14);

        for (int c = 0; c < N; c++) {
            int slot = slotOf(c);
            int digit = machine.getSettingDigit(slot);
            double cx = columnCenter(c);

            // check window
            double wx = cx - 19;
            g.setFill(Color.rgb(0, 0, 0, 0.85));
            g.fillRoundRect(wx - 3, WINDOW_TOP - 3, 44, WINDOW_H + 6, 10, 10);
            g.setFill(new LinearGradient(0, WINDOW_TOP, 0, WINDOW_TOP + WINDOW_H, false, CycleMethod.NO_CYCLE,
                    new Stop(0, Color.web("#050506")), new Stop(0.5, Color.web("#1e1f22")), new Stop(1, Color.web("#050506"))));
            g.fillRect(wx, WINDOW_TOP, 38, WINDOW_H);
            g.setFont(windowFont);
            g.setFill(digit == 0 ? Color.web("#8b8780") : Color.web("#f3efe4"));
            g.fillText(Integer.toString(digit), cx, WINDOW_TOP + WINDOW_H / 2 + 1);

            // hover column
            if (c == hoverColumn || c == dragColumn) {
                g.setFill(Color.rgb(255, 255, 255, 0.04));
                g.fillRoundRect(cx - PITCH / 2 + 2, TRACK_TOP - 10, PITCH - 4, STEP * 10 + 20, 10, 10);
            }

            // scale digits
            double trackX = cx + 8;
            g.setFont(scaleFont);
            for (int d = 0; d <= 9; d++) {
                g.setFill(d == digit ? ACCENT : Color.web("#6f747c"));
                g.fillText(Integer.toString(d), cx - 12, digitY(d));
            }

            // slot
            g.setFill(Color.web("#060607"));
            g.fillRoundRect(trackX - 4, TRACK_TOP - 2, 8, STEP * 10 + 4, 8, 8);

            // knob
            double ky = digitY(digit);
            g.setFill(Color.rgb(0, 0, 0, 0.5));
            g.fillRoundRect(trackX - 11, ky - 8, 24, 19, 8, 8);
            g.setFill(new LinearGradient(0, ky - 9, 0, ky + 9, false, CycleMethod.NO_CYCLE,
                    new Stop(0, Color.web("#d6d9de")), new Stop(0.55, Color.web("#8d929a")), new Stop(1, Color.web("#50545b"))));
            g.fillRoundRect(trackX - 12, ky - 9, 24, 18, 8, 8);
            g.setStroke(Color.rgb(0, 0, 0, 0.45));
            g.setLineWidth(1);
            g.strokeLine(trackX - 7, ky, trackX + 7, ky);

            // slider number
            int sliderNumber = slot + 1;
            g.setFont(labelFont);
            g.setFill(Color.web("#8d939b"));
            g.fillText(Integer.toString(sliderNumber), cx, LABEL_Y);
        }

        // decimal marker: between slider (decimals+1) and slider (decimals)
        if (decimals > 0) {
            int leftColumn = N - 1 - decimals; // column of slider decimals+1
            double mx = columnCenter(leftColumn) + PITCH / 2;
            g.setFill(Color.web("#fbf8f0"));
            g.fillOval(mx - 5, WINDOW_TOP + WINDOW_H - 6, 10, 10);
            g.fillOval(mx - 5, LABEL_Y - 5, 10, 10);
        }
    }

    // ------------------------------------------------------------------ interaction

    private void onPress(MouseEvent e) {
        int c = columnAt(e.getX());
        if (c < 0) {
            return;
        }
        if (e.getY() >= TRACK_TOP - 12 && e.getY() <= TRACK_TOP + STEP * 10 + 12) {
            dragColumn = c;
            actions.setDigit(slotOf(c), digitAt(e.getY()));
            draw();
        } else if (e.getY() > LABEL_Y - 14) {
            actions.toggleSettingMarker(slotOf(c) + 1);
        }
    }

    private void onDrag(MouseEvent e) {
        if (dragColumn >= 0) {
            actions.setDigit(slotOf(dragColumn), digitAt(e.getY()));
        }
    }

    private void onMove(MouseEvent e) {
        int c = columnAt(e.getX());
        boolean inTrack = e.getY() >= TRACK_TOP - 12 && e.getY() <= TRACK_TOP + STEP * 10 + 12;
        boolean inLabel = e.getY() > LABEL_Y - 14;
        int newHover = (c >= 0 && inTrack) ? c : -1;
        if (newHover != hoverColumn) {
            hoverColumn = newHover;
            draw();
        }
        if (c >= 0 && inTrack) {
            canvas.setCursor(Cursor.HAND);
            actions.hint("Slider " + (slotOf(c) + 1) + ": drag, click a digit, or scroll to set.");
        } else if (c >= 0 && inLabel) {
            canvas.setCursor(Cursor.HAND);
            actions.hint("Click to place the setting decimal marker to the right of slider " + (slotOf(c) + 1) + ".");
        } else {
            canvas.setCursor(Cursor.DEFAULT);
            actions.hint(null);
        }
    }

    private void onScroll(ScrollEvent e) {
        int c = columnAt(e.getX());
        if (c < 0 || e.getDeltaY() == 0) {
            return;
        }
        int slot = slotOf(c);
        int digit = machine.getSettingDigit(slot) + (e.getDeltaY() < 0 ? 1 : -1);
        if (digit >= 0 && digit <= 9) {
            actions.setDigit(slot, digit);
        }
        e.consume();
    }
}
