package demo.ui.fx.settings;

import com.aresstack.aitrader.application.port.Subscription;
import demo.ui.fx.setup.access.Access;
import demo.ui.fx.setup.access.Access.Entry;
import demo.ui.fx.setup.access.Access.Page;
import demo.ui.fx.setup.access.Access.Step;
import demo.ui.fx.setup.access.AccessState;
import demo.ui.fx.setup.access.AccessState.Kind;
import demo.ui.fx.setup.access.Accesses;
import demo.ui.fx.setup.report.Confidential;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.InfoSign;
import demo.ui.fx.ui.KeyPage;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;

/**
 * One access as the settings and the setup show it: its name and its state with the one button that helps, below
 * them what it is good for and what it costs, and while something is missing the field for it with the way to the
 * provider's page. What is pasted there is kept at once and tried.
 */
final class AccessRow extends VBox implements SettingsSection.Described {
    private final Access access;
    private final Accesses accesses;
    private final Label name = new Label();
    private final Label state = new Label();
    private final Button act = new Button();
    private final IconButton more = new IconButton(Icons.MORE, "Mehr");
    private final Label about = new Label();
    /** Null where nothing is typed in. */
    private final TextField field;
    private final HBox setUp = new HBox(8);
    private final Label problem = new Label();
    private final List<Subscription> watched;
    private final ReadOnlyBooleanWrapper keeping = new ReadOnlyBooleanWrapper(this, "keeping");
    /** Why what stands in the field could not be kept. */
    private final ReadOnlyStringWrapper refusal = new ReadOnlyStringWrapper(this, "refusal", "");
    /** The user wants to replace what is there. */
    private boolean replacing;

    AccessRow(Access access, Accesses accesses) {
        this.access = access;
        this.accesses = accesses;
        String id = "access-" + access.id();
        setId(id);
        getStyleClass().add("access-row");
        name.setId(id + "-name");
        name.getStyleClass().add("access-name");
        name.setMinWidth(Region.USE_PREF_SIZE);
        state.setId(id + "-state");
        state.getStyleClass().add("access-state");
        state.setWrapText(true);
        state.setMinWidth(0);
        act.setId(id + "-act");
        act.setMinWidth(Region.USE_PREF_SIZE);
        act.setOnAction(event -> act());
        more.setId(id + "-more");
        more.setOnAction(event -> menu().show(more, Side.BOTTOM, 0, 0));
        about.setId(id + "-about");
        about.getStyleClass().add("access-about");
        about.setWrapText(true);
        about.setMinHeight(Region.USE_PREF_SIZE);
        problem.setId(id + "-problem");
        problem.getStyleClass().add("access-problem");
        problem.setWrapText(true);
        problem.setMinHeight(Region.USE_PREF_SIZE);
        problem.managedProperty().bind(problem.textProperty().isNotEmpty());
        problem.visibleProperty().bind(problem.managedProperty());
        field = access.entry().map(this::field).orElse(null);
        setUp.setAlignment(Pos.CENTER_LEFT);
        setUp.setVisible(false);
        setUp.managedProperty().bind(setUp.visibleProperty());
        Region between = new Region();
        HBox.setHgrow(between, Priority.ALWAYS);
        HBox head = new HBox(6, name, new InfoSign(access.offer().help()), between, state, act, more);
        head.setAlignment(Pos.CENTER_LEFT);
        getChildren().addAll(head, about, setUp, problem);
        watched = List.of(access.observe(() -> Platform.runLater(this::update)), accesses.keePass().observe(() -> Platform.runLater(this::update)),
                accesses.onOpen(() -> Platform.runLater(this::tryAgain)));
        update();
    }

    /** Whether something entered is on its way to where it is kept. */
    ReadOnlyBooleanProperty keepingProperty() {
        return keeping.getReadOnlyProperty();
    }

    /** Why something entered is not kept yet; empty while there is nothing to lose. */
    ReadOnlyStringProperty refusalProperty() {
        return refusal.getReadOnlyProperty();
    }

    String title() {
        return name.getText();
    }

