package demo.ui.fx;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.InstrumentSearchResult;
import com.aresstack.aitrader.domain.Listing;
import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.util.StringConverter;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Selects an instrument and one of its listings for chart, order and watchlist windows.
 *
 * <p>Searches and listing lookups run off the JavaFX thread; responses of outdated selections
 * are discarded. Hosts react to the chosen listing through {@link #setOnListingSelected}.
 */
/** Instrument and venue choice; wraps onto a second row where a tool window is too narrow. */
public final class InstrumentPicker extends javafx.scene.layout.FlowPane implements AutoCloseable {
    private final MarketOverview overview;
    private final TextField query = new TextField();
    private final ComboBox<Instrument> instruments = new demo.ui.fx.ui.CompactComboBox<>();
    private final ComboBox<Listing> listings = new demo.ui.fx.ui.CompactComboBox<>();
    private final ExecutorService executor;
    private Consumer<Listing> onListingSelected = listing -> { };
    private Consumer<Listing> onUserListingChange = listing -> { };
    private final Button searchButton;
    private Consumer<String> onStatus = text -> { };
    private long version;
    private boolean settingSelection;
    private boolean closed;

    public InstrumentPicker(MarketOverview overview, String idPrefix) {
        super(6, 4);
        setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        setRowValignment(javafx.geometry.VPos.CENTER);
        this.overview = overview;
        this.executor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, idPrefix + "-instrument-picker");
            thread.setDaemon(true);
            return thread;
        });
        query.setId(idPrefix + "-query");
        instruments.setId(idPrefix + "-instruments");
        listings.setId(idPrefix + "-listings");
        query.setPromptText("Name, ISIN oder WKN");
        query.setPrefColumnCount(14);
        query.setOnAction(event -> search());
        searchButton = new demo.ui.fx.ui.IconButton(demo.ui.fx.toolwindow.Icons.SEARCH, "Suchen", "Enter");
        searchButton.setId(idPrefix + "-search");
        searchButton.setOnAction(event -> search());
        configureInstruments();
        configureListings();
        getChildren().addAll(query, searchButton, instruments, listings);
    }

    /** Prefer a single row; FlowPane would otherwise claim its whole wrap length as preferred width. */
    @Override protected double computePrefWidth(double height) {
        double width = 0;
        int count = 0;
        for (javafx.scene.Node child : getManagedChildren()) {
            width += child.prefWidth(-1);
            count++;
        }
        return getInsets().getLeft() + getInsets().getRight() + width + Math.max(0, count - 1) * getHgap();
    }

    public void setOnListingSelected(Consumer<Listing> handler) {
        onListingSelected = handler == null ? listing -> { } : handler;
    }

    /** Notify when the user picks another venue; programmatic changes do not fire. */
    public void setOnUserListingChange(Consumer<Listing> handler) {
        onUserListingChange = handler == null ? listing -> { } : handler;
    }

    /** Hide the free-text search when the instrument comes from the workspace selection. */
    public void setSearchVisible(boolean visible) {
        for (javafx.scene.Node node : List.of(query, searchButton)) {
            node.setVisible(visible);
            node.setManaged(visible);
        }
    }

    /** Hide the instrument combo when the host shows the instrument elsewhere. */
    public void setInstrumentVisible(boolean visible) {
        instruments.setVisible(visible);
        instruments.setManaged(visible);
    }

    /** Drop the current instrument and listing; reports a null listing to the host. */
    public void clear() {
        version++;
        query.clear();
        replaceInstruments(List.of(), null);
        clearListings();
    }

    public void setOnStatus(Consumer<String> handler) {
        onStatus = handler == null ? text -> { } : handler;
    }

    public Instrument instrument() {
        return instruments.getValue();
    }

    public Listing listing() {
        return listings.getValue();
    }

    /** Search for a text typed elsewhere, e.g. in the chart header. */
    public void search(String text) {
        query.setText(text == null ? "" : text);
        search();
    }

    /** User choice of a venue from a menu; reported like a change in the combo box. */
    public void chooseListing(Listing listing) {
        if (listing != null && listings.getItems().contains(listing)) listings.setValue(listing);
    }

    public void chooseInstrument(Instrument instrument) {
        if (instrument != null && instruments.getItems().contains(instrument)) instruments.setValue(instrument);
    }

    public javafx.collections.ObservableList<Listing> listings() {
        return listings.getItems();
    }

    public javafx.beans.property.ReadOnlyObjectProperty<Listing> listingProperty() {
        return listings.valueProperty();
    }

    public javafx.collections.ObservableList<Instrument> instruments() {
        return instruments.getItems();
    }

    public javafx.beans.property.ReadOnlyObjectProperty<Instrument> instrumentProperty() {
        return instruments.valueProperty();
    }

    public void focusQuery() {
        query.requestFocus();
        query.selectAll();
    }

    /** Search instruments for the current query and select the best match. */
    public void search() {
        String text = query.getText() == null ? "" : query.getText().trim();
        long request = ++version;
        replaceInstruments(List.of(), null);
        clearListings();
        if (text.isEmpty()) {
            onStatus.accept("");
            return;
        }
        onStatus.accept("Suche läuft …");
        submit(request, () -> overview.findInstruments(text), result -> showInstruments(text, result));
    }

    /** Show a known instrument and load its listings without searching again. */
    public void showInstrument(Instrument instrument) {
        query.setText(instrument.name());
        replaceInstruments(List.of(instrument), instrument);
        loadListings(instrument);
    }

    /** Show a known listing without any provider request. */
    public void showListing(String instrumentName, Listing listing) {
        Instrument instrument = new Instrument(listing.instrumentId(), instrumentName,
                listing.venue(), listing.currency(), "", "", listing.priceFactor(),
                List.of(listing.exchangeId()));
        version++;
        query.setText(instrumentName);
        replaceInstruments(List.of(instrument), instrument);
        settingSelection = true;
        try {
            listings.getItems().setAll(listing);
            listings.setValue(listing);
        } finally {
            settingSelection = false;
        }
        onListingSelected.accept(listing);
    }

    private void configureInstruments() {
        instruments.setPromptText("Instrument");
        instruments.setPrefWidth(240);
        instruments.setConverter(new StringConverter<>() {
            @Override public String toString(Instrument value) {
                return value == null ? "" : InstrumentText.label(value);
            }
            @Override public Instrument fromString(String value) { return null; }
        });
        instruments.valueProperty().addListener((observable, oldValue, value) -> {
            instruments.setTooltip(value == null ? null : new Tooltip(InstrumentText.details(value)));
            if (!settingSelection) loadListings(value);
        });
    }

    private void configureListings() {
        listings.setPromptText("Handelsplatz");
        listings.setPrefWidth(170);
        listings.setConverter(new StringConverter<>() {
            @Override public String toString(Listing value) {
                return value == null ? "" : InstrumentText.listing(value);
            }
            @Override public Listing fromString(String value) { return null; }
        });
        listings.valueProperty().addListener((observable, oldValue, value) -> {
            if (!settingSelection) {
                onListingSelected.accept(value);
                if (value != null) onUserListingChange.accept(value);
            }
        });
    }

    private void showInstruments(String text, InstrumentSearchResult result) {
        List<Instrument> found = result.instruments();
        if (found.isEmpty()) {
            onStatus.accept("Keine Instrumente gefunden.");
            return;
        }
        Instrument best = SelectionDefaults.instrument(found, text).orElse(found.get(0));
        replaceInstruments(found, best);
        String incomplete = InstrumentText.incompleteHint(result);
        if (!incomplete.isEmpty()) onStatus.accept(incomplete);
        loadListings(best);
    }

    private void loadListings(Instrument instrument) {
        long request = ++version;
        clearListings();
        if (instrument == null) return;
        onStatus.accept("");
        submit(request, () -> overview.listings(instrument), found -> {
            if (found.isEmpty()) {
                onStatus.accept("Keine Handelsplätze gefunden.");
                return;
            }
            Listing preferred = SelectionDefaults.listing(found, SelectionDefaults.preferredExchange())
                    .orElse(found.get(0));
            settingSelection = true;
            try {
                listings.getItems().setAll(found);
                listings.setValue(preferred);
            } finally {
                settingSelection = false;
            }
            onStatus.accept("");
            onListingSelected.accept(preferred);
        });
    }

    private void replaceInstruments(List<Instrument> values, Instrument selected) {
        settingSelection = true;
        try {
            instruments.getItems().setAll(values);
            instruments.setValue(selected);
        } finally {
            settingSelection = false;
        }
    }

    private void clearListings() {
        boolean hadSelection = listings.getValue() != null;
        settingSelection = true;
        try {
            listings.getItems().clear();
            listings.setValue(null);
        } finally {
            settingSelection = false;
        }
        if (hadSelection) onListingSelected.accept(null);
    }

    private <T> void submit(long request, Supplier<T> action, Consumer<T> success) {
        executor.submit(() -> {
            try {
                T result = action.get();
                Platform.runLater(() -> {
                    if (!closed && version == request) success.accept(result);
                });
            } catch (RuntimeException failure) {
                Platform.runLater(() -> {
                    if (!closed && version == request) onStatus.accept(InstrumentText.failure(failure));
                });
            }
        });
    }

    @Override public void close() {
        closed = true;
        version++;
        executor.shutdown();
    }
}
