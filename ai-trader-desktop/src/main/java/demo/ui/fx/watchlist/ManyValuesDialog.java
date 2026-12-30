package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.watchlist.many.ManyValues;
import com.aresstack.aitrader.application.watchlist.many.ManyValues.Count;
import com.aresstack.aitrader.application.watchlist.many.ValueText;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.setup.access.AccessHint;
import demo.ui.fx.setup.access.BrokerAccess;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.ui.Dialogs;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.StyleSwitch;
import demo.ui.fx.ui.WindowEdges;
import demo.ui.fx.workspace.DesktopContext;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.event.ActionEvent;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.DragEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;
import javafx.util.Duration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.prefs.Preferences;

/**
 * Shows what was recognised in a copied list or a file before any of it goes on a watchlist: one line per value, see
 * {@link PastedLine}. The user says which list and which group they go to, corrects what was not found and leaves out what he does
 * not want.
 */
final class ManyValuesDialog {
    /** Takes the values once the user has decided. */
    @FunctionalInterface interface Taker {
        /** @param name what the list is called when it is made for them; null when there is one with this id */
        void add(String list, String name, List<WatchlistEntry> entries);
    }

    /** One of the lists to choose from. Without an id it is made for the values. */
    private record Target(Watchlist list) {
        private String name() {
            return list == null ? UNNAMED : list.name();
        }
    }

    /** @param name null for the groups the text names, "" for none */
    private record Group(String name) {
        private String label() {
            return name == null ? "wie im Text" : name.isEmpty() ? WatchRow.UNGROUPED : name;
        }
    }

    private static final String UNNAMED = "Neue Watchlist";
    private static final String HOW = "Kopiere eine Liste mit Namen, WKN oder ISIN und füge sie hier ein, oder zieh eine CSV-Datei hierher.";
    private static final String KEPT_WIDTH = "many.width", KEPT_HEIGHT = "many.height", KEPT_FOLDER = "many.folder";
    private static final double WIDTH = 660, HEIGHT = 480, LEAST_WIDTH = 520, LEAST_HEIGHT = 300;
    private static final int LONGEST_NAME = 28;
    private static final Duration WHILE = Duration.seconds(10);

    private final DesktopContext context;
    private final Preferences store;
    private final Taker taker;
    private final ManyValues values;
    private final Dialog<ButtonType> dialog = new Dialog<>();
    private final CompactComboBox<Target> lists = new CompactComboBox<>(target -> shortened(target.name()));
    private final TextField name = new TextField();
    private final Label into = new Label("Gruppe");
    private final CompactComboBox<Group> groups = new CompactComboBox<>(Group::label);
    private final EmptyState empty = new EmptyState(Icons.PASTE, HOW).action("Einfügen", this::paste);
    private final VBox lines = new VBox();
    private final ScrollPane scroll = new ScrollPane(lines);
    private final Label status = new Label();
    private final Hyperlink again = new Hyperlink("Nochmal suchen");
    private final Button add;
    private final Rectangle2D screen;
    private final ChangeListener<ConnectionController.State> connection = (observable, before, state) -> {
        if (state == ConnectionController.State.CONNECTED) askAgain();
    };
    private final PauseTransition forgetting = new PauseTransition(WHILE);
    /** The group the user wants; null as long as he has not said. */
    private Group picked;
    private boolean offering;
    private String text = "";
    /** Something that has just not worked. */
    private String problem = "";
    private boolean outdated;

