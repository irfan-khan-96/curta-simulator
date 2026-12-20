package curta.ui;

import curta.model.Change;
import curta.model.CurtaMachine;
import curta.model.JournalEntry;
import curta.model.Registers;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.Toggle;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import javafx.stage.Stage;

import java.util.List;
import java.util.Objects;

/** Builds and wires the main window. */
public final class MainWindow {

    private static final String READY = "Ready \u2014 set a number on the sliders and turn the crank.";

    private final CurtaMachine machine = new CurtaMachine();
    private final MachineController controller;
    private final Stage stage;

    private final Label statusLabel = new Label(READY);
    private String lastMessage = READY;
    private String hint;

    private CarriageView carriageView;
    private final TextFlow resultFlow = new TextFlow();
    private final TextFlow counterFlow = new TextFlow();
    private final TextFlow settingFlow = new TextFlow();
    private final Label resultNegative = new Label();
    private final Label counterNegative = new Label();
    private final Label stateLabel = new Label();

    private final ToggleGroup carriageGroup = new ToggleGroup();
    private final ToggleGroup crankGroup = new ToggleGroup();
    private final ToggleGroup leverGroup = new ToggleGroup();
    private final Label powerLabel = new Label();
    private final TextField entryField = new TextField();
    private final CheckMenuItem crankMenuItem = new CheckMenuItem("Crank pulled up (subtract)");
    private final CheckMenuItem leverMenuItem = new CheckMenuItem("Counter reversing lever down");
    private final MenuItem undoMenuItem = new MenuItem("Undo last turn or clear");

    private final ObservableList<JournalEntry> journalItems = FXCollections.observableArrayList();
    private final ListView<JournalEntry> journalView = new ListView<>(journalItems);

    private boolean syncing;

    public MainWindow(Stage stage) {
        this.stage = stage;
        this.controller = new MachineController(machine, this::showMessage);
    }

    public Scene createScene(double width, double height) {
        carriageView = new CarriageView(machine, new CarriageView.Actions() {
            @Override
            public void turnCrank() {
                controller.turn();
            }

            @Override
            public void clearAll() {
                controller.clearAll();
            }

            @Override
            public void toggleResultMarker(int place) {
                controller.toggleResultMarker(place);
            }

            @Override
            public void toggleCounterMarker(int place) {
                controller.toggleCounterMarker(place);
            }

            @Override
            public void moveCarriage(int position) {
                controller.setCarriage(position);
            }

            @Override
            public void hint(String text) {
                showHint(text);
            }
        });
        controller.attach(carriageView);

        SettingPanel settingPanel = new SettingPanel(machine, new SettingPanel.Actions() {
            @Override
            public void setDigit(int slot, int digit) {
                controller.setDigit(slot, digit);
            }

            @Override
            public void toggleSettingMarker(int slider) {
                controller.toggleSettingMarker(slider);
            }

            @Override
            public void hint(String text) {
                showHint(text);
            }
        });

        // ---- left column: carriage top view + readouts
        StackPane carriageHolder = new StackPane(carriageView);
        carriageHolder.getStyleClass().add("carriage-holder");
        VBox carriageCard = card("Carriage \u2014 top view", carriageHolder);
        VBox.setVgrow(carriageHolder, Priority.ALWAYS);
        VBox.setVgrow(carriageCard, Priority.ALWAYS);

        VBox leftColumn = new VBox(14, carriageCard, card("Readings", buildReadouts()));
        HBox.setHgrow(leftColumn, Priority.ALWAYS);

        // ---- right column: sliders, controls, journal
        StackPane settingHolder = new StackPane(settingPanel);
        settingHolder.setAlignment(Pos.CENTER);
        VBox settingCard = card("Setting sliders", settingHolder);
        VBox controlsCard = card("Controls", buildControls());
        VBox journalCard = buildJournalCard();
        VBox.setVgrow(journalCard, Priority.ALWAYS);

        VBox rightColumn = new VBox(14, settingCard, controlsCard, journalCard);
        rightColumn.setMinWidth(Region.USE_PREF_SIZE);
        rightColumn.setPrefWidth(600);

        HBox content = new HBox(14, leftColumn, rightColumn);
        content.setPadding(new Insets(14));
        content.getStyleClass().add("content");

        statusLabel.getStyleClass().add("status-text");
        statusLabel.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(statusLabel, Priority.ALWAYS);
        Label keys = new Label("Space turn  \u00b7  \u2190/\u2192 carriage  \u00b7  \u2191/\u2193 crank  \u00b7  R lever  \u00b7  Del clear  \u00b7  Ctrl+Z undo  \u00b7  F1 guide");
        keys.getStyleClass().add("status-keys");
        keys.setMinWidth(Region.USE_PREF_SIZE);
        HBox statusBar = new HBox(16, statusLabel, keys);
        statusBar.getStyleClass().add("status-bar");
        statusBar.setAlignment(Pos.CENTER_LEFT);

        BorderPane root = new BorderPane(content);
        root.setTop(buildMenu());
        root.setBottom(statusBar);

        Scene scene = new Scene(root, width, height);
        scene.getStylesheets().add(Objects.requireNonNull(
                MainWindow.class.getResource("/curta/curta.css")).toExternalForm());
        installKeys(scene);

        // clicking anywhere outside the entry field returns keyboard control to the machine
        root.addEventFilter(MouseEvent.MOUSE_PRESSED, e -> {
            if (!(e.getTarget() instanceof Node n) || !isInside(n, entryField)) {
                carriageView.requestFocus();
            }
        });

        machine.addListener(this::onModelChange);
        refresh();
        refreshJournal();
        Platform.runLater(carriageView::requestFocus);
        return scene;
    }

