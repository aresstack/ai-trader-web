package demo.ui.fx.research.insight;

import com.aresstack.aitrader.application.insight.Insights;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.insight.Hypothesis;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductText;
import demo.ui.fx.research.product.UnderlyingQuestion;
import demo.ui.fx.search.InstrumentFinder;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.ui.Dialogs;
import demo.ui.fx.ui.SearchableChoice;
import demo.ui.fx.ui.Ui;
import demo.ui.fx.workspace.DesktopContext;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;
import javafx.stage.Window;

import java.time.Duration;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Stating a hypothesis: what the user supposes and why, what the prices should do then, the securities that show it, and
 * what would refute it. Securities and countries are found by their names.
 */
final class HypothesisDialog {
    private static final double WIDTH = 640;
    /** So long the search waits for the share behind a warrant. */
    private static final Duration PATIENCE = Duration.ofSeconds(8);
    /** Time frames on offer; any other can be typed. */
    private static final List<String> HORIZONS = List.of("1 Monat", "3 Monate", "6 Monate", "1 Jahr", "2 Jahre");

    private final Insights insights;
    private final DesktopContext context;
    private final ProductLinks links;
    private final Hypothesis current;
    /** What the user looks at in the program; may be null. */
    private final Instrument focus;
    private final Dialog<Hypothesis> dialog = new Dialog<>();
    private final TextField title = new TextField();
    private final TextArea statement = new TextArea();
    private final ChoiceMenu<Hypothesis.Direction> direction = new ChoiceMenu<>("Wohin die Kurse gehen, wenn die Vermutung stimmt");
    private final SearchableChoice horizon = new SearchableChoice("z. B. 8 Monate");
    private final Chosen<Hypothesis.Security> securities = Chosen.chips(Hypothesis.Security::name);
    private final TextField search = new TextField();
    private final InstrumentFinder finder;
    private final Button take = new Button();
    /** Warrants whose underlying is being looked up. */
    private final Set<Instrument> sought = new LinkedHashSet<>();
    /** What is known of the warrants the user has to help with. The first is asked about, the others wait for their turn. */
    private final Map<Instrument, ProductLink> open = new LinkedHashMap<>();
    /** The warrant the question is about; null while there is none. */
    private Instrument asked;
    private UnderlyingQuestion question;
    private final Label asking = new Label();
    private final VBox below = new VBox(4, asking);
    private final Subscription listening;
    private final Chosen<String> countries = Chosen.chips(Countries::name);
    private final SearchableChoice country = new SearchableChoice("Land suchen");
    private final TextField sectors = new TextField();
    private final CriteriaEditor criteria;