    /**
     * @param lists  those of the user that take values
     * @param chosen the one the values go to unless the user says something else; null for a new one
     * @param group  the group they are for; null when none was named
     */
    ManyValuesDialog(Window owner, DesktopContext context, List<Watchlist> lists, Watchlist chosen, String group, Preferences store, Taker taker) {
        this.context = context;
        this.store = store;
        this.taker = taker;
        picked = group == null ? null : new Group(group);
        screen = Dialogs.screen(owner);
        values = new ManyValues(new BrokerValues(context), context.worker(), Platform::runLater, this::changed);
        dialog.setTitle("Werte einfügen");
        if (owner != null) dialog.initOwner(owner);
        Dialogs.decorate(dialog);
        DialogPane pane = dialog.getDialogPane();
        pane.getStyleClass().add("many-values");

        lines.setId("pasted-lines");
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setVisible(false);
        StackPane middle = new StackPane(scroll, empty);
        middle.getStyleClass().add("pasted-values");
        middle.setMinHeight(0);
        VBox.setVgrow(middle, Priority.ALWAYS);
        status.setId("pasted-status");
        status.setWrapText(true);
        status.setMinHeight(Region.USE_PREF_SIZE);
        again.setMinWidth(Region.USE_PREF_SIZE);
        again.managedProperty().bind(again.visibleProperty());
        again.setVisible(false);
        again.setOnAction(event -> askAgain());
        HBox foot = new HBox(6, status, again);
        foot.setAlignment(Pos.CENTER_LEFT);
        foot.setMinHeight(18);
        VBox content = new VBox(8, target(lists, chosen), AccessHint.of(BrokerAccess.ID, "Gesucht wird bei comdirect.").then(this::askAgain), middle, foot);
        pane.setContent(content);

        ButtonType take = new ButtonType("Hinzufügen", ButtonBar.ButtonData.OK_DONE);
        pane.getButtonTypes().addAll(take, new ButtonType("Abbrechen", ButtonBar.ButtonData.CANCEL_CLOSE));
        add = (Button) pane.lookupButton(take);
        add.setId("pasted-add");
        add.addEventFilter(ActionEvent.ACTION, event -> add());
        pane.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (!pastes(event) || event.getTarget() instanceof TextInputControl) return;
            paste();
            event.consume();
        });
        pane.addEventHandler(DragEvent.DRAG_OVER, event -> {
            if (event.getGestureSource() != null || Pasted.of(event.getDragboard()).isEmpty()) return;
            event.acceptTransferModes(TransferMode.COPY);
            event.consume();
        });
        pane.addEventHandler(DragEvent.DRAG_DROPPED, event -> {
            if (event.getGestureSource() != null) return;
            Optional<Pasted> dropped = Pasted.of(event.getDragboard());
            dropped.ifPresent(this::take);
            event.setDropCompleted(dropped.isPresent());
            event.consume();
        });
        forgetting.setOnFinished(event -> {
            problem = "";
            refresh();
        });
        size(pane);
        refresh();
    }

    /** The two keys that paste everywhere. */
    static boolean pastes(KeyEvent event) {
        return event.getCode() == KeyCode.V && event.isShortcutDown() && !event.isShiftDown() && !event.isAltDown()
                || event.getCode() == KeyCode.INSERT && event.isShiftDown() && !event.isShortcutDown() && !event.isAltDown();
    }

    // ── Which list, which group, where from ────────────────────

    private Node target(List<Watchlist> own, Watchlist chosen) {
        List<Target> all = new ArrayList<>(own.stream().map(Target::new).toList());
        all.add(new Target(null));
        lists.getItems().setAll(all);
        lists.setId("pasted-list");
        lists.setTooltip(new Tooltip("Watchlist, auf die die Werte kommen"));
        lists.setCellFactory(view -> new ListCell<>() {
            @Override protected void updateItem(Target target, boolean nothing) {
                super.updateItem(target, nothing);
                boolean made = !nothing && target != null && target.list() == null;
                setText(nothing || target == null ? null : shortened(target.name()));
                setGraphic(made ? Icons.of(Icons.PLUS, 11) : null);
                StyleSwitch.set(this, "to-be-made", made);
            }
        });
        lists.setValue(all.stream().filter(each -> each.list() == chosen).findFirst().orElse(all.getLast()));
        name.setId("pasted-list-name");
        name.setPromptText(UNNAMED);
        name.setTooltip(new Tooltip("Name der neuen Watchlist"));
        name.setPrefColumnCount(14);
        name.managedProperty().bind(name.visibleProperty());
        groups.setId("pasted-group");
        groups.setTooltip(new Tooltip("Gruppe, in die die Werte kommen"));
        for (Node node : List.of(into, groups)) node.managedProperty().bind(node.visibleProperty());
        lists.valueProperty().addListener((observable, before, target) -> {
            retarget();
            if (target.list() == null) Platform.runLater(name::requestFocus);
        });
        groups.valueProperty().addListener((observable, before, group) -> {
            if (!offering && group != null) picked = group;
        });
        IconButton paste = new IconButton(Icons.PASTE, "Aus der Zwischenablage einfügen", "Strg+V");
        paste.setId("pasted-paste");
        paste.setOnAction(event -> paste());
        IconButton file = new IconButton(Icons.FOLDER, "CSV- oder Textdatei öffnen");
        file.setId("pasted-file");
        file.setOnAction(event -> openFile());
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox bar = new HBox(6, new Label("Liste"), lists, name, into, groups, gap, paste, file);
        bar.getStyleClass().add("toolbar");
        bar.setAlignment(Pos.CENTER_LEFT);
        retarget();
        return bar;
    }

    private static String shortened(String name) {
        return name.length() <= LONGEST_NAME ? name : name.substring(0, LONGEST_NAME - 1).stripTrailing() + "…";
    }

    private Watchlist list() {
        return lists.getValue().list();
    }

    /** Another list: other values stand on it already, and it has other groups. */
    private void retarget() {
        name.setVisible(list() == null);
        offerGroups();
        values.onto(list());
    }

    /** Groups are only spoken of where there are any, on the list or in the text. */
    private void offerGroups() {
        List<Group> offered = new ArrayList<>();
        if (!values.groups().isEmpty()) offered.add(new Group(null));
        offered.add(new Group(""));
        if (list() != null) list().groups().forEach(group -> offered.add(new Group(group)));
        if (!offered.equals(groups.getItems())) {
            offering = true;
            groups.getItems().setAll(offered);
            groups.setValue(offered.contains(picked) ? picked : offered.getFirst());
            offering = false;
        }
        for (Node node : List.of(into, groups)) node.setVisible(offered.size() > 1);
    }

    // ── What is brought along ──────────────────────────────────

    private void paste() {
        Pasted.of(Clipboard.getSystemClipboard()).ifPresentOrElse(this::take, () -> trouble("In der Zwischenablage liegt kein Text. " + HOW));
    }

    private void openFile() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Werte aus einer Datei einfügen");
        chooser.getExtensionFilters().addAll(new FileChooser.ExtensionFilter("CSV- und Textdateien", Pasted.FILES), new FileChooser.ExtensionFilter("Alle Dateien", "*"));
        File folder = new File(store.get(KEPT_FOLDER, ""));
        if (folder.isDirectory()) chooser.setInitialDirectory(folder);
        File file = chooser.showOpenDialog(dialog.getDialogPane().getScene().getWindow());
        if (file == null) return;
        if (file.getParent() != null) store.put(KEPT_FOLDER, file.getParent());
        take(new Pasted("", file.toPath()));
    }

    private void take(Pasted pasted) {
        if (pasted.file() == null) {
            read(pasted);
            return;
        }
        if (values.values().isEmpty()) empty.loading("Die Datei wird gelesen …");
        context.worker().execute(() -> {
            try {
                Pasted read = pasted.read();
                Platform.runLater(() -> read(read));
            } catch (IOException unreadable) {
                Platform.runLater(() -> trouble(unreadable.getMessage()));
            }
        });
    }

    private void read(Pasted pasted) {
        // Pasted twice it is still the same list, and what the user has corrected stays.
        if (pasted.text().equals(text) && !values.values().isEmpty()) return;
        ValueText.Content content = pasted.values();
        if (content.values().isEmpty()) {
            trouble(pasted.file() == null ? "Im kopierten Text steht kein Wert. " + HOW : "In „" + pasted.file().getFileName() + "“ steht kein Wert.");
            return;
        }
        text = pasted.text();
        problem = "";
        forgetting.stop();
        if (!pasted.title().isEmpty() && name.getText().isBlank()) name.setText(pasted.title());
        values.read(content);
        lines.getChildren().setAll(listed());
        scroll.setVvalue(0);
        offerGroups();
        refresh();
        scroll.requestFocus();
    }

    /** One line for each of them, below the group the text names for it. */
    private List<Node> listed() {
        List<Node> listed = new ArrayList<>();
        String above = "";
        for (ManyValues.Value value : values.values()) {
            String group = value.written().group();
            if (!group.equals(above)) listed.add(head(group.isEmpty() ? WatchRow.UNGROUPED : group));
            above = group;
            listed.add(new PastedLine(context, values, value));
        }
        return listed;
    }

    /** Only there as long as the values go where the text says. */
    private Node head(String group) {
        Label head = new Label(group);
        head.getStyleClass().add("pasted-head");
        head.setMaxWidth(Double.MAX_VALUE);
        head.visibleProperty().bind(groups.valueProperty().map(chosen -> chosen.name() == null).orElse(false));
        head.managedProperty().bind(head.visibleProperty());
        return head;
    }

    /** What was there stays; the user is told why nothing new has come. */
    private void trouble(String said) {
        problem = said;
        refresh();
        forgetting.playFromStart();
    }

    private void askAgain() {
        values.again();
    }

    // ── What is known about them ───────────────────────────────

    /** Several answers may come at once; they are shown together. */
    private void changed() {
        if (outdated) return;
        outdated = true;
        Platform.runLater(this::refresh);
    }

    private void refresh() {
        outdated = false;
        boolean any = !values.values().isEmpty();
        scroll.setVisible(any);
        empty.setVisible(!any);
        if (!any) empty.show(Icons.PASTE, problem.isEmpty() ? HOW : problem);
        for (Node each : lines.getChildren()) if (each instanceof PastedLine line) line.show();
        Count count = values.count();
        status.setText(!any ? "" : problem.isEmpty() ? said(count, values.beyond()) : problem);
        // Without a connection the hint above offers to sign in, and then they are looked up by themselves.
        again.setVisible(count.searching() == 0 && count.failed() > 0 && context.connection().stateProperty().get() == ConnectionController.State.CONNECTED);
        add.setDisable(count.searching() > 0 || count.joining() == 0);
    }

    /** How far the search is, then what will happen. */
    static String said(Count count, int beyond) {
        List<String> parts = new ArrayList<>();
        if (count.searching() > 0) parts.add(count.all() - count.searching() + " von " + count.all() + " gesucht");
        else if (count.failed() == count.all()) parts.add("Noch nicht gesucht");
        else if (count.joining() == 0) parts.add("Nichts davon kommt auf die Liste");
        else if (count.joining() == count.all()) parts.add(count.all() == 1 ? "Der Wert kommt auf die Liste" : "Alle " + count.all() + " kommen auf die Liste");
        else parts.add(count.joining() + " von " + count.all() + (count.joining() == 1 ? " kommt" : " kommen") + " auf die Liste");
        if (count.searching() == 0 && count.doubtful() > 0) {
            parts.add(count.doubtful() == count.joining() ? "bitte prüfen" : count.doubtful() == 1 ? "einen davon bitte prüfen" : count.doubtful() + " davon bitte prüfen");
        }
        if (count.searching() == 0 && count.failed() > 0 && count.failed() < count.all()) parts.add(count.failed() == 1 ? "einer nicht gesucht" : count.failed() + " nicht gesucht");
        String said = String.join(", ", parts) + ".";
        return beyond == 0 ? said : said + " " + (beyond == 1 ? "Ein weiterer passt" : beyond + " weitere passen") + " nicht mehr hinein, mehr als " + ValueText.MOST + " auf einmal gehen nicht.";
    }

    private void add() {
        Watchlist list = list();
        String made = name.getText().isBlank() ? UNNAMED : name.getText().strip();
        taker.add(list == null ? UUID.randomUUID().toString() : list.id(), list == null ? made : null, values.joining(groups.getValue().name()));
    }

    // ── The window ─────────────────────────────────────────────

    private void size(DialogPane pane) {
        pane.setMinSize(0, 0);
        pane.setPrefSize(Math.min(Math.max(store.getDouble(KEPT_WIDTH, WIDTH), LEAST_WIDTH), screen.getWidth() - 24),
                Math.min(Math.max(store.getDouble(KEPT_HEIGHT, HEIGHT), LEAST_HEIGHT), screen.getHeight() - 24));
        Stage stage = (Stage) pane.getScene().getWindow();
        stage.addEventHandler(WindowEvent.WINDOW_SHOWN, event -> {
            stage.setMinWidth(Math.min(LEAST_WIDTH, stage.getWidth()));
            stage.setMinHeight(Math.min(LEAST_HEIGHT, stage.getHeight()));
            Dialogs.keepOn(screen, stage);
            WindowEdges.install(stage, pane, () -> {
                store.putDouble(KEPT_WIDTH, stage.getWidth());
                store.putDouble(KEPT_HEIGHT, stage.getHeight());
            });
            // The keys belong to the window, not to its first control: Ctrl+V pastes, Enter adds.
            if (!scroll.isVisible()) pane.getContent().requestFocus();
        });
    }

    /** @param first what is to be read at once; null when the user is to bring it */
    void open(Pasted first) {
        context.connection().stateProperty().addListener(connection);
        dialog.setOnHidden(event -> {
            values.close();
            forgetting.stop();
            context.connection().stateProperty().removeListener(connection);
        });
        dialog.show();
        if (first != null) take(first);
    }
}
