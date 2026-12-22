package demo.ui.fx;

import com.aresstack.aitrader.application.LiveNews;
import com.aresstack.aitrader.application.NewsFilter;
import com.aresstack.aitrader.application.NewsSelection;
import com.aresstack.aitrader.domain.NewsHistoryMode;
import com.aresstack.aitrader.domain.NewsPeriod;
import com.aresstack.aitrader.application.ReadNewsArticle;
import javafx.geometry.Orientation;
import com.aresstack.aitrader.domain.NewsHeadline;
import demo.ui.fx.connection.ConnectionController;
import javafx.beans.value.ChangeListener;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.transformation.SortedList;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.scene.control.*;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.TreeSet;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

public final class LiveNewsView extends BorderPane implements AutoCloseable {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM. HH:mm")
            .withZone(ZoneId.systemDefault());
    private final LiveNews news;
    private final NewsArticleReader reader;
    private final SplitPane split = new SplitPane();
    private final ConnectionController connection;
    private final javafx.collections.ObservableList<NewsHeadline> headlines = FXCollections.observableArrayList();
    private final javafx.collections.ObservableList<NewsHeadline> shown = FXCollections.observableArrayList();
    private final SortedList<NewsHeadline> sorted = new SortedList<>(shown);
    private final TableView<NewsHeadline> table = new TableView<>(sorted);
    private final ComboBox<NewsPeriod> range = new demo.ui.fx.ui.CompactComboBox<>(NewsPeriod::label);
    private final demo.ui.fx.ui.ValueChip sourceChip = new demo.ui.fx.ui.ValueChip("Quellen filtern");
    private final demo.ui.fx.ui.ValueChip countryChip = new demo.ui.fx.ui.ValueChip("Länder und Regionen filtern");
    private final demo.ui.fx.ui.SearchField search = new demo.ui.fx.ui.SearchField("Filtern …", demo.ui.fx.toolwindow.Icons.FILTER);
    private final Label status = new Label();
    private final javafx.scene.control.ToggleButton filterToggle = new demo.ui.fx.ui.ToggleIconButton(
            demo.ui.fx.toolwindow.Icons.LINK, "Nur Nachrichten zum ausgewählten Instrument");
    private final ChangeListener<ConnectionController.State> sessionListener;
    private Task<List<NewsHeadline>> activeTask;
    private boolean closed;
    private com.aresstack.aitrader.domain.Instrument instrumentFilter;
    private boolean onlySelectedInstrument;
    private java.util.function.Consumer<Boolean> onOnlySelectedChanged = value -> { };
    private Consumer<FilterSettings> onFiltersChanged = value -> { };
    private Set<String> sources = Set.of();
    private Set<String> countries = Set.of();
    private NewsSelection selection;
    private boolean applying;
    private Instant loadedSince;
    private boolean loaded;

    public LiveNewsView(LiveNews news, ReadNewsArticle articles, ConnectionController connection) {
        this.news = news;
        this.reader = new NewsArticleReader(articles);
        this.connection = connection;
        sorted.comparatorProperty().bind(table.comparatorProperty());
        configureTable();
        configureFilters();
        split.getItems().setAll(table);
        split.setOrientation(Orientation.VERTICAL);
        setCenter(split);
        table.getSelectionModel().selectedItemProperty().addListener((o, previous, next) -> {
            if (connection.state() == ConnectionController.State.CONNECTED) reader.select(next);
            else reader.clear();
            showReader(next != null);
        });
        setBottom(status);
        BorderPane.setMargin(status, new Insets(3, 5, 3, 5));
        sessionListener = (observable, previous, next) -> sessionChanged(next);
        connection.stateProperty().addListener(sessionListener);
        sessionChanged(connection.state());
    }

    /** Restrict the list to headlines the provider tagged with the given instrument. */
    public void setInstrumentFilter(com.aresstack.aitrader.domain.Instrument instrument) {
        instrumentFilter = instrument;
        applyFilter();
    }

    public void setOnlySelectedInstrument(boolean value) {
        onlySelectedInstrument = value;
        if (filterToggle.isSelected() != value) filterToggle.setSelected(value);
        applyFilter();
    }

    /** Notified when the user flips the instrument filter in the toolbar. */
    public void setOnOnlySelectedChanged(java.util.function.Consumer<Boolean> handler) {
        onOnlySelectedChanged = handler == null ? value -> { } : handler;
    }