    private HypothesisDialog(Insights insights, DesktopContext context, Hypothesis current, Instrument focus) {
        this.insights = insights;
        this.context = context;
        this.current = current;
        this.focus = focus;
        links = context.research() == null ? ProductLinks.none() : context.research().findOr(ProductLinks.class, ProductLinks.none());
        criteria = new CriteriaEditor(current == null ? List.of() : current.refutation());
        finder = new InstrumentFinder(search, context.overview(), context.worker(), this::place, (found, shift, alt) -> found(found));
        dialog.setTitle(current == null ? "Neue Hypothese" : "Hypothese ändern");
        dialog.getDialogPane().getStyleClass().add("hypothesis-dialog");
        dialog.getDialogPane().setContent(fields());
        fill();
        listening = links.onChange(link -> Platform.runLater(this::told));
        ButtonType save = new ButtonType("Speichern", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(save, new ButtonType("Abbrechen", ButtonBar.ButtonData.CANCEL_CLOSE));
        Node saving = dialog.getDialogPane().lookupButton(save);
        saving.setId("hypothesis-save");
        saving.disableProperty().bind(title.textProperty().isEmpty());
        dialog.setResultConverter(button -> button == save ? draft() : null);
        dialog.setOnShown(event -> title.requestFocus());
        dialog.setOnHidden(event -> {
            finder.hide();
            listening.close();
            // An answer that comes now is for nobody.
            sought.clear();
            open.clear();
            if (question != null) question.close();
        });
        Dialogs.decorate(dialog);
    }

    /**
     * @param current the hypothesis to reword; null for a new one
     * @param focus   the security the user looks at in the program, offered with one click; may be null
     * @return the draft to store; empty when the dialog was cancelled
     */
    static Optional<Hypothesis> ask(Window owner, Insights insights, DesktopContext context, Hypothesis current, Instrument focus) {
        HypothesisDialog asked = new HypothesisDialog(insights, context, current, focus);
        if (owner != null) asked.dialog.initOwner(owner);
        return asked.dialog.showAndWait();
    }

    // ── The fields ──────────────────────────────────────────────

    private Node fields() {
        title.setId("hypothesis-name");
        title.setPromptText("z. B. Neue Zölle belasten Autohersteller");
        statement.setId("hypothesis-reason");
        statement.setPromptText("Was passiert, und warum trifft es diese Unternehmen?");
        statement.setWrapText(true);
        statement.setPrefRowCount(3);
        statement.setMinHeight(Region.USE_PREF_SIZE);
        direction.setId("hypothesis-direction");
        direction.add(Hypothesis.Direction.OPEN, "Ohne Richtung").add(Hypothesis.Direction.RISING, "Steigende Kurse").add(Hypothesis.Direction.FALLING, "Fallende Kurse");
        direction.setOnChosen(criteria::expected);
        horizon.setId("hypothesis-horizon");
        horizon.setItems(HORIZONS);
        horizon.setPrompt("Zeitraum");
        horizon.setMaxWidth(170);
        search.setId("hypothesis-search");
        search.setPromptText("Name, WKN oder ISIN");
        search.setTooltip(new Tooltip("Aktien, an denen sich die Vermutung zeigt; bei einem Optionsschein zählt sein Basiswert"));
        take.setId("hypothesis-take");
        take.setGraphic(Icons.of(Icons.PLUS, 12));
        take.setMinHeight(Ui.CONTROL_HEIGHT);
        take.setMaxWidth(230);
        take.managedProperty().bind(take.visibleProperty());
        HBox finding = new HBox(Ui.GAP, search, take);
        HBox.setHgrow(search, Priority.ALWAYS);
        asking.setId("hypothesis-asking");
        asking.setWrapText(true);
        asking.setMinHeight(Region.USE_PREF_SIZE);
        below.managedProperty().bind(below.visibleProperty());
        below.setVisible(false);
        country.setId("hypothesis-countries");
        country.setItems(Countries.names());
        country.setOnlyListed();
        country.setPrompt("Land hinzufügen");
        country.setOnChosen(name -> {
            countries.add(Countries.code(name));
            country.setText("");
        });
        sectors.setId("hypothesis-sectors");
        sectors.setPromptText("z. B. Halbleiter, Stahl");
        sectors.setTooltip(new Tooltip("Wörter, die in Schlagzeilen gesucht werden, mit Komma getrennt"));
        securities.node().setId("hypothesis-securities");
        countries.node().setId("hypothesis-chosen-countries");

        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(10);
        grid.setPadding(new Insets(12, 14, 8, 14));
        ColumnConstraints names = new ColumnConstraints(), controls = new ColumnConstraints();
        names.setMinWidth(Region.USE_PREF_SIZE);
        controls.setHgrow(Priority.ALWAYS);
        controls.setMinWidth(0);
        grid.getColumnConstraints().addAll(names, controls);
        HBox expected = new HBox(Ui.GAP, direction, horizon);
        expected.setAlignment(Pos.CENTER_LEFT);
        Node[] lines = {title, statement, expected, new VBox(5, securities.node(), finding, below), new VBox(5, countries.node(), country), sectors, criteria};
        String[] labels = {"Vermutung", "Begründung", "Erwartung", "Wertpapiere", "Länder", "Branchen", "Widerlegt, wenn"};
        for (int row = 0; row < lines.length; row++) {
            Label label = new Label(labels[row]);
            label.getStyleClass().add("muted");
            label.setMinHeight(Ui.CONTROL_HEIGHT);
            label.setLabelFor(lines[row]);
            GridPane.setValignment(label, VPos.TOP);
            grid.addRow(row, label, lines[row]);
        }
        grid.setPrefWidth(WIDTH);
        return grid;
    }

    private void fill() {
        securities.onChange(() -> {
            measuring();
            offer();
        });
        if (current != null) {
            title.setText(current.title());
            statement.setText(current.statement());
            direction.setWanted(current.direction());
            horizon.setText(current.horizon());
            securities.addAll(current.instruments());
            countries.addAll(current.countries());
            sectors.setText(String.join(", ", current.sectors()));
        }
        criteria.expected(direction.value());
        measuring();
        offer();
        countries.onChange(this::fit);
        criteria.onChange(this::fit);
    }

    /** The dialog grows and shrinks with what is put together in it. */
    private void fit() {
        Platform.runLater(() -> {
            if (dialog.isShowing()) dialog.getDialogPane().getScene().getWindow().sizeToScene();
        });
    }

    private Hypothesis draft() {
        List<String> branches = Arrays.stream(sectors.getText().split(",")).map(String::strip).filter(part -> !part.isEmpty()).toList();
        // What a machine suggested is the user's from the moment they reword it.
        return new Hypothesis(current == null ? "" : current.id(), 0, title.getText(), statement.getText(), direction.value(), countries.values(), branches, securities.values(),
                horizon.getText(), criteria.values(), current == null ? Hypothesis.State.OPEN : current.state(), Hypothesis.Origin.MANUAL, insights.now());
    }

    // ── The securities ──────────────────────────────────────────

    private void measuring() {
        criteria.securities(securities.values());
        for (Hypothesis.Security security : securities.values()) {
            context.worker().execute(() -> insights.lately(security).ifPresent(prices -> Platform.runLater(() -> criteria.prices(security, prices))));
        }
        fit();
    }

    /** What the user looks at in the program is one click away, as long as it is not chosen yet. */
    private void offer() {
        Instrument subject = links.subject(focus);
        boolean fits = subject != null && !subject.isin().isBlank() && securities.values().stream().noneMatch(security -> security.isin().equals(subject.isin()));
        take.setVisible(fits);
        if (!fits) return;
        take.setText(name(subject));
        take.setTooltip(new Tooltip(name(subject) + " hinzufügen"));
        take.setOnAction(event -> found(focus));
    }

    private String name(Instrument instrument) {
        return context.overview() == null ? instrument.name() : context.overview().commonName(instrument);
    }

    /** A hypothesis is about a company: of a warrant the share behind it is taken. */
    private void found(Instrument found) {
        search.clear();
        ProductLink link = links.find(found);
        if (!link.product() || link.state() != ProductLink.State.SEARCHING) {
            settle(found, link);
            return;
        }
        if (!sought.add(found)) return;
        ask();
        context.worker().execute(() -> {
            ProductLink answer = links.await(found, PATIENCE);
            Platform.runLater(() -> {
                // What nobody could tell in time the user looks up by name. What has been told before is settled.
                if (sought.contains(found)) settle(found, answer.state() == ProductLink.State.SEARCHING ? answer.unanswered() : answer);
            });
        });
    }

    /** Takes the share. Where nobody knows it the user is asked, instead of taking the warrant for a company. */
    private void settle(Instrument found, ProductLink link) {
        boolean placed = !link.product() || link.known();
        sought.remove(found);
        if (placed) open.remove(found);
        else open.put(found, link);
        ask();
        if (placed) add(link.underlying().orElse(found));
    }

    /**
     * Says below the search what is still open about the warrants that were chosen. They are asked about one at a time, and
     * a question stays until it is answered, whatever becomes known about the others.
     */
    private void ask() {
        // Whoever is typing somewhere else by now is not interrupted.
        boolean here = search.isFocused() && search.getText().isEmpty() || take.isFocused() || question != null && question.getChildren().stream().anyMatch(Node::isFocused);
        Instrument next = open.isEmpty() ? null : open.keySet().iterator().next();
        String names = sought.stream().map(warrant -> "„" + name(warrant) + "“").collect(Collectors.joining(" und "));
        asking.setText(next != null ? "Worauf bezieht sich " + ProductText.product(open.get(next)) + " „" + name(next) + "“?" : names.isEmpty() ? ""
                : sought.size() == 1 ? "Basiswert von " + names + " wird gesucht …" : "Basiswerte von " + names + " werden gesucht …");
        below.setVisible(!asking.getText().isEmpty());
        boolean turned = !Objects.equals(next, asked);
        if (turned) {
            if (question != null) question.close();
            // Each has a control of its own, so that nothing of the answer before is left in it.
            question = next == null ? null : new UnderlyingQuestion(links, context.overview(), context.worker(), "hypothesis-underlying");
            below.getChildren().setAll(question == null ? List.of(asking) : List.of(asking, question));
            asked = next;
        }
        if (question != null) question.show(open.get(next));
        if (turned && here) (question == null ? search : question.getChildren().stream().filter(Node::isVisible).findFirst().orElse(search)).requestFocus();
        fit();
    }

    /** More is known about a warrant: the user has named what is behind it, or the program has found it out in the meantime. */
    private void told() {
        for (Instrument warrant : Stream.concat(sought.stream(), open.keySet().stream()).distinct().toList()) {
            ProductLink link = links.find(warrant);
            if (link.state() != ProductLink.State.SEARCHING) settle(warrant, link);
        }
        offer();
    }

    private void add(Instrument instrument) {
        if (securities.values().stream().anyMatch(security -> !security.isin().isEmpty() && security.isin().equals(instrument.isin()))) return;
        securities.add(new Hypothesis.Security(instrument.isin(), instrument.id(), name(instrument)));
    }

    private void place(Popup popup, Region content) {
        Bounds bounds = search.localToScreen(search.getBoundsInLocal());
        if (bounds == null) return;
        content.setPrefWidth(Math.max(360, bounds.getWidth()));
        popup.show(search, bounds.getMinX(), bounds.getMaxY() + 4);
    }
}
