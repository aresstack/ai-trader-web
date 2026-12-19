package demo.ui.fx.panel;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import demo.ui.fx.InstrumentText;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.workspace.DesktopContext;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.math.MathContext;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Optional;

/** Live quote of the group's listing: last price, change, bid/ask, day statistics. */
final class QuotePanel implements WorkspacePanel {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss")
            .withZone(ZoneId.systemDefault());
    private final DesktopContext context;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("Kurse");
    private final VBox root = new VBox(6);
    private final Label name = new Label("Kein Instrument ausgewählt.");
    private final Label last = new Label("–");
    private final Label change = new Label("");
    private final Label status = new Label("");
    private final Label[] values = new Label[8];
    private final ChangeListener<ConnectionController.State> connectionListener =
            (observable, oldValue, state) -> connectionChanged(state);
    private Subscription subscription;
    private Listing listing;
    private long version;
    private boolean closed;

    QuotePanel(DesktopContext context) {
        this.context = context;
        name.getStyleClass().add("heading");
        last.getStyleClass().add("value-large");
        change.getStyleClass().add("heading");
        status.getStyleClass().addAll("caption");
        GridPane grid = new GridPane();
        grid.setHgap(14);
        grid.setVgap(3);
        String[] labels = {"Geld", "Brief", "Eröffnung", "Hoch", "Tief", "Vortag", "Volumen", "Kurszeit"};
        for (int i = 0; i < labels.length; i++) {
            Label caption = new Label(labels[i]);
            caption.getStyleClass().add("caption");
            values[i] = new Label("–");
            grid.add(caption, (i % 2) * 2, i / 2);
            grid.add(values[i], (i % 2) * 2 + 1, i / 2);
        }
        root.setPadding(new Insets(10));
        root.getChildren().addAll(name, new javafx.scene.layout.HBox(10, last, change), grid, status);
        context.connection().stateProperty().addListener(connectionListener);
    }

    @Override public Node node() {
        return root;
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public void apply(PanelState state) {
    }

    @Override public void selectionChanged(Selection selection) {
        listing = selection == null ? null : selection.listing();
        name.setText(selection == null ? "Kein Instrument ausgewählt."
                : selection.instrument().name() + (listing == null ? "" : " · " + InstrumentText.listing(listing)));
        title.set(selection == null ? "Kurse" : "Kurse – " + selection.instrument().name());
        resubscribe();
    }

    @Override public void refresh() {
        resubscribe();
    }

    private void connectionChanged(ConnectionController.State state) {
        boolean recovering = state == ConnectionController.State.RECONNECTING;
        demo.ui.fx.connection.StaleData.mark(root, recovering);
        if (recovering) status.setText(demo.ui.fx.connection.StaleData.NOTICE);
        else resubscribe();
    }

    private void resubscribe() {
        retire();
        long request = ++version;
        clearValues();
        if (listing == null) return;
        if (context.connection().state() != ConnectionController.State.CONNECTED) {
            status.setText("Für Kursdaten mit dem Broker verbinden.");
            return;
        }
        status.setText("Kurse werden geladen …");
        Listing target = listing;
        context.worker().execute(() -> {
            try {
                Subscription created = context.overview().subscribeMarketData(target,
                        snapshot -> Platform.runLater(() -> { if (!closed && version == request) show(snapshot); }),
                        error -> Platform.runLater(() -> {
                            if (!closed && version == request && !context.connection().isRecovering()) status.setText(InstrumentText.failure(error));
                        }));
                Platform.runLater(() -> {
                    if (closed || version != request) closeOffThread(created);
                    else subscription = created;
                });
            } catch (RuntimeException failure) {
                Platform.runLater(() -> { if (!closed && version == request) status.setText(InstrumentText.failure(failure)); });
            }
        });
    }

    private void show(MarketDataSnapshot snapshot) {
        Optional<BigDecimal> lastPrice = snapshot.last().map(MarketDataSnapshot.Quote::price);
        last.setText(lastPrice.map(QuotePanel::number).orElse("–"));
        Optional<BigDecimal> previous = snapshot.previousClose().filter(value -> value.signum() != 0);
        change.getStyleClass().removeAll("price-up", "price-down");
        if (lastPrice.isPresent() && previous.isPresent()) {
            BigDecimal delta = lastPrice.get().subtract(previous.get());
            BigDecimal percent = delta.multiply(BigDecimal.valueOf(100)).divide(previous.get(), MathContext.DECIMAL64);
            change.setText(String.format(Locale.GERMANY, "%+.2f (%+.2f %%)", delta.doubleValue(), percent.doubleValue()));
            change.getStyleClass().add(delta.signum() >= 0 ? "price-up" : "price-down");
        } else {
            change.setText("");
        }
        values[0].setText(snapshot.bid().map(quote -> number(quote.price())).orElse("–"));
        values[1].setText(snapshot.ask().map(quote -> number(quote.price())).orElse("–"));
        values[2].setText(snapshot.open().map(QuotePanel::number).orElse("–"));
        values[3].setText(snapshot.high().map(QuotePanel::number).orElse("–"));
        values[4].setText(snapshot.low().map(QuotePanel::number).orElse("–"));
        values[5].setText(snapshot.previousClose().map(QuotePanel::number).orElse("–"));
        values[6].setText(snapshot.dayVolume().map(QuotePanel::number).orElse("–"));
        values[7].setText(snapshot.last().map(quote -> TIME.format(quote.time())).orElse("–"));
        status.setText("Qualität: " + snapshot.quality() + " · empfangen " + TIME.format(snapshot.receivedAt()));
    }

    private void clearValues() {
        last.setText("–");
        change.setText("");
        for (Label value : values) value.setText("–");
        status.setText(listing == null ? "" : "");
    }

    private static String number(BigDecimal value) {
        return new DecimalFormat("#,##0.####", DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(value);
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
        context.connection().stateProperty().removeListener(connectionListener);
        retire();
    }
}