    /** Period, source and country filters of one view; empty sets mean "all". */
    public record FilterSettings(NewsPeriod period, Set<String> sources, Set<String> countries) {
        public FilterSettings {
            period = period == null ? NewsPeriod.ALL : period;
            sources = sources == null ? Set.of() : Set.copyOf(sources);
            countries = countries == null ? Set.of() : Set.copyOf(countries);
        }
    }

    /** Restore persisted filters without notifying {@link #setOnFiltersChanged}. */
    public void setFilters(FilterSettings settings) {
        FilterSettings value = settings == null ? new FilterSettings(null, null, null) : settings;
        applying = true;
        try {
            range.setValue(value.period());
            sources = value.sources();
            countries = value.countries();
        } finally {
            applying = false;
        }
        applyFilter();
        reloadForServerPeriod();
    }

    public FilterSettings filters() {
        return new FilterSettings(range.getValue(), sources, countries);
    }

    /** Notified when the user changes period, source or country filters. */
    public void setOnFiltersChanged(Consumer<FilterSettings> handler) {
        onFiltersChanged = handler == null ? value -> { } : handler;
    }

    /** Last filter result, e.g. for tests and status displays. */
    public NewsSelection selection() {
        return selection;
    }

    /** Offer the instrument filter as a toggle in the filter row. */
    public void showFilterToggle(boolean show) {
        filterToggle.setVisible(show);
        filterToggle.setManaged(show);
    }

    /** Select and show an article by id, e.g. from a command. */
    public void openArticle(String articleId) {
        headlines.stream().filter(item -> item.id().equals(articleId)).findFirst()
                .ifPresent(item -> table.getSelectionModel().select(item));
    }

    /** The headline selected in the list; {@code null} when none is. */
    public NewsHeadline selectedHeadline() {
        return table.getSelectionModel().getSelectedItem();
    }

    public List<MenuItem> layoutOptions() {
        ToggleGroup group = new ToggleGroup();
        RadioMenuItem below = new RadioMenuItem("Lesebereich unten");
        below.setToggleGroup(group);
        below.setSelected(split.getOrientation() == Orientation.VERTICAL);
        below.setOnAction(event -> setReaderOrientation(Orientation.VERTICAL));
        RadioMenuItem right = new RadioMenuItem("Lesebereich rechts");
        right.setToggleGroup(group);
        right.setSelected(split.getOrientation() == Orientation.HORIZONTAL);
        right.setOnAction(event -> setReaderOrientation(Orientation.HORIZONTAL));
        return List.of(below, right);
    }

    /**
     * CSV export and print of the headline list, and print of the open article. Article texts are
     * licensed content: they are only printed on request and never written to a file.
     */
    public List<MenuItem> exportOptions() {
        MenuItem article = demo.ui.fx.export.ExportActions.item("Artikel drucken …", () -> reader.printable()
                .ifPresent(values -> demo.ui.fx.export.PrintPreview.show(demo.ui.fx.export.ExportActions.window(this),
                        values[0], area -> demo.ui.fx.export.PrintPages.article(values[0], values[1], values[2], area))));
        article.disableProperty().bind(reader.nothingToPrint());
        MenuItem csv = demo.ui.fx.export.ExportActions.csv(table, () -> "Nachrichten");
        MenuItem print = demo.ui.fx.export.ExportActions.print(table, () -> "Nachrichten");
        print.setText("Schlagzeilen drucken …");
        csv.setText("Schlagzeilen als CSV exportieren …");
        return List.of(article, print, csv);
    }

    private void setReaderOrientation(Orientation orientation) {
        split.setOrientation(orientation);
        if (split.getItems().contains(reader)) split.setDividerPositions(0.55);
    }

    /** The reader only takes space while an article is open. */
    private void showReader(boolean show) {
        if (show && !split.getItems().contains(reader)) {
            split.getItems().add(reader);
            split.setDividerPositions(0.55);
        } else if (!show) {
            split.getItems().remove(reader);
        }
    }

