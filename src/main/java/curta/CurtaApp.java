package curta;

import curta.ui.CarriageView;
import curta.ui.MainWindow;
import javafx.application.Application;
import javafx.geometry.Rectangle2D;
import javafx.scene.SnapshotParameters;
import javafx.scene.canvas.Canvas;
import javafx.scene.image.Image;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.util.List;

/** Application entry point. */
public final class CurtaApp extends Application {

    @Override
    public void start(Stage stage) {
        Rectangle2D screen = Screen.getPrimary().getVisualBounds();
        double width = Math.min(1440, screen.getWidth() * 0.94);
        double height = Math.min(960, screen.getHeight() * 0.94);

        MainWindow window = new MainWindow(stage);
        stage.setScene(window.createScene(width, height));
        stage.setTitle("Curta Type II Simulator");
        stage.setMinWidth(1060);
        stage.setMinHeight(760);
        stage.getIcons().addAll(icon(16), icon(32), icon(64), icon(128));
        stage.setOnHidden(e -> closeOtherWindows(stage));
        stage.show();
    }

    private static void closeOtherWindows(Stage main) {
        for (Window w : List.copyOf(Window.getWindows())) {
            if (w != main) {
                w.hide();
            }
        }
    }

    private static Image icon(int size) {
        Canvas c = new Canvas(size, size);
        CarriageView.drawIcon(c.getGraphicsContext2D(), size);
        SnapshotParameters p = new SnapshotParameters();
        p.setFill(Color.TRANSPARENT);
        return c.snapshot(p, new WritableImage(size, size));
    }

    public static void main(String[] args) {
        launch(args);
    }
}
