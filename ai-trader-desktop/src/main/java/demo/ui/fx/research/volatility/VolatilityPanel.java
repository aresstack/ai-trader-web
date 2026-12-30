package demo.ui.fx.research.volatility;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.volatility.ExpectedVolatility;
import com.aresstack.aitrader.application.volatility.Volatilities;
import com.aresstack.aitrader.application.volatility.VolatilityPicture;
import com.aresstack.aitrader.application.volatility.VolatilityPicture.Own;
import com.aresstack.aitrader.application.volatility.VolatilityText;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.statistics.VolatilityProfile;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.RangeBar;
import demo.ui.fx.ui.Terms;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * "Volatilität": how much the security in focus fluctuates and how much the market expects it to, made for the narrow
 * side column. A warrant shows its underlying, and how dear it is itself.
 */
final class VolatilityPanel implements WorkspacePanel, Presentable {
    private static final String ACTUAL = "So stark hat der Kurs in den letzten 20 Handelstagen geschwankt, auf ein Jahr gerechnet.";

    /** A figure with its name above and a word on where it comes from below. */
    private static final class Tile extends VBox {
        private final Label value = new Label("–");
        private final Label note = new Label();
        private final Tooltip tip = new Tooltip();

        Tile(String name, String term, String mark, String id) {
            Region key = new Region();
            key.getStyleClass().addAll("volatility-key", mark);
            Label caption = new Label(name, key);
            caption.getStyleClass().add("caption");
            Terms.explain(caption, term);
            value.getStyleClass().add("volatility-value");
            value.setId(id);
            value.setMinWidth(Region.USE_PREF_SIZE);
            note.getStyleClass().add("caption");
            tip.setWrapText(true);
            tip.setMaxWidth(340);
            getChildren().addAll(caption, value, note);
            setMinWidth(0);
            setPrefWidth(120);
            HBox.setHgrow(this, Priority.ALWAYS);
        }

        void show(String figure, String below, String explanation) {
            value.setText(figure);
            note.setText(below);
            tip.setText(explanation);
            for (Label label : List.of(value, note)) label.setTooltip(explanation.isEmpty() ? null : tip);
        }
    }

    /** A line with a name at the left and a value at the right. */
    private static final class Line extends HBox {
        private final Label caption = new Label();
        private final Label value = new Label();

        Line(String name, String id) {
            super(8);
            caption.setText(name);
            caption.getStyleClass().add("caption");
            caption.setMinWidth(Region.USE_PREF_SIZE);
            Region between = new Region();
            HBox.setHgrow(between, Priority.ALWAYS);
            value.getStyleClass().add("fact-value");
            value.setId(id);
            value.setMinWidth(Region.USE_PREF_SIZE);
            setAlignment(Pos.CENTER_LEFT);
            getChildren().addAll(caption, between, value);
        }

        void show(String text, String explanation) {
            visible(this, !text.isEmpty());
            value.setText(text);
            Tooltip tip = explanation.isEmpty() ? null : new Tooltip(explanation);
            if (tip != null) {
                tip.setWrapText(true);
                tip.setMaxWidth(340);
            }
            value.setTooltip(tip);
        }
    }

    private final Volatilities volatilities;
    private final ConnectionController connection;
    private final ChangeListener<ConnectionController.State> reconnected = (property, before, state) -> {
        if (state == ConnectionController.State.CONNECTED) refresh();
    };
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(PanelKind.VOLATILITY.label());
    private final Tile expected = new Tile("Erwartet", "Implizite Volatilität", "expected", "volatility-expected");
    private final Tile actual = new Tile("Tatsächlich", "Historische Volatilität", "actual", "volatility-actual");
    private final Label headline = new Label();
    private final Tooltip reason = new Tooltip();
    private final RangeBar standing = new RangeBar();
    private final Tooltip standingTip = new Tooltip();
    private final HBox standingRow;
    private final VolatilityCurve curve = new VolatilityCurve();
    private final Line day = new Line("An einem Tag üblich", "volatility-day");
    private final Line own = new Line("Dieser Schein", "volatility-own");
    private final Line peers = new Line("Vergleichbare Scheine", "volatility-peers");
    private final VBox content;
    private final EmptyState empty = new EmptyState(Icons.VOLATILITY, "Noch kein Wert gewählt.");
    private final StackPane root;
    private Instrument instrument;
    private VolatilityPicture picture;
    private Subscription following;
    private boolean closed;