    private void configureTable() {
        TableColumn<NewsHeadline, java.time.Instant> time = new TableColumn<>("Zeit");
        time.setCellValueFactory(value -> new javafx.beans.property.ReadOnlyObjectWrapper<>(value.getValue().time()));
        time.setCellFactory(column -> new TableCell<>() {
            @Override protected void updateItem(java.time.Instant item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : DATE.format(item));
            }
        });
        time.setPrefWidth(84);
        time.setMinWidth(78);
        TableColumn<NewsHeadline, String> source = new TableColumn<>("Quelle");
        source.setCellValueFactory(value -> new ReadOnlyStringWrapper(value.getValue().source()));
        source.setPrefWidth(64);
        source.setMinWidth(58);
        TableColumn<NewsHeadline, String> headline = new TableColumn<>("Überschrift");
        headline.setCellValueFactory(value -> new ReadOnlyStringWrapper(value.getValue().headline()));
        headline.setPrefWidth(400);
        table.getColumns().setAll(List.of(time, source, headline));
        time.setSortType(TableColumn.SortType.DESCENDING);
        table.getSortOrder().setAll(List.of(time));
        table.setId("news-table");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label("Keine Nachrichten"));
    }

    private void configureFilters() {
        range.getItems().setAll(NewsPeriod.values());
        range.setValue(NewsPeriod.ALL);
        range.setTooltip(new Tooltip("Zeitraum"));
        range.valueProperty().addListener((o, old, next) -> {
            applyFilter();
            if (!applying) {
                reloadForServerPeriod();
                onFiltersChanged.accept(filters());
            }
        });
        for (demo.ui.fx.ui.ValueChip chip : List.of(sourceChip, countryChip)) chip.setMenuSide(javafx.geometry.Side.BOTTOM);
        sourceChip.setItems(() -> facetItems(true));
        countryChip.setItems(() -> facetItems(false));
        search.textProperty().addListener((o, old, next) -> applyFilter());
        filterToggle.setVisible(false);
        filterToggle.setManaged(false);
        filterToggle.selectedProperty().addListener((o, old, next) -> {
            if (onlySelectedInstrument == next) return;
            setOnlySelectedInstrument(next);
            onOnlySelectedChanged.accept(next);
        });
        demo.ui.fx.ui.Toolbar filters = new demo.ui.fx.ui.Toolbar(range, sourceChip, countryChip, search, filterToggle).grow(search);
        status.getStyleClass().add("panel-status");
        setTop(filters);
    }

    private NewsFilter currentFilter() {
        boolean restrict = onlySelectedInstrument && instrumentFilter != null;
        return new NewsFilter(range.getValue(), sources, countries, search.getText(),
                restrict ? instrumentFilter.id() : null);
    }

    private void applyFilter() {
        NewsHeadline previous = table.getSelectionModel().getSelectedItem();
        selection = currentFilter().apply(headlines, news.historyMode(), Instant.now(), ZoneId.systemDefault());
        shown.setAll(selection.matches());
        if (previous != null) {
            shown.stream().filter(item -> item.id().equals(previous.id())).findFirst()
                    .ifPresent(item -> table.getSelectionModel().select(item));
        }
        sourceChip.setValue("Quelle: " + summary(sources));
        countryChip.setValue("Land: " + summary(countries));
        table.setPlaceholder(new Label(headlines.isEmpty() ? "Keine Nachrichten" : "Keine Treffer für die gewählten Filter"));
        if (activeTask == null && connection.state() == ConnectionController.State.CONNECTED) {
            status.setText(statusText(selection));
            status.setTooltip(new Tooltip(coverageText(selection)));
        }
    }

    private String statusText(NewsSelection result) {
        if (result.instrumentTagsMissing()) return "Keine Instrumentzuordnung vom Anbieter";
        StringBuilder text = new StringBuilder(result.matches().size() + " von " + result.coverage().total());
        if (onlySelectedInstrument && instrumentFilter != null) text.append(" · ").append(instrumentFilter.name());
        if (result.periodExceedsCoverage()) {
            text.append(" · Bestand erst ab ").append(DATE.format(result.coverage().oldest()));
        }
        if (!countries.isEmpty() && !countries.contains(NewsFilter.UNSPECIFIED) && result.withoutCountry() > 0) {
            text.append(" · ").append(result.withoutCountry()).append(" ohne Länderangabe");
        }
        return text.toString();
    }

    /** Distinguish what the provider delivered from what is merely filtered locally. */
    private static String coverageText(NewsSelection result) {
        var coverage = result.coverage();
        String origin = coverage.mode().label();
        if (coverage.empty()) return origin + ": keine Meldungen geliefert";
        return origin + ": " + coverage.total() + " Meldungen vom " + DATE.format(coverage.oldest())
                + " bis " + DATE.format(coverage.newest())
                + (coverage.mode() == NewsHistoryMode.SNAPSHOT
                ? "\nÄltere Meldungen liefert dieser Anbieter nicht; Zeiträume filtern nur den Bestand." : "");
    }

    private static String summary(Set<String> values) {
        if (values.isEmpty()) return "Alle";
        if (values.size() == 1) return label(values.iterator().next());
        return values.size() + " gewählt";
    }

    private static String label(String value) {
        return NewsFilter.UNSPECIFIED.equals(value) ? "Ohne Angabe" : value;
    }

    /** Values present in the delivered headlines plus restored selections that are currently absent. */
    private List<MenuItem> facetItems(boolean source) {
        Set<String> chosen = source ? sources : countries;
        TreeSet<String> values = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        if (selection != null) values.addAll(source ? selection.sources() : selection.countries());
        chosen.stream().filter(value -> !value.isEmpty()).forEach(values::add);
        int missing = selection == null ? 0 : source ? selection.withoutSource() : selection.withoutCountry();
        List<MenuItem> items = new java.util.ArrayList<>();
        MenuItem all = new MenuItem("Alle");
        all.setOnAction(event -> setFacet(source, Set.of()));
        all.setDisable(chosen.isEmpty());
        items.add(all);
        if (values.isEmpty() && missing == 0) {
            MenuItem none = new MenuItem(source ? "Anbieter liefert keine Quellen" : "Anbieter liefert keine Länder");
            none.setDisable(true);
            items.add(none);
            return items;
        }
        items.add(new SeparatorMenuItem());
        for (String value : values) items.add(facetItem(source, chosen, value, value));
        if (missing > 0 || chosen.contains(NewsFilter.UNSPECIFIED)) {
            items.add(facetItem(source, chosen, NewsFilter.UNSPECIFIED, "Ohne Angabe (" + missing + ")"));
        }
        return items;
    }

    private MenuItem facetItem(boolean source, Set<String> chosen, String value, String text) {
        CheckMenuItem item = new CheckMenuItem(text);
        item.setSelected(chosen.contains(value));
        item.setOnAction(event -> {
            Set<String> next = new LinkedHashSet<>(chosen);
            if (item.isSelected()) next.add(value);
            else next.remove(value);
            setFacet(source, next);
        });
        return item;
    }

    private void setFacet(boolean source, Set<String> values) {
        if (source) sources = Set.copyOf(values);
        else countries = Set.copyOf(values);
        applyFilter();
        onFiltersChanged.accept(filters());
    }

    /** With server history a longer period needs a new server query; snapshots only filter locally. */
    private void reloadForServerPeriod() {
        if (news.historyMode() != NewsHistoryMode.SERVER_HISTORY) return;
        Instant since = range.getValue().start(Instant.now(), ZoneId.systemDefault()).orElse(null);
        if (!loaded || (loadedSince != null && (since == null || since.isBefore(loadedSince)))) refresh();
    }

    private void sessionChanged(ConnectionController.State state) {
        if (closed) return;
        demo.ui.fx.connection.StaleData.mark(table, state == ConnectionController.State.RECONNECTING);
        if (state == ConnectionController.State.CONNECTED) {
            refresh();
        } else if (state == ConnectionController.State.RECONNECTING) {
            // Keep the headlines; the refresh after the resume replaces them in one go.
            cancelLoad();
            status.setText(demo.ui.fx.connection.StaleData.NOTICE);
        } else {
            cancelLoad();
            loaded = false;
            headlines.clear();
            shown.clear();
            reader.clear();
            status.setText(state == ConnectionController.State.CONNECTING ? "Anmeldung …" : "Nicht verbunden");
        }
    }

    public void refresh() {
        if (closed || activeTask != null || connection.state() != ConnectionController.State.CONNECTED) return;
        status.setText("");
        Instant since = range.getValue().start(Instant.now(), ZoneId.systemDefault()).orElse(null);
        Task<List<NewsHeadline>> task = new Task<>() {
            @Override protected List<NewsHeadline> call() { return news.load(since); }
        };
        activeTask = task;
        task.setOnSucceeded(event -> {
            if (activeTask != task || closed) return;
            activeTask = null;
            loadedSince = since;
            loaded = true;
            headlines.setAll(task.getValue());
            applyFilter();
            reloadForServerPeriod(); // the period may have widened while this load was running
        });
        task.setOnFailed(event -> {
            if (activeTask != task || closed) return;
            activeTask = null;
            status.setText(demo.ui.fx.InstrumentText.failure(task.getException()));
        });
        Thread.ofVirtual().name("news-snapshot").start(task);
    }

    private void cancelLoad() {
        if (activeTask != null) {
            activeTask.cancel(true);
            activeTask = null;
        }
    }

    @Override public void close() {
        closed = true;
        cancelLoad();
        connection.stateProperty().removeListener(sessionListener);
        reader.close();
    }
}