    /**
     * What it is good for, what it costs, how one sets it up and whether it works. Of its state only the plain word is
     * told: what stands in the row may name an amount.
     */
    @Override public SettingsSection.Entry entry() {
        Access.Offer offer = access.offer();
        List<String> help = new ArrayList<>(List.of(about.getText() + ".", offer.help()));
        for (Page page : offer.pages()) help.add("Der Link „" + page.text() + "“ öffnet die Seite dafür.");
        access.entry().ifPresent(entry -> help.add("In das Feld „" + entry.prompt() + "“ kommt, was fehlt; "
                + (entry.secret() ? "ein eingefügter Schlüssel wird sofort in KeePass gespeichert und geprüft." : "es gilt, sobald man das Feld verlässt.")
                + " Steht schon etwas da, kommt das Feld über „Mehr“ wieder."));
        return new SettingsSection.Entry(title(), String.join(" ", help), this, List.of(), AccessState.of(access.state().kind()).text());
    }

    /** Whoever is led here wants to enter what is missing. */
    @Override public void requestFocus() {
        if (field != null && setUp.isVisible()) field.requestFocus();
        else act.requestFocus();
    }

    void close() {
        watched.forEach(Subscription::close);
    }

    private TextField field(Entry entry) {
        TextField input = entry.secret() ? new PasswordField() {
            @Override public void paste() {
                super.paste();
                enter();
            }
        } : new TextField(entry.now().get()) {
            @Override public void paste() {
                super.paste();
                enter();
            }
        };
        input.setId(getId() + "-field");
        input.setPromptText(entry.prompt());
        input.setTooltip(new Tooltip(entry.secret() ? "Eingefügt wird der Schlüssel sofort in KeePass gespeichert und geprüft."
                : "Gilt sofort, wenn du das Feld verlässt."));
        input.setMinWidth(120);
        HBox.setHgrow(input, Priority.ALWAYS);
        input.setOnAction(event -> enter());
        input.focusedProperty().addListener((observable, before, focused) -> {
            // Somebody who only looks something up in another window has not finished typing.
            if (!focused && input.getScene() != null && input.getScene().getWindow().isFocused()) enter();
        });
        input.textProperty().addListener((observable, before, text) -> {
            if (text.isBlank()) refusal.set("");
        });
        return input;
    }

    private void update() {
        AccessState now = access.state();
        Access.Offer offer = access.offer();
        Kind kind = now.kind();
        name.setText(offer.name());
        about.setText(offer.purpose() + " · " + offer.price());
        state.setText(now.text());
        Confidential.mark(amount(state), state);
        state.setTooltip(now.reason().isEmpty() ? null : new Tooltip(now.reason()));
        state.setGraphic(sign(kind));
        state.getStyleClass().remove("access-trouble");
        if (trouble(kind)) state.getStyleClass().add("access-trouble");
        // Greyed out while it works, the button keeps the word that was pressed.
        if (kind != Kind.CHECKING || act.getText().isEmpty()) {
            act.setText(kind == Kind.OFF ? "Einschalten" : access.step().map(Step::name).orElse("Prüfen"));
        }
        act.setDisable(kind == Kind.CHECKING || nothingToCheck(kind));
        more.setVisible(field != null || !offer.pages().isEmpty() || !access.more().isEmpty());
        // While it is asked, everything below stays as it is, unless the user has something to do meanwhile.
        if (kind == Kind.CHECKING) {
            if (!now.reason().isEmpty()) problem.setText(now.reason());
            return;
        }
        boolean open = field == null ? kind == Kind.MISSING && !offer.pages().isEmpty()
                : kind == Kind.MISSING && access.step().isEmpty() || kind == Kind.REFUSED || replacing || !refusal.get().isEmpty();
        if (open && !setUp.isVisible()) setUp.getChildren().setAll(ways(offer.pages()));
        setUp.setVisible(open);
        boolean told = kind == Kind.SIGNED_OUT || trouble(kind) && (kind != Kind.CLOSED || field == null);
        problem.setText(!refusal.get().isEmpty() ? refusal.get() : told ? now.reason() : "");
        Confidential.mark(amount(problem), problem);
    }

    /** Nothing has been entered, and a key cannot lie in KeePass either: the field below or the coupling comes first. */
    private boolean nothingToCheck(Kind kind) {
        return kind == Kind.MISSING && access.step().isEmpty()
                && access.entry().map(entry -> !entry.secret() || !accesses.keePass().coupled()).orElse(false);
    }

    /** Whether it says how much money the user has at a provider. */
    private static boolean amount(Label said) {
        return said.getText().indexOf('$') >= 0 || said.getText().indexOf('€') >= 0;
    }

