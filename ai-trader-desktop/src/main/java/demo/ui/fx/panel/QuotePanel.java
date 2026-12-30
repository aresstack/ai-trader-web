package demo.ui.fx.panel;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import demo.ui.fx.InstrumentText;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.connection.Offline;
import demo.ui.fx.connection.StaleData;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.Facts;
import demo.ui.fx.ui.RangeBar;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.math.MathContext;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** Live quote of the group's listing: last price, change, where it lies in today's range, bid/ask, day statistics. */
final class QuotePanel implements WorkspacePanel {
    private static final ZoneId ZONE = ZoneId.systemDefault();
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZONE);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss").withZone(ZONE);

    private final DesktopContext context;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("Kurse");
    private final VenueChoice venueChoice;
    private final EmptyState empty = new EmptyState(Icons.INDEX, "Noch kein Wert gewählt.");
    private final Label last = new Label("–");
    private final Label change = new Label("");
    private final Label low = new Label("–");
    private final Label high = new Label("–");
    private final RangeBar range = new RangeBar();
    private final Facts facts = new Facts();
    private final Label bid = facts.add("Geld"), ask = facts.add("Brief"), open = facts.add("Eröffnung"),
            previousClose = facts.add("Vortag"), volume = facts.add("Volumen"), time = facts.add("Kurszeit");
    private final Label status = new Label("");
    private final BorderPane quote = new BorderPane();
    private final StackPane root = new StackPane();
    private final ChangeListener<ConnectionController.State> connectionListener =
            (observable, oldValue, state) -> connectionChanged(state);
    private PanelState state;
    private Subscription subscription;
    private MarketDataSnapshot shown;
    private Listing listing;
    private boolean chosen;
    private long version;
    private boolean closed;

    QuotePanel(PanelState state, DesktopContext context, FxWorkspace workspace) {
        this.state = state;
        this.context = context;
        venueChoice = new VenueChoice(context, workspace, () -> this.state, venue -> {
            listing = venue;
            resubscribe();
        });
        last.getStyleClass().add("value-large");
        change.getStyleClass().add("heading");
        low.getStyleClass().add("caption");
        high.getStyleClass().add("caption");
        low.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        high.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        HBox price = new HBox(10, last, change);
        price.setAlignment(Pos.BASELINE_LEFT);
        HBox.setHgrow(range, Priority.ALWAYS);
        HBox day = new HBox(8, low, range, high);
        day.setAlignment(Pos.CENTER_LEFT);
        Tooltip.install(day, new Tooltip("Heute: links das Tief, rechts das Hoch, die Marke ist der letzte Kurs."));
        VBox content = new VBox(8, price, day, facts);
        content.setPadding(new Insets(10));
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("edge-to-edge");
        status.getStyleClass().add("panel-status");
        status.setMaxWidth(Double.MAX_VALUE);
        quote.setCenter(scroll);
        quote.setBottom(status);
        root.getStyleClass().add("quote-panel");
        root.getChildren().setAll(empty);
        context.connection().stateProperty().addListener(connectionListener);
        resubscribe();
    }

    @Override public Node node() {
        return root;
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public List<Node> headerControls() {
        return List.of(venueChoice);
    }

    @Override public void apply(PanelState updated) {
        state = updated;
    }

    @Override public void selectionChanged(Selection selection) {
        listing = selection == null ? null : selection.listing();
        chosen = selection != null;
        title.set(selection == null ? "Kurse" : "Kurse – " + selection.instrument().name());
        venueChoice.show(selection);
        resubscribe();
    }

    @Override public void refresh() {
        resubscribe();
    }

    private void connectionChanged(ConnectionController.State now) {
        boolean recovering = now == ConnectionController.State.RECONNECTING;
        if (recovering && shown != null) {
            StaleData.mark(quote, true);
            status.setText(StaleData.NOTICE);
        } else {
            resubscribe();
        }
    }

    private void resubscribe() {
        retire();
        long request = ++version;
        // The last quote of the same listing stays, greyed, until a new one arrives.
        boolean kept = shown != null && shown.listing().equals(listing);
        if (!kept) shown = null;
        StaleData.mark(quote, kept);
        empty.action(null, null);
        if (!kept) root.getChildren().setAll(empty);
        if (!chosen) {
            empty.show(Icons.INDEX, "Noch kein Wert gewählt.");
            return;
        }
        if (Offline.is(context.connection())) {
            Offline.show(empty, context.connection(), "Kurse");
            if (kept) status.setText("Nicht verbunden · Kurs von " + stamp(shown.receivedAt()));
            return;
        }
        if (listing == null) {
            empty.loading("Handelsplatz wird ermittelt …");
            return;
        }
        empty.loading("Kurse werden geladen …");
        Listing target = listing;
        context.worker().execute(() -> {
            try {
                Subscription created = context.overview().subscribeMarketData(target,
                        snapshot -> Platform.runLater(() -> { if (!closed && version == request) show(snapshot); }),
                        error -> Platform.runLater(() -> {
                            if (!closed && version == request && !context.connection().isLinkDown()) failed(error);
                        }));
                Platform.runLater(() -> {
                    if (closed || version != request) closeOffThread(created);
                    else subscription = created;
                });
            } catch (RuntimeException failure) {
                Platform.runLater(() -> { if (!closed && version == request) failed(failure); });
            }
        });
    }

    private void failed(Throwable failure) {
        String reason = InstrumentText.failure(failure);
        if (shown != null) {
            StaleData.mark(quote, true);
            status.setText("Die Anzeige ist veraltet: " + reason);
        } else {
            empty.show(Icons.ALERT, "Der Kurs konnte nicht geladen werden.").reason(reason).action("Erneut versuchen", this::resubscribe);
        }
    }

    void show(MarketDataSnapshot snapshot) {
        shown = snapshot;
        StaleData.mark(quote, false);
        if (!root.getChildren().contains(quote)) root.getChildren().setAll(quote);
        Optional<BigDecimal> price = snapshot.last().map(MarketDataSnapshot.Quote::price);
        last.setText(price.map(QuotePanel::price).orElse("–"));
        Optional<BigDecimal> previous = snapshot.previousClose().filter(value -> value.signum() != 0);
        change.getStyleClass().removeAll("price-up", "price-down");
        if (price.isPresent() && previous.isPresent()) {
            BigDecimal delta = price.get().subtract(previous.get());
            BigDecimal percent = delta.multiply(BigDecimal.valueOf(100)).divide(previous.get(), MathContext.DECIMAL64);
            change.setText(String.format(Locale.GERMANY, "%+.2f (%+.2f %%)", delta.doubleValue(), percent.doubleValue()));
            if (delta.signum() != 0) change.getStyleClass().add(delta.signum() > 0 ? "price-up" : "price-down");
        } else {
            change.setText("");
        }
        low.setText(snapshot.low().map(QuotePanel::price).orElse("–"));
        high.setText(snapshot.high().map(QuotePanel::price).orElse("–"));
        if (price.isPresent() && snapshot.low().isPresent() && snapshot.high().isPresent()) {
            range.set(snapshot.low().get().doubleValue(), price.get().doubleValue(), snapshot.high().get().doubleValue());
        } else {
            range.clear();
        }
        bid.setText(snapshot.bid().map(QuotePanel::side).orElse("–"));
        ask.setText(snapshot.ask().map(QuotePanel::side).orElse("–"));
        open.setText(snapshot.open().map(QuotePanel::price).orElse("–"));
        previousClose.setText(snapshot.previousClose().map(QuotePanel::price).orElse("–"));
        volume.setText(snapshot.dayVolume().map(QuotePanel::amount).orElse("–"));
        time.setText(snapshot.last().map(value -> stamp(value.time())).orElse("–"));
        String age = InstrumentText.priceAge(snapshot.quality());
        status.setText((age.isEmpty() ? "Stand " : age + " · ") + stamp(snapshot.receivedAt()));
    }

    /** A price, and how many pieces are offered at it. */
    private static String side(MarketDataSnapshot.Quote quote) {
        return price(quote.price()) + (quote.size() == null || quote.size().signum() <= 0 ? "" : " × " + amount(quote.size()));
    }

    private static String stamp(Instant value) {
        if (value == null) return "–";
        return LocalDate.ofInstant(value, ZONE).equals(LocalDate.now(ZONE)) ? TIME.format(value) : DAY.format(value);
    }

    private static String price(BigDecimal value) {
        return new DecimalFormat("#,##0.00##", DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(value);
    }

    private static String amount(BigDecimal value) {
        return new DecimalFormat("#,##0.##", DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(value);
    }

    private void retire() {
        Subscription previous = subscription;
        subscription = null;
        if (previous != null) context.worker().execute(previous::close);
    }

    private void closeOffThread(Subscription value) {
        context.worker().execute(value::close);
    }

    @Override public void close() {
        closed = true;
        version++;
        venueChoice.close();
        context.connection().stateProperty().removeListener(connectionListener);
        retire();
    }
}