    private static boolean isInside(Node node, Node container) {
        for (Node n = node; n != null; n = n.getParent()) {
            if (n == container) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ building blocks

    private static VBox card(String title, Node body) {
        Label heading = new Label(title.toUpperCase());
        heading.getStyleClass().add("card-title");
        VBox box = new VBox(10, heading, body);
        box.getStyleClass().add("card");
        return box;
    }

    private Node buildReadouts() {
        GridPane grid = new GridPane();
        grid.setHgap(14);
        grid.setVgap(6);
        ColumnConstraints c0 = new ColumnConstraints();
        c0.setMinWidth(70);
        ColumnConstraints c1 = new ColumnConstraints();
        c1.setHgrow(Priority.ALWAYS);
        grid.getColumnConstraints().addAll(c0, c1, new ColumnConstraints());

        addReadoutRow(grid, 0, "Result", resultFlow, resultNegative, "15 places");
        addReadoutRow(grid, 1, "Counter", counterFlow, counterNegative, "8 places");
        addReadoutRow(grid, 2, "Setting", settingFlow, new Label(), "11 sliders");

        stateLabel.getStyleClass().add("state-line");
        VBox box = new VBox(10, grid, stateLabel);
        return box;
    }

    private static void addReadoutRow(GridPane grid, int row, String name, TextFlow flow, Label negative, String tip) {
        Label label = new Label(name);
        label.getStyleClass().add("readout-name");
        Tooltip.install(label, new Tooltip(tip));
        flow.getStyleClass().add("readout-flow");
        negative.getStyleClass().add("readout-negative");
        grid.add(label, 0, row);
        grid.add(flow, 1, row);
        grid.add(negative, 2, row);
    }

    private Node buildControls() {
        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(10);
        ColumnConstraints c0 = new ColumnConstraints();
        c0.setMinWidth(78);
        ColumnConstraints c1 = new ColumnConstraints();
        c1.setHgrow(Priority.ALWAYS);
        grid.getColumnConstraints().addAll(c0, c1);

        // value entry
        entryField.setPromptText("Type a value for the sliders, e.g. 8549.2");
        entryField.getStyleClass().add("entry-field");
        HBox.setHgrow(entryField, Priority.ALWAYS);
        Button setButton = button("Set", "Set the sliders to the typed value (Enter)");
        Button zeroButton = button("Zero sliders", "Push every slider back to 0");
        Runnable apply = () -> {
            String error = controller.enterSetting(entryField.getText());
            if (error == null) {
                entryField.getStyleClass().remove("invalid");
                entryField.clear();
                carriageView.requestFocus();
            } else {
                if (!entryField.getStyleClass().contains("invalid")) {
                    entryField.getStyleClass().add("invalid");
                }
                showMessage(error);
            }
        };
        entryField.setOnAction(e -> apply.run());
        entryField.textProperty().addListener((o, a, b) -> entryField.getStyleClass().remove("invalid"));
        setButton.setOnAction(e -> apply.run());
        zeroButton.setOnAction(e -> controller.clearSetting());
        grid.addRow(0, rowLabel("Sliders"), new HBox(8, entryField, setButton, zeroButton));

        // carriage
        ToggleButton[] positions = new ToggleButton[CurtaMachine.CARRIAGE_POSITIONS];
        for (int i = 0; i < positions.length; i++) {
            int p = i + 1;
            positions[i] = segment(Integer.toString(p), carriageGroup, p);
            positions[i].setTooltip(new Tooltip("Position " + p + ": setting enters " + MachineController.powerLabel(p)));
        }
        HBox carriageSegments = segmented(positions);
        powerLabel.getStyleClass().add("power-label");
        carriageGroup.selectedToggleProperty().addListener((o, old, now) -> {
            if (keepSelected(carriageGroup, old, now) || syncing) {
                return;
            }
            controller.setCarriage((Integer) now.getUserData());
            refresh();
        });
        HBox carriageRow = new HBox(12, carriageSegments, powerLabel);
        carriageRow.setAlignment(Pos.CENTER_LEFT);
        grid.addRow(1, rowLabel("Carriage"), carriageRow);

        // crank & reversing lever
        ToggleButton add = segment("Add \u2193", crankGroup, Boolean.FALSE);
        ToggleButton sub = segment("Subtract \u2191", crankGroup, Boolean.TRUE);
        sub.getStyleClass().add("subtract-segment");
        add.setTooltip(new Tooltip("Crank pushed down: turns add the setting (\u2193)"));
        sub.setTooltip(new Tooltip("Crank pulled up: turns subtract the setting (\u2191)"));
        crankGroup.selectedToggleProperty().addListener((o, old, now) -> {
            if (keepSelected(crankGroup, old, now) || syncing) {
                return;
            }
            controller.setCrankPulled((Boolean) now.getUserData());
            refresh();
        });
        ToggleButton normal = segment("Normal", leverGroup, Boolean.FALSE);
        ToggleButton reversed = segment("Reversed", leverGroup, Boolean.TRUE);
        normal.setTooltip(new Tooltip("Additive turns count +1, subtractive turns \u22121"));
        reversed.setTooltip(new Tooltip("Subtractive turns count +1 \u2014 used for division (R)"));
        leverGroup.selectedToggleProperty().addListener((o, old, now) -> {
            if (keepSelected(leverGroup, old, now) || syncing) {
                return;
            }
            controller.setCounterReversed((Boolean) now.getUserData());
            refresh();
        });
        Label counterLabel = rowLabel("Counter");
        HBox modes = new HBox(12, segmented(add, sub), spacer(), counterLabel, segmented(normal, reversed));
        modes.setAlignment(Pos.CENTER_LEFT);
        grid.addRow(2, rowLabel("Crank"), modes);

        // clearing
        Button clearResult = button("Result", "Sweep the clearing lever across the result register");
        Button clearCounter = button("Counter", "Sweep the clearing lever across the revolution counter");
        Button clearBoth = button("Both", "Turn the clearing lever once around (Del)");
        clearResult.setOnAction(e -> controller.clearResult());
        clearCounter.setOnAction(e -> controller.clearCounter());
        clearBoth.setOnAction(e -> controller.clearAll());
        HBox clears = new HBox(8, clearResult, clearCounter, clearBoth);
        grid.addRow(3, rowLabel("Clear"), clears);

        // turn + undo
        Button turn = button("Turn crank", "One full turn of the crank (Space)");
        turn.getStyleClass().add("turn-button");
        turn.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(turn, Priority.ALWAYS);
        turn.setOnAction(e -> controller.turn());
        Button undo = button("Undo", "Undo the last turn or clear (Ctrl+Z)");
        undo.getStyleClass().add("undo-button");
        undo.setOnAction(e -> controller.undo());
        undo.disableProperty().bind(undoMenuItem.disableProperty());
        HBox turnRow = new HBox(8, turn, undo);
        grid.add(turnRow, 0, 4, 2, 1);

        return grid;
    }

    private VBox buildJournalCard() {
        Label heading = new Label("JOURNAL");
        heading.getStyleClass().add("card-title");
        Button clear = button("Clear journal", "Remove all journal entries (also clears undo history)");
        clear.getStyleClass().add("link-button");
        clear.setOnAction(e -> controller.clearJournal());
        HBox header = new HBox(heading, spacer(), clear);
        header.setAlignment(Pos.CENTER_LEFT);

        journalView.setFocusTraversable(false);
        journalView.setCellFactory(v -> new JournalCell());
        Label empty = new Label("Turns and clears are recorded here.");
        empty.getStyleClass().add("placeholder");
        journalView.setPlaceholder(empty);
        journalView.setMinHeight(110);
        VBox.setVgrow(journalView, Priority.ALWAYS);

        VBox box = new VBox(8, header, journalView);
        box.getStyleClass().add("card");
        return box;
    }

    private MenuBar buildMenu() {
        MenuItem exit = new MenuItem("Exit");
        exit.setAccelerator(KeyCombination.keyCombination("Shortcut+Q"));
        exit.setOnAction(e -> stage.close());
        Menu file = new Menu("File", null, exit);

        MenuItem turn = new MenuItem("Turn crank   (Space)");
        turn.setOnAction(e -> controller.turn());
        crankMenuItem.setOnAction(e -> {
            controller.setCrankPulled(crankMenuItem.isSelected());
            refresh();
        });
        leverMenuItem.setOnAction(e -> {
            controller.setCounterReversed(leverMenuItem.isSelected());
            refresh();
        });
        MenuItem up = new MenuItem("Carriage to higher position   (\u2190)");
        up.setOnAction(e -> controller.shiftCarriage(1));
        MenuItem down = new MenuItem("Carriage to lower position   (\u2192)");
        down.setOnAction(e -> controller.shiftCarriage(-1));
        MenuItem clearResult = new MenuItem("Clear result register");
        clearResult.setOnAction(e -> controller.clearResult());
        MenuItem clearCounter = new MenuItem("Clear revolution counter");
        clearCounter.setOnAction(e -> controller.clearCounter());
        MenuItem clearAll = new MenuItem("Clear both   (Del)");
        clearAll.setOnAction(e -> controller.clearAll());
        MenuItem zero = new MenuItem("Zero sliders");
        zero.setOnAction(e -> controller.clearSetting());
        undoMenuItem.setAccelerator(KeyCombination.keyCombination("Shortcut+Z"));
        undoMenuItem.setOnAction(e -> controller.undo());
        Menu machineMenu = new Menu("Machine", null, turn, crankMenuItem, leverMenuItem, new SeparatorMenuItem(),
                up, down, new SeparatorMenuItem(), clearResult, clearCounter, clearAll, zero,
                new SeparatorMenuItem(), undoMenuItem);

        MenuItem guide = new MenuItem("Operating guide");
        guide.setAccelerator(KeyCombination.keyCombination("F1"));
        guide.setOnAction(e -> HelpWindow.showGuide(stage));
        MenuItem about = new MenuItem("About");
        about.setOnAction(e -> HelpWindow.showAbout(stage));
        Menu help = new Menu("Help", null, guide, about);

        return new MenuBar(file, machineMenu, help);
    }

    private void installKeys(Scene scene) {
        scene.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.ESCAPE) {
                carriageView.requestFocus();
                return;
            }
            if (scene.getFocusOwner() instanceof TextInputControl) {
                return;
            }
            if (e.isControlDown() || e.isAltDown() || e.isMetaDown() || e.isShortcutDown()) {
                return;
            }
            boolean handled = true;
            switch (e.getCode()) {
                case SPACE, ENTER -> controller.turn();
                case LEFT -> controller.shiftCarriage(1);
                case RIGHT -> controller.shiftCarriage(-1);
                case UP -> controller.setCrankPulled(true);
                case DOWN -> controller.setCrankPulled(false);
                case S -> controller.toggleCrank();
                case R -> controller.toggleReversing();
                case DELETE -> controller.clearAll();
                default -> handled = false;
            }
            if (handled) {
                e.consume();
            }
        });
    }

    // ------------------------------------------------------------------ helpers

    private static Label rowLabel(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("row-label");
        l.setMinWidth(Region.USE_PREF_SIZE);
        return l;
    }

    private static Region spacer() {
        Region r = new Region();
        HBox.setHgrow(r, Priority.ALWAYS);
        return r;
    }

    private static Button button(String text, String tip) {
        Button b = new Button(text);
        b.setFocusTraversable(false);
        b.setTooltip(new Tooltip(tip));
        b.setMinWidth(Region.USE_PREF_SIZE);
        return b;
    }

    private static ToggleButton segment(String text, ToggleGroup group, Object value) {
        ToggleButton b = new ToggleButton(text);
        b.setToggleGroup(group);
        b.setUserData(value);
        b.setFocusTraversable(false);
        b.setMinWidth(Region.USE_PREF_SIZE);
        b.getStyleClass().add("segment");
        return b;
    }

    private static HBox segmented(ToggleButton... buttons) {
        buttons[0].getStyleClass().add("first");
        buttons[buttons.length - 1].getStyleClass().add("last");
        HBox box = new HBox(buttons);
        box.getStyleClass().add("segmented");
        box.setMinWidth(Region.USE_PREF_SIZE);
        return box;
    }

    /** Toggle groups here behave like radio buttons: a selected segment cannot be deselected. */
    private static boolean keepSelected(ToggleGroup group, Toggle old, Toggle now) {
        if (now == null) {
            if (old != null) {
                group.selectToggle(old);
            }
            return true;
        }
        return false;
    }

    private static void selectByValue(ToggleGroup group, Object value) {
        for (Toggle t : group.getToggles()) {
            if (Objects.equals(t.getUserData(), value)) {
                if (!t.isSelected()) {
                    group.selectToggle(t);
                }
                return;
            }
        }
    }

    // ------------------------------------------------------------------ status

    private void showMessage(String message) {
        lastMessage = message;
        statusLabel.getStyleClass().remove("hint");
        statusLabel.setText(message);
    }

    private void showHint(String text) {
        hint = text;
        if (hint != null) {
            if (!statusLabel.getStyleClass().contains("hint")) {
                statusLabel.getStyleClass().add("hint");
            }
            statusLabel.setText(hint);
        } else {
            statusLabel.getStyleClass().remove("hint");
            statusLabel.setText(lastMessage);
        }
    }

    // ------------------------------------------------------------------ model sync

    private void onModelChange(Change change) {
        refresh();
        switch (change.kind()) {
            case TURN, CLEAR_RESULT, CLEAR_COUNTER, CLEAR_ALL, UNDO, JOURNAL, MARKERS -> refreshJournal();
            default -> { }
        }
    }

    private void refresh() {
        syncing = true;
        try {
            setFlow(resultFlow, machine.getResult(), CurtaMachine.RESULT_DIGITS, machine.getResultDecimals());
            setFlow(counterFlow, machine.getCounter(), CurtaMachine.COUNTER_DIGITS, machine.getCounterDecimals());
            setFlow(settingFlow, machine.getSettingValue(), CurtaMachine.SETTING_DIGITS, machine.getSettingDecimals());

            resultNegative.setText(Registers.looksNegative(machine.getResult(), CurtaMachine.RESULT_MODULUS)
                    ? "= " + Registers.negativeReading(machine.getResult(), CurtaMachine.RESULT_MODULUS,
                    machine.getResultDecimals()) : "");
            counterNegative.setText(Registers.looksNegative(machine.getCounter(), CurtaMachine.COUNTER_MODULUS)
                    ? "= " + Registers.negativeReading(machine.getCounter(), CurtaMachine.COUNTER_MODULUS,
                    machine.getCounterDecimals()) : "");

            int pos = machine.getCarriagePosition();
            selectByValue(carriageGroup, pos);
            selectByValue(crankGroup, machine.isCrankPulled());
            selectByValue(leverGroup, machine.isCounterReversed());
            powerLabel.setText("setting enters " + MachineController.powerLabel(pos));
            crankMenuItem.setSelected(machine.isCrankPulled());
            leverMenuItem.setSelected(machine.isCounterReversed());
            undoMenuItem.setDisable(!machine.canUndo());

            stateLabel.setText("Carriage " + pos + "   \u00b7   Crank " + (machine.isCrankPulled() ? "up \u2014 subtract" : "down \u2014 add")
                    + "   \u00b7   Counter " + (machine.isCounterReversed() ? "reversed" : "normal"));
            if (machine.isCrankPulled()) {
                if (!stateLabel.getStyleClass().contains("subtracting")) {
                    stateLabel.getStyleClass().add("subtracting");
                }
            } else {
                stateLabel.getStyleClass().remove("subtracting");
            }
        } finally {
            syncing = false;
        }
    }

    private static void setFlow(TextFlow flow, long value, int width, int decimals) {
        String text = Registers.machine(value, width, decimals);
        int dim = Registers.insignificantPrefix(value, width, decimals);
        Text lead = new Text(text.substring(0, dim));
        lead.getStyleClass().add("digits-dim");
        Text rest = new Text(text.substring(dim));
        rest.getStyleClass().add("digits");
        flow.getChildren().setAll(lead, rest);
    }

    private void refreshJournal() {
        List<JournalEntry> entries = machine.getJournal();
        journalItems.setAll(entries);
        journalView.refresh();
        if (!entries.isEmpty()) {
            journalView.scrollTo(entries.size() - 1);
        }
        undoMenuItem.setDisable(!machine.canUndo());
    }

    // ------------------------------------------------------------------ journal cell

    private final class JournalCell extends ListCell<JournalEntry> {
        private final Label number = new Label();
        private final Label title = new Label();
        private final Label meta = new Label();
        private final Label registers = new Label();
        private final VBox box;

        JournalCell() {
            number.getStyleClass().add("journal-number");
            number.setMinWidth(34);
            title.getStyleClass().add("journal-title");
            meta.getStyleClass().add("journal-meta");
            registers.getStyleClass().add("journal-registers");
            HBox top = new HBox(8, number, title, spacer(), meta);
            top.setAlignment(Pos.BASELINE_LEFT);
            HBox bottom = new HBox(registers);
            bottom.setPadding(new Insets(0, 0, 0, 42));
            box = new VBox(2, top, bottom);
            setText(null);
        }

        @Override
        protected void updateItem(JournalEntry item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setGraphic(null);
                return;
            }
            number.setText(Integer.toString(item.sequence()));
            title.getStyleClass().removeAll("journal-subtract", "journal-clear");
            switch (item.kind()) {
                case TURN -> {
                    title.setText((item.subtract() ? "\u2212 " : "+ ")
                            + Registers.reading(item.setting(), item.settingDecimals()));
                    if (item.subtract()) {
                        title.getStyleClass().add("journal-subtract");
                    }
                    meta.setText("pos " + item.position() + "  \u00b7  " + item.turns()
                            + (item.turns() == 1 ? " turn" : " turns")
                            + (item.counterReversed() ? "  \u00b7  rev" : ""));
                }
                case CLEAR_RESULT -> clearTitle("Result cleared");
                case CLEAR_COUNTER -> clearTitle("Counter cleared");
                case CLEAR_ALL -> clearTitle("Result and counter cleared");
            }
            registers.setText("R  " + Registers.machine(item.resultAfter(), CurtaMachine.RESULT_DIGITS,
                    machine.getResultDecimals()) + "     C  " + Registers.machine(item.counterAfter(),
                    CurtaMachine.COUNTER_DIGITS, machine.getCounterDecimals()));
            setGraphic(box);
        }

        private void clearTitle(String text) {
            title.setText(text);
            title.getStyleClass().add("journal-clear");
            meta.setText("");
        }
    }
}
