package curta.ui;

import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.util.Objects;

/** Operating guide and About dialog. */
public final class HelpWindow {

    private static Stage guide;

    private HelpWindow() {
    }

    public static void showGuide(Window owner) {
        if (guide != null) {
            guide.show();
            guide.toFront();
            return;
        }
        VBox content = new VBox(6);
        content.setPadding(new Insets(24, 28, 28, 28));
        content.getStyleClass().add("guide");

        title(content, "Operating the Curta Type II");
        para(content, "The Curta is a hand-held stepped-drum calculator designed by Curt Herzstark and built by "
                + "Contina AG in Liechtenstein. The Type II (1954\u20131970) has 11 setting sliders, a 15-place "
                + "result register and an 8-place revolution counter. Every operation is a full turn of the crank; "
                + "carries ripple through every place of both registers.");

        heading(content, "The parts on screen");
        bullet(content, "Setting sliders \u2014 the 11 slots on the side of the cylinder. Drag a knob, click a "
                + "digit, scroll over a slot, or type a value in the Sliders field and press Enter. "
                + "Slider 1 holds the units.");
        bullet(content, "Result register \u2014 the 15 dark wheels on the upper arc of the carriage.");
        bullet(content, "Revolution counter \u2014 the 8 light wheels on the lower arc. It counts turns, "
                + "weighted by the carriage position.");
        bullet(content, "Carriage position \u2014 the white arrow on the body. At position p the setting enters "
                + "the result multiplied by 10^(p\u22121) and the counter steps in its p-th place. The amber "
                + "band shows which result places the sliders reach.");
        bullet(content, "Crank \u2014 pushed down it adds; pulled up (red collar visible) it subtracts.");
        bullet(content, "Reversing lever \u2014 the two arrows in the right-hand gap. Normal: additive turns count "
                + "+1, subtractive \u22121. Reversed (arrows opposed): subtractive turns count +1, as needed for division.");
        bullet(content, "Clearing lever \u2014 the steel tab on the ring. One sweep across a register clears it; "
                + "a full turn clears both. The sliders are cleared separately.");
        bullet(content, "Decimal markers \u2014 click a wheel to put the marker to its right; click again to remove. "
                + "Click a slider number to mark the setting. Markers do not affect the arithmetic, only the reading.");

        heading(content, "Keyboard");
        para(content, "Space or Enter: turn crank   \u00b7   \u2190 / \u2192: carriage to higher / lower position   "
                + "\u00b7   \u2191 / \u2193: pull crank up / push down   \u00b7   S: toggle crank   \u00b7   "
                + "R: reversing lever   \u00b7   Del: clear both   \u00b7   Ctrl+Z: undo   \u00b7   "
                + "Esc: leave the text field.");

        heading(content, "Addition and subtraction");
        para(content, "Clear the machine. Set the first number, turn once. Set the next number, turn once again, "
                + "and so on. To subtract, pull the crank up before turning. A negative result appears as its "
                + "complement with leading nines \u2014 34 \u2212 81 shows 999 999 999 999 953; the Readings "
                + "panel shows it as \u221247.");

        heading(content, "Multiplication \u2014 8 549.2 \u00d7 0.032 04");
        step(content, "1", "Clear both registers. Type 8549.2 in the Sliders field (the setting marker goes after slider 1).");
        step(content, "2", "Carriage at position 1: four additive turns (multiplier digit 4).");
        step(content, "3", "Position 2: no turns (digit 0). Position 3: two turns. Position 4: three turns.");
        step(content, "4", "The counter shows 3204 \u2014 the multiplier. Place the result marker 1 + 5 = 6 places "
                + "from the right: result 273.916368.");
        para(content, "Rule: decimals in the result = decimals in the setting + decimals in the multiplier.");

        heading(content, "Short-cut multiplication \u2014 13 974 \u00d7 9");
        para(content, "Instead of nine turns: pull the crank up and make one subtractive turn at position 1, push "
                + "it down and make one additive turn at position 2 (\u00d710 \u2212 \u00d71). The result is 125 766 "
                + "and the counter correctly shows 9. Digits 6\u20139 are faster this way.");

        heading(content, "Division \u2014 729 \u00f7 32.4");
        step(content, "1", "Clear both. Set 729, move the carriage to position 8, one additive turn: the dividend now "
                + "stands at the top of the result register.");
        step(content, "2", "Clear the counter only, zero the sliders and set the divisor 324 (32.4 \u2014 one decimal).");
        step(content, "3", "Set the reversing lever to Reversed and pull the crank up.");
        step(content, "4", "At position 8 subtract while the result stays positive: two turns. Go to position 7: two "
                + "turns. Position 6: five turns. The result is now zero.");
        step(content, "5", "The counter reads 22 500 000. Decimals in the quotient = 7 (the dividend was shifted 7 "
                + "places) \u2212 1 (the divisor's decimal) = 6, so the quotient is 22.500000.");
        para(content, "If a turn overdraws (leading nines appear), push the crank down and make one additive turn "
                + "to restore, then move the carriage one position lower. With the lever reversed, that restoring "
                + "turn correctly takes one back off the counter.");

        heading(content, "Limits");
        para(content, "Arithmetic is modulo 10^15 in the result and 10^8 in the counter, as on the real machine. "
                + "At high carriage positions the top setting digits have no result wheel to reach and are lost.");

        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("guide-scroll");

        Scene scene = new Scene(scroll, 640, 720);
        scene.getStylesheets().add(Objects.requireNonNull(
                HelpWindow.class.getResource("/curta/curta.css")).toExternalForm());
        guide = new Stage();
        guide.initOwner(owner);
        guide.initModality(Modality.NONE);
        guide.setTitle("Curta Type II \u2014 Operating guide");
        if (owner instanceof Stage s) {
            guide.getIcons().setAll(s.getIcons());
        }
        guide.setScene(scene);
        guide.show();
    }

