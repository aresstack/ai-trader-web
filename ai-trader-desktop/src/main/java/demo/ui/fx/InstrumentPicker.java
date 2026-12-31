package demo.ui.fx;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.workspace.ListingPreference;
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
    private boolean stacked;
    private boolean settingSelection;
    private ListingPreference listingPreference = ListingPreference.first();
    private ListingPreference venuePreselection;

    /**
     * Rule for the venue of an instrument shown at one nobody chose: once the venues are known, the rule picks
     * one of them and the dropdown shows it. It may ask the venues, so it runs off the JavaFX thread. Null switches
     * the preselection off.
     */
    public void setVenuePreselection(ListingPreference rule) {
        venuePreselection = rule;
    }

    /** The venue of an instrument that comes without one: the choice the whole application makes, not one of its own. */
    public void setListingPreference(ListingPreference preference) {
        listingPreference = preference == null ? ListingPreference.first() : preference;
    }

    /** Asks the last question again, as long as it has not been answered. */
    private Runnable unanswered = () -> { };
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

    /** Choices as wide as the pane must not keep it from becoming narrower again. */
    @Override protected double computeMinWidth(double height) {
        return stacked ? getInsets().getLeft() + getInsets().getRight() + 120 : super.computeMinWidth(height);
    }

    public void setOnListingSelected(Consumer<Listing> handler) {
        onListingSelected = handler == null ? listing -> { } : handler;
    }

    /** Notify when the user picks another venue; programmatic changes do not fire. */
    public void setOnUserListingChange(Consumer<Listing> handler) {
        onUserListingChange = handler == null ? listing -> { } : handler;
    }

    /** For a narrow form: every choice takes a row of its own and all of its width, so no name is cut. */
    public void stacked(String instrumentName, String listingName) {
        stacked = true;
        choice(instruments, instrumentName);
        choice(listings, listingName);
    }

    private void choice(ComboBox<?> box, String name) {
        box.setAccessibleText(name);
        box.setPromptText(name);
        box.setMinWidth(0);
        wholeRow(box);
    }

    private void wholeRow(javafx.scene.layout.Region row) {
        row.prefWidthProperty().bind(javafx.beans.binding.Bindings.createDoubleBinding(
                () -> Math.max(0, getWidth() - getInsets().getLeft() - getInsets().getRight()), widthProperty(), insetsProperty()));
    }

    /** In a {@link #stacked} form: a control in the row of the security, at the right of its name. */
    public void beside(javafx.scene.Node control) {
        int at = getChildren().indexOf(instruments);
        getChildren().remove(instruments);
        instruments.prefWidthProperty().unbind();
        instruments.setPrefWidth(0);
        instruments.setMaxWidth(Double.MAX_VALUE);
        javafx.scene.layout.HBox.setHgrow(instruments, javafx.scene.layout.Priority.ALWAYS);
        javafx.scene.layout.HBox row = new javafx.scene.layout.HBox(getHgap(), instruments, control);
        row.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        wholeRow(row);
        getChildren().add(at, row);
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

    /**
     * Asks again for what could not be read: call it when the connection is there, e.g. for the other venues of a
     * security that was opened before the login. What is chosen stays.
     */
    public void askAgain() {
        unanswered.run();
    }

    /** Show a known instrument and load its listings without searching again. */
    public void showInstrument(Instrument instrument) {
        query.setText(instrument.name());
        replaceInstruments(List.of(instrument), instrument);
        loadListings(instrument);
    }

    /** Show a known listing without any provider request. */
    public void showListing(String instrumentName, Listing listing) {
        Instrument instrument = fromListing(instrumentName, listing);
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

    /**
     * Show a known listing and offer every other venue of the instrument.
     *
     * <p>The listing is reported at once, so quotes need not wait for the venue lookup. The remaining listings are
     * loaded off the JavaFX thread and added; answers for an outdated selection are discarded.
     *
     * @param chosen the listing stays; otherwise the rule for the venue may take another one
     */
    public void showListingWithAlternatives(Instrument instrument, Listing preselected, boolean chosen) {
        if (preselected == null) {
            showInstrument(instrument);
            return;
        }
        Instrument shown = instrument != null ? instrument : fromListing(preselected.instrumentId(), preselected);
        long request = ++version;
        query.setText(shown.name());
        replaceInstruments(List.of(shown), shown);
        settingSelection = true;
        try {
            listings.getItems().setAll(preselected);
            listings.setValue(preselected);
        } finally {
            settingSelection = false;
        }
        onListingSelected.accept(preselected);
        submit(request, () -> venues(shown, preselected), venues -> {
            addAlternatives(venues);
            if (!chosen && venuePreselection != null) preselect(preselected);
        });
    }

    public void showListingWithAlternatives(Instrument instrument, Listing preselected) {
        showListingWithAlternatives(instrument, preselected, false);
    }

    /** Like {@link #showListingWithAlternatives(Instrument, Listing)} when only the name is known. */
    public void showListingWithAlternatives(String instrumentName, Listing preselected) {
        showListingWithAlternatives(fromListing(instrumentName, preselected), preselected);
    }

    private static Instrument fromListing(String instrumentName, Listing listing) {
        return new Instrument(listing.instrumentId(), instrumentName,
                listing.venue(), listing.currency(), "", "", listing.priceFactor(),
                List.of(listing.exchangeId()));
    }

    private record Offered(List<Listing> listings, Listing preferred) { }

    private record Venues(Instrument instrument, List<Listing> listings) { }

    /** Worker thread: complete a thin instrument (e.g. from a watchlist) before asking for its venues. */
    private Venues venues(Instrument instrument, Listing preselected) {
        Instrument source = instrument;
        if (instrument.exchangeIds().size() <= 1) {
            try {
                source = overview.instrument(instrument.id())
                        .filter(found -> found.id().equals(preselected.instrumentId()))
                        .orElse(instrument);
            } catch (RuntimeException unavailable) {
                source = instrument;
            }
        }
        return new Venues(source, overview.listings(source));
    }

    /** Visibly in the dropdown, and for this chart only; not once the user has picked a venue meanwhile. */
    private void preselect(Listing preselected) {
        Instrument instrument = instruments.getValue();
        List<Listing> offered = List.copyOf(listings.getItems());
        ListingPreference rule = venuePreselection;
        submit(version, () -> rule.choose(instrument, offered), found -> {
            Listing preferred = found.orElse(null), current = listings.getValue();
            if (preferred == null || current == null || !current.id().equals(preselected.id()) || preferred.id().equals(current.id())) return;
            settingSelection = true;
            try {
                listings.setValue(preferred);
            } finally {
                settingSelection = false;
            }
            onListingSelected.accept(preferred);
        });
    }

    private void addAlternatives(Venues venues) {
        Listing current = listings.getValue();
        if (current == null) return;
        List<Listing> merged = new java.util.ArrayList<>();
        boolean contained = false;
        for (Listing found : venues.listings()) {
            if (!found.instrumentId().equals(current.instrumentId())) continue;
            if (found.id().equals(current.id())) {
                // Keep the reported instance, so the host sees no change and keeps its quote.
                merged.add(current);
                contained = true;
            } else {
                merged.add(found);
            }
        }
        if (!contained) merged.add(0, current);
        Instrument instrument = instruments.getValue();
        Instrument resolved = venues.instrument();
        settingSelection = true;
        try {
            if (instrument != null && resolved != instrument && resolved.id().equals(instrument.id())) {
                instruments.getItems().setAll(resolved);
                instruments.setValue(resolved);
            }
            listings.getItems().setAll(merged);
            listings.setValue(current);
        } finally {
            settingSelection = false;
        }
    }

    private void configureInstruments() {
        instruments.setPromptText("Wertpapier");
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
            onStatus.accept("Keine Wertpapiere gefunden.");
            return;
        }
        Instrument best = SelectionDefaults.instrument(found, text).orElse(found.get(0));
        replaceInstruments(found, best);
        loadListings(best);
    }

    private void loadListings(Instrument instrument) {
        long request = ++version;
        clearListings();
        if (instrument == null) return;
        onStatus.accept("");
        ListingPreference rule = venuePreselection, usual = listingPreference;
        submit(request, () -> {
            List<Listing> found = overview.listings(instrument);
            return new Offered(found, (rule == null ? java.util.Optional.<Listing>empty() : rule.choose(instrument, found))
                    .or(() -> usual.choose(instrument, found)).orElse(found.isEmpty() ? null : found.get(0)));
        }, offered -> {
            List<Listing> found = offered.listings();
            if (found.isEmpty()) {
                onStatus.accept("Keine Handelsplätze gefunden.");
                return;
            }
            Listing preferred = offered.preferred();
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
        unanswered = () -> { };
        executor.submit(() -> {
            try {
                T result = action.get();
                Platform.runLater(() -> {
                    if (!closed && version == request) success.accept(result);
                });
            } catch (RuntimeException failure) {
                Platform.runLater(() -> {
                    if (closed || version != request) return;
                    unanswered = () -> {
                        if (closed || version != request) return;
                        onStatus.accept("");
                        submit(request, action, success);
                    };
                    onStatus.accept(InstrumentText.failure(failure));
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