    /** The field with the page for the next step beside it; without a field every page. */
    private List<Node> ways(List<Page> pages) {
        List<Node> ways = new ArrayList<>();
        if (field != null) ways.add(field);
        for (Page page : field != null ? pages.stream().limit(1).toList() : pages) {
            Hyperlink link = new Hyperlink(page.text());
            link.getStyleClass().addAll("key-page-link", "settings-link");
            link.setMinWidth(Region.USE_PREF_SIZE);
            link.setTooltip(new Tooltip("Öffnet " + page.address() + " im Browser"));
            link.setOnAction(event -> KeyPage.open(page.address()));
            ways.add(link);
        }
        return ways;
    }

    private static Node sign(Kind kind) {
        if (kind == Kind.CHECKING) {
            ProgressIndicator turning = new ProgressIndicator();
            turning.setMinSize(12, 12);
            turning.setPrefSize(12, 12);
            turning.setMaxSize(12, 12);
            return turning;
        }
        if (kind == Kind.WORKS) return Icons.of(Icons.CHECK, 13);
        return trouble(kind) ? Icons.of(Icons.ALERT, 13) : null;
    }

    /** It should work and does not; what was never set up is no trouble. */
    private static boolean trouble(Kind kind) {
        return switch (kind) {
            case REFUSED, SILENT, USED_UP, CLOSED -> true;
            case WORKS, MISSING, SIGNED_OUT, OFF, UNTRIED, CHECKING -> false;
        };
    }

    private void act() {
        if (access.state().kind() == Kind.OFF) work(() -> access.use(true));
        else access.step().ifPresentOrElse(step -> work(() -> access.take(step)), () -> work(access::check));
    }

    /** Keeps what stands in the field and has it tried; nothing happens when it is kept already. */
    private void enter() {
        Entry entry = access.entry().orElseThrow();
        String text = field.getText().strip();
        if (keeping.get() || text.equals(entry.now().get())) return;
        keeping.set(true);
        accesses.worker().execute(() -> {
            try {
                access.enter(text, () -> Platform.runLater(() -> kept(entry)));
            } catch (RuntimeException refused) {
                Platform.runLater(() -> {
                    keeping.set(false);
                    refusal.set(said(refused, "Das wurde nicht gespeichert."));
                    update();
                });
            }
        });
    }

    private void kept(Entry entry) {
        keeping.set(false);
        refusal.set("");
        replacing = false;
        if (entry.secret()) field.clear();
    }

    /** KeePass can be used now: what it could not take before is still in the field. */
    private void tryAgain() {
        if (!refusal.get().isEmpty()) enter();
    }

    private void work(Runnable doing) {
        accesses.worker().execute(() -> {
            try {
                doing.run();
            } catch (RuntimeException failure) {
                Platform.runLater(() -> problem.setText(said(failure, "Das hat nicht geklappt.")));
            }
        });
    }

    private static String said(RuntimeException failure, String otherwise) {
        return failure.getMessage() == null ? otherwise : failure.getMessage();
    }

    /** What is rarely needed: another key, switching off, the pages. */
    private ContextMenu menu() {
        ContextMenu menu = new ContextMenu();
        if (field != null && !setUp.isVisible()) {
            menu.getItems().add(item(access.entry().orElseThrow().secret() ? "Anderen Schlüssel einfügen" : "Ändern", () -> {
                replacing = true;
                update();
                field.requestFocus();
            }));
        }
        if (access.choice().isPresent() && access.state().kind() != Kind.OFF) {
            menu.getItems().add(item("Ausschalten", () -> work(() -> access.use(false))));
        }
        for (Step step : access.more()) menu.getItems().add(item(step.name(), () -> work(() -> access.take(step))));
        List<Page> pages = access.offer().pages();
        if (!menu.getItems().isEmpty() && !pages.isEmpty()) menu.getItems().add(new SeparatorMenuItem());
        for (Page page : pages) {
            MenuItem open = item(page.text(), () -> KeyPage.open(page.address()));
            open.setGraphic(Icons.of(Icons.GLOBE, 13));
            menu.getItems().add(open);
        }
        return menu;
    }

    private static MenuItem item(String text, Runnable action) {
        MenuItem item = new MenuItem(text);
        item.setOnAction(event -> action.run());
        return item;
    }
}