    public static void showAbout(Window owner) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.initOwner(owner);
        alert.setTitle("About");
        alert.setHeaderText("Curta Type II Simulator 1.0");
        alert.setContentText("A faithful behavioural model of the Curta Type II mechanical calculator: "
                + "11 setting sliders, 15-place result register, 8-place revolution counter, 8 carriage positions, "
                + "additive and subtractive crank, counter reversing lever and clearing lever.\n\n"
                + "The original machines were designed by Curt Herzstark and produced by Contina AG, "
                + "Liechtenstein, from 1948 (Type I) and 1954 (Type II) until 1970.");
        alert.getDialogPane().getStylesheets().add(Objects.requireNonNull(
                HelpWindow.class.getResource("/curta/curta.css")).toExternalForm());
        alert.showAndWait();
    }

    private static void title(VBox box, String text) {
        Label l = new Label(text);
        l.getStyleClass().add("guide-title");
        box.getChildren().add(l);
    }

    private static void heading(VBox box, String text) {
        Label l = new Label(text);
        l.getStyleClass().add("guide-heading");
        box.getChildren().add(l);
    }

    private static void para(VBox box, String text) {
        Label l = new Label(text);
        l.setWrapText(true);
        l.getStyleClass().add("guide-text");
        box.getChildren().add(l);
    }

    private static void bullet(VBox box, String text) {
        Label l = new Label("\u2022  " + text);
        l.setWrapText(true);
        l.getStyleClass().add("guide-text");
        l.setPadding(new Insets(0, 0, 0, 8));
        box.getChildren().add(l);
    }

    private static void step(VBox box, String n, String text) {
        Label l = new Label(n + ".  " + text);
        l.setWrapText(true);
        l.getStyleClass().add("guide-text");
        l.setPadding(new Insets(0, 0, 0, 8));
        box.getChildren().add(l);
    }
}