    VolatilityPanel(Volatilities volatilities, ConnectionController connection) {
        this.volatilities = volatilities;
        this.connection = connection;
        headline.setId("volatility-headline");
        headline.getStyleClass().add("volatility-headline");
        headline.setWrapText(true);
        headline.setMinHeight(Region.USE_PREF_SIZE);
        for (Tooltip tip : List.of(reason, standingTip)) {
            tip.setWrapText(true);
            tip.setMaxWidth(340);
        }
        Label calm = new Label("ruhig"), wild = new Label("unruhig");
        calm.getStyleClass().add("caption");
        wild.getStyleClass().add("caption");
        calm.setMinWidth(Region.USE_PREF_SIZE);
        wild.setMinWidth(Region.USE_PREF_SIZE);
        standing.setId("volatility-standing");
        HBox.setHgrow(standing, Priority.ALWAYS);
        standingRow = new HBox(8, calm, standing, wild);
        standingRow.setAlignment(Pos.CENTER);
        Tooltip.install(standingRow, standingTip);
        VBox.setVgrow(curve, Priority.ALWAYS);
        content = new VBox(8, new HBox(12, expected, actual), headline, standingRow, curve, own, peers, day);
        content.getStyleClass().add("volatility-content");
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.setFitToHeight(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("volatility-scroll");
        root = new StackPane(scroll, empty);
        root.setId("volatility-panel");
        content.setVisible(false);
        connection.stateProperty().addListener(reconnected);
    }

    @Override public Node node() {
        return root;
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public Presentable presentable() {
        return this;
    }

    @Override public void apply(PanelState state) {
    }

    @Override public void selectionChanged(Selection selection) {
        Instrument next = selection == null ? null : selection.instrument();
        if (next != null && instrument != null && next.id().equals(instrument.id())) return;
        instrument = next;
        follow();
    }

    @Override public void refresh() {
        follow();
    }

    /** What is on screen stays until the first figures of the next security are there; that takes a moment only. */
    private void follow() {
        if (following != null) following.close();
        following = null;
        if (instrument == null || closed) return;
        Instrument asked = instrument;
        if (picture == null) empty.loading("Kurse werden geladen");
        following = volatilities.follow(asked, next -> Platform.runLater(() -> {
            if (!closed && asked == instrument) paint(next);
        }));
    }

    void paint(VolatilityPicture next) {
        picture = next;
        content.setVisible(!next.empty());
        empty.setVisible(next.empty());
        if (next.empty()) {
            if (next.loadingActual() || next.searching()) empty.loading("Kurse werden geladen");
            else empty.show(Icons.VOLATILITY, "Zu " + next.subject().name() + " gibt es zu wenige Kurse.");
            return;
        }
        expected.show(next.expected().map(ExpectedVolatility::value).map(VolatilityText::percent).orElse("–"),
                next.expected().map(VolatilityText::basis).orElse(next.searching() ? "wird ermittelt" : "zu wenige Scheine"),
                next.expected().map(VolatilityText::origin).orElse(next.searching() ? "Die Preise der Optionsscheine werden gelesen."
                        : "Zu " + next.subject().name() + " gibt es keinen Volatilitätsindex und nicht genug passende Optionsscheine."));
        actual.show(next.actual().map(VolatilityProfile::recent).map(VolatilityText::percent).orElse("–"),
                next.actual().isPresent() ? "letzter Monat" : next.loadingActual() ? "wird ermittelt" : "zu wenige Kurse", ACTUAL);
        String says = VolatilityText.headline(next);
        headline.setText(says);
        visible(headline, !says.isEmpty());
        reason.setText(VolatilityText.reason(next));
        headline.setTooltip(reason.getText().isEmpty() ? null : reason);
        visible(standingRow, next.rank().isPresent());
        next.rank().ifPresent(rank -> standing.set(0, rank, 1));
        standingTip.setText(VolatilityText.standing(next));
        VolatilityProfile.Span month = next.actual().map(profile -> profile.spans().get(0)).filter(VolatilityProfile.Span::comparable).orElse(null);
        curve.show(next.actualCourse(), next.expectedCourse(), month);
        visible(curve, !curve.empty());
        Optional<Own> warrant = next.own();
        own.show(warrant.map(value -> VolatilityText.percent(value.volatility())).orElse(""), "Die Schwankung, die im Preis dieses Scheins steckt.");
        peers.show(warrant.filter(value -> value.peers().isPresent()).map(value -> VolatilityText.percent(value.peers().getAsDouble())).orElse(""),
                "Die Mitte der Scheine mit ähnlichem Basispreis und ähnlicher Laufzeit.");
        // Beside a warrant's price the amount would otherwise pass for the warrant's own.
        day.caption.setText(warrant.isPresent() ? "Basiswert an einem Tag" : "An einem Tag üblich");
        day.show(VolatilityText.usualDay(next), "An zwei von drei Tagen bewegt sich der Kurs von " + next.subject().name() + " höchstens so weit, gerechnet mit der "
                + (next.expected().isPresent() ? "erwarteten" : "tatsächlichen") + " Schwankung.");
    }

    private static void visible(Node node, boolean shown) {
        node.setVisible(shown);
        node.setManaged(shown);
    }

    // ── For the advisors ────────────────────────────────────────

    @Override public String heading() {
        return "Schwankung";
    }

    @Override public boolean loading() {
        return picture == null ? instrument != null : picture.loadingActual() || picture.searching();
    }

    @Override public List<Item> items() {
        if (picture == null || picture.empty()) return List.of();
        List<Item> items = new ArrayList<>();
        picture.expected().ifPresent(now -> items.add(new Item("expected", "Erwartet: " + VolatilityText.percent(now.value()) + ". " + VolatilityText.origin(now))));
        picture.actual().ifPresent(past -> items.add(new Item("actual", "Tatsächlich: " + VolatilityText.percent(past.recent()) + ". " + ACTUAL)));
        add(items, "headline", (VolatilityText.headline(picture) + " " + VolatilityText.reason(picture).replace("\n\n", " ")).strip());
        add(items, "standing", VolatilityText.standing(picture));
        if (!curve.empty()) items.add(new Item("curve", "Verlauf der Schwankung in den letzten zwölf Monaten"));
        picture.own().ifPresent(value -> items.add(new Item("own", "Dieser Schein: " + VolatilityText.percent(value.volatility()))));
        add(items, "day", picture.usualDay().isEmpty() ? "" : "An einem Tag üblich: " + VolatilityText.usualDay(picture));
        return items;
    }

    private static void add(List<Item> items, String id, String text) {
        if (!text.isEmpty()) items.add(new Item(id, text));
    }

    @Override public Optional<Spot> show(String id) {
        Node node = switch (id) {
            case "expected" -> expected;
            case "actual" -> actual;
            case "headline" -> headline;
            case "standing" -> standingRow;
            case "curve" -> curve;
            case "own" -> own;
            case "day" -> day;
            default -> null;
        };
        return node == null || !node.isVisible() ? Optional.empty()
                : Optional.of(new Spot(node, () -> node.getScene() == null || !node.isVisible() ? null : node.getLayoutBounds()));
    }

    @Override public void release() {
    }

    @Override public void close() {
        closed = true;
        connection.stateProperty().removeListener(reconnected);
        if (following != null) following.close();
    }
}
