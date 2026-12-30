package demo.ui.fx;

import com.aresstack.aitrader.application.LiveNews;
import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.NewsFilter;
import com.aresstack.aitrader.application.NewsSelection;
import com.aresstack.aitrader.domain.NewsHistoryMode;
import com.aresstack.aitrader.domain.NewsPeriod;
import com.aresstack.aitrader.application.ReadNewsArticle;
import javafx.geometry.Orientation;
import com.aresstack.aitrader.domain.NewsHeadline;
import demo.ui.fx.connection.ConnectionController;
import javafx.application.Platform;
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
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.").withZone(ZoneId.systemDefault());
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
            demo.ui.fx.toolwindow.Icons.TARGET, "Nur Nachrichten zum ausgewählten Instrument");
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
    /** Additional news source next to the broker feed; null when none is installed. */
    private final com.aresstack.aitrader.application.news.CombinedNews combined;
    private final ComboBox<com.aresstack.aitrader.application.news.NewsViewFilter.Origin> origin =
            new demo.ui.fx.ui.CompactComboBox<>();
    private final javafx.scene.control.ToggleButton sectorToggle = new demo.ui.fx.ui.ToggleIconButton(
            demo.ui.fx.toolwindow.Icons.SECTOR, "Auch Branchenmeldungen zeigen");
    private final javafx.scene.control.ToggleButton marketToggle = new demo.ui.fx.ui.ToggleIconButton(
            demo.ui.fx.toolwindow.Icons.INDEX, "Auch allgemeine Marktmeldungen zeigen");
    private final demo.ui.fx.research.news.NewsSourcesPane sourcesPane = new demo.ui.fx.research.news.NewsSourcesPane();
    private final BorderPane detail = new BorderPane();
    private final java.util.Map<String, com.aresstack.aitrader.domain.news.NewsEntry> entries = new java.util.HashMap<>();
    private com.aresstack.aitrader.application.news.CombinedNews.Result combinedResult;
    private List<NewsHeadline> brokerHeadlines = List.of();
    private com.aresstack.aitrader.application.news.NewsSourceState brokerState =
            com.aresstack.aitrader.application.news.NewsSourceState.off("");
    private String brokerFailure;
    private boolean recombinePending;
    private NewsInGerman german = NewsInGerman.none();
    private Subscription translated;

    public LiveNewsView(LiveNews news, ReadNewsArticle articles, ConnectionController connection) {
        this(news, articles, connection, demo.ui.fx.research.news.MarketIntel.get().news());
    }

    /**
     * @param combined additional news source merged into the list; null shows the broker feed only
     */
    public LiveNewsView(LiveNews news, ReadNewsArticle articles, ConnectionController connection,
                        com.aresstack.aitrader.application.news.CombinedNews combined) {
        this.combined = combined;
        this.news = news;
        this.reader = new NewsArticleReader(articles);
        this.connection = connection;
        sorted.comparatorProperty().bind(table.comparatorProperty());
        configureTable();
        configureFilters();
        split.getItems().setAll(table);
        split.setOrientation(Orientation.VERTICAL);
        setCenter(split);
        detail.setCenter(reader);
        startFeedTimer();
        table.getSelectionModel().selectedItemProperty().addListener((o, previous, next) -> {
            com.aresstack.aitrader.domain.news.NewsEntry entry = next == null ? null : entries.get(next.id());
            // An article only the additional source carried has no text at the broker: show its sources and links.
            boolean external = entry != null && !entry.carriedBy(com.aresstack.aitrader.application.news.NewsMerger.COMDIRECT);
            if (connection.state() == ConnectionController.State.CONNECTED && !external) reader.select(next);
            else reader.clear();
            boolean sources = entry != null && (external || entry.evidence().size() > 1 || !entry.similar().isEmpty());
            sourcesPane.show(sources ? entry : null, combined == null ? "" : originLabel(entry), external);
            detail.setTop(null);
            detail.setCenter(external ? sourcesPane : reader);
            if (sources && !external) detail.setTop(sourcesPane);
            showReader(next != null);
        });
        setBottom(status);
        BorderPane.setMargin(status, new Insets(3, 5, 3, 5));
        sessionListener = (observable, previous, next) -> sessionChanged(next);
        connection.stateProperty().addListener(sessionListener);
        sessionChanged(connection.state());
    }

    /** Shows foreign headlines in German as far as they are translated. */
    public void setGerman(NewsInGerman service) {
        if (translated != null) translated.close();
        german = service;
        translated = service.onChange(() -> Platform.runLater(table::refresh));
        table.refresh();
    }

    /** Menu entry that shows foreign headlines in German or as they were written; it holds for every window. */
    public List<MenuItem> languageOptions() {
        CheckMenuItem item = new CheckMenuItem("Überschriften auf Deutsch");
        item.setSelected(german.on());
        item.setOnAction(event -> german.on(item.isSelected()));
        String hint = german.obstacle().isEmpty() ? german.spentToday().map(cost -> "Heute " + cost).orElse("") : german.obstacle();
        if (hint.isEmpty()) return List.of(item);
        MenuItem note = new MenuItem(hint);
        note.setDisable(true);
        return List.of(item, note);
    }

    /** Restrict the list to headlines the provider tagged with the given instrument. */
    public void setInstrumentFilter(com.aresstack.aitrader.domain.Instrument instrument) {
        boolean changed = !java.util.Objects.equals(instrumentFilter == null ? null : instrumentFilter.id(),
                instrument == null ? null : instrument.id());
        instrumentFilter = instrument;
        applyFilter();
        // Company news of the additional source belong to one instrument: merge again for the new one.
        if (changed && combined != null && loaded) recombine();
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
    /**
     * A right-click on a headline offers to hand it to the advisor; greyed out while no headline is chosen.
     */
    public void setOnAskAdvisor(java.util.function.Consumer<NewsHeadline> handler) {
        javafx.scene.control.MenuItem ask = new javafx.scene.control.MenuItem("Berater fragen");
        ask.setId("news-ask-advisor");
        ask.setOnAction(event -> {
            NewsHeadline chosen = selectedHeadline();
            if (chosen != null) handler.accept(chosen);
        });
        javafx.scene.control.ContextMenu menu = new javafx.scene.control.ContextMenu(ask);
        menu.setOnShowing(event -> ask.setDisable(selectedHeadline() == null));
        table.setContextMenu(menu);
    }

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
        if (split.getItems().contains(detail)) split.setDividerPositions(0.55);
    }

    /** The reader only takes space while an article is open. */
    private void showReader(boolean show) {
        if (show && !split.getItems().contains(detail)) {
            split.getItems().add(detail);
            split.setDividerPositions(0.55);
        } else if (!show) {
            split.getItems().remove(detail);
        }
    }

    private void configureTable() {
        TableColumn<NewsHeadline, java.time.Instant> time = new TableColumn<>("Zeit");
        time.setCellValueFactory(value -> new javafx.beans.property.ReadOnlyObjectWrapper<>(value.getValue().time()));
        time.setCellFactory(column -> new TableCell<>() {
            @Override protected void updateItem(java.time.Instant item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    return;
                }
                NewsHeadline row = getIndex() >= 0 && getIndex() < getTableView().getItems().size()
                        ? getTableView().getItems().get(getIndex()) : null;
                com.aresstack.aitrader.domain.news.NewsEntry entry = row == null ? null : entries.get(row.id());
                // No invented time of day: a day stays a day, an unknown time is marked as observed.
                setText(entry == null ? DATE.format(item) : switch (entry.precision()) {
                    case EXACT -> DATE.format(item);
                    case DAY -> DAY.format(item);
                    case OBSERVED -> "ges. " + DATE.format(item);
                });
            }
        });
        TableColumn<NewsHeadline, String> source = new TableColumn<>("Quelle");
        source.setCellValueFactory(value -> new ReadOnlyStringWrapper(value.getValue().source()));
        TableColumn<NewsHeadline, String> headline = new TableColumn<>("Überschrift");
        headline.setCellValueFactory(value -> new ReadOnlyStringWrapper(value.getValue().headline()));
        headline.setCellFactory(column -> new TableCell<>() {
            @Override protected void updateItem(String text, boolean empty) {
                super.updateItem(text, empty);
                java.util.Optional<String> translated = empty || text == null ? java.util.Optional.empty() : german.headline(text);
                setText(empty ? null : translated.orElse(text));
                setTooltip(translated.map(ignored -> new Tooltip("Original: " + text)).orElse(null));
                // Only what is on screen is translated.
                if (!empty && text != null && translated.isEmpty()) german.wish(List.of(text));
            }
        });
        table.getColumns().setAll(List.of(time, source, headline));
        demo.ui.fx.ui.TableColumns columns = demo.ui.fx.ui.TableColumns.of(table, "news").always(time).fills(headline).optional(source);
        if (combined != null) {
            TableColumn<NewsHeadline, String> from = new TableColumn<>("Herkunft");
            from.setId("news-origin-column");
            from.setCellValueFactory(value -> {
                com.aresstack.aitrader.domain.news.NewsEntry entry = entries.get(value.getValue().id());
                return new ReadOnlyStringWrapper(entry == null ? "comdirect"
                        : demo.ui.fx.research.news.NewsSourcesPane.origin(entry, originLabel(entry)));
            });
            table.getColumns().add(2, from);
            columns.optional(from);
        }
        time.setSortType(TableColumn.SortType.DESCENDING);
        table.getSortOrder().setAll(List.of(time));
        table.setId("news-table");
        columns.install();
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
        // In a narrow window the filters leave one after the other, the least used first; nothing is cut off.
        demo.ui.fx.ui.FitRow filters = new demo.ui.fx.ui.FitRow(demo.ui.fx.ui.Ui.GAP);
        filters.getStyleClass().add("toolbar");
        javafx.scene.Node country = filters.givesWay(countryChip, demo.ui.fx.ui.Ui.GAP);
        javafx.scene.Node source = filters.givesWay(sourceChip, demo.ui.fx.ui.Ui.GAP);
        filters.shrinks(search);
        HBox.setHgrow(search, Priority.ALWAYS);
        filters.getChildren().addAll(range, source, country, search, filterToggle);
        if (combined != null) {
            String label = combined.externalLabel();
            origin.setId("news-origin");
            ((demo.ui.fx.ui.CompactComboBox<com.aresstack.aitrader.application.news.NewsViewFilter.Origin>) origin)
                    .setLabel(value -> switch (value) {
                        case ALL -> "Alle";
                        case ADDITIONAL -> "Nur zusätzliche (" + label + ")";
                        case COMDIRECT -> "comdirect";
                    });
            origin.getItems().setAll(com.aresstack.aitrader.application.news.NewsViewFilter.Origin.values());
            origin.setValue(com.aresstack.aitrader.application.news.NewsViewFilter.Origin.ALL);
            origin.setTooltip(new Tooltip("Nachrichtenquelle"));
            origin.valueProperty().addListener((o, old, next) -> applyFilter());
            for (javafx.scene.control.ToggleButton toggle : List.of(sectorToggle, marketToggle)) {
                toggle.setVisible(false);
                toggle.setManaged(false);
                toggle.selectedProperty().addListener((o, old, next) -> applyFilter());
            }
            filters.getChildren().add(1, filters.givesWay(origin, demo.ui.fx.ui.Ui.GAP));
            filters.getChildren().addAll(sectorToggle, marketToggle);
        }
        status.getStyleClass().add("panel-status");
        setTop(filters);
    }

    private NewsFilter currentFilter() {
        boolean restrict = onlySelectedInstrument && instrumentFilter != null;
        // With an additional source the instrument, source and scope part is applied first, see sourceFiltered().
        return new NewsFilter(range.getValue(), sources, countries, search.getText(),
                restrict && combinedResult == null ? instrumentFilter.id() : null);
    }

    private com.aresstack.aitrader.application.news.NewsViewFilter viewFilter() {
        boolean restrict = onlySelectedInstrument && instrumentFilter != null;
        return new com.aresstack.aitrader.application.news.NewsViewFilter(origin.getValue(),
                restrict ? instrumentFilter.id() : null, sectorToggle.isSelected(), marketToggle.isSelected());
    }

    /** Rows after the source filter and, with a selected instrument, the company, sector and market scope. */
    private List<NewsHeadline> sourceFiltered() {
        if (combinedResult == null) return headlines;
        return viewFilter().apply(combinedResult.entries()).stream()
                .map(com.aresstack.aitrader.domain.news.NewsEntry::headline).toList();
    }

    /** Source filter of this view, e.g. for tests and commands. */
    public void setOrigin(com.aresstack.aitrader.application.news.NewsViewFilter.Origin value) {
        origin.setValue(value);
    }

    /** Also show market news of the additional source while an instrument is selected. */
    public void setWithMarketNews(boolean value) {
        marketToggle.setSelected(value);
    }

    /** Last comparison with the additional source; null without one or before the first load. */
    public com.aresstack.aitrader.application.news.CombinedNews.Result combined() {
        return combinedResult;
    }

    private void applyFilter() {
        NewsHeadline previous = table.getSelectionModel().getSelectedItem();
        boolean scoped = combined != null && onlySelectedInstrument && instrumentFilter != null;
        for (javafx.scene.control.ToggleButton toggle : List.of(sectorToggle, marketToggle)) {
            toggle.setVisible(scoped);
            toggle.setManaged(scoped);
        }
        selection = currentFilter().apply(sourceFiltered(), news.historyMode(), Instant.now(), ZoneId.systemDefault());
        shown.setAll(selection.matches());
        if (previous != null) {
            shown.stream().filter(item -> item.id().equals(previous.id())).findFirst()
                    .ifPresent(item -> table.getSelectionModel().select(item));
        }
        sourceChip.setValue("Quelle: " + summary(sources));
        countryChip.setValue("Land: " + summary(countries));
        table.setPlaceholder(new Label(headlines.isEmpty() ? "Keine Nachrichten" : "Keine Treffer für die gewählten Filter"));
        if (activeTask == null && connection.state() == ConnectionController.State.CONNECTED) {
            status.setText(statusText(selection) + comparisonText());
            status.setTooltip(new Tooltip(coverageText(selection) + comparisonDetails()));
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

    /** Short trial-run figures of the additional source for the status line. */
    private String comparisonText() {
        if (combinedResult == null) return brokerFailure == null ? "" : " · " + brokerFailure;
        var comparison = combinedResult.comparison();
        var line = comparison.source(combined.externalProvider());
        StringBuilder text = new StringBuilder(" · ").append(combined.externalLabel()).append(": ");
        if (line.delivered() == 0 && line.failed()) text.append(line.failure());
        else {
            text.append(line.delivered()).append(" Meldungen, ").append(line.duplicates()).append(" Dubletten, ")
                    .append(line.additional()).append(" zusätzlich");
            if (line.failed()) text.append(" (").append(line.failure()).append(")");
        }
        if (!comparison.complete()) text.append(" · Abgleich unvollständig");
        if (brokerFailure != null) text.append(" · comdirect: ").append(brokerFailure);
        return text.toString();
    }

    private String comparisonDetails() {
        if (combinedResult == null) return "";
        StringBuilder text = new StringBuilder("\n\n").append(combinedResult.comparison().describe());
        if (combinedResult.sources().size() > 1) {
            for (var source : combinedResult.sources()) text.append("\n").append(source.describe());
            if (!combined.accessNote().isBlank()) text.append("\n\n").append(combined.accessNote());
        } else if (!combined.accessNote().isBlank()) {
            text.append("\n").append(combined.externalLabel()).append(": ").append(combined.accessNote());
        }
        var symbol = combinedResult.symbol();
        if (instrumentFilter != null) {
            text.append("\nUS-Symbol für ").append(instrumentFilter.name()).append(": ")
                    .append(symbol.known() ? symbol.symbol() + (symbol.note().isBlank() ? "" : " (" + symbol.note() + ")")
                            : symbol.note().isBlank() ? "nicht zugeordnet" : symbol.note());
        }
        text.append("\nDer Abgleich vergleicht Adressen und Titel. Verzögerte Quelle, keine Echtzeit.");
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
            combinedResult = null;
            entries.clear();
            brokerHeadlines = List.of();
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
        load(since, true);
    }

    /** Merge the loaded broker headlines with the additional source again, e.g. for another instrument. */
    private void recombine() {
        if (closed || combined == null || connection.state() != ConnectionController.State.CONNECTED) return;
        if (activeTask != null) {
            recombinePending = true;
            return;
        }
        load(loadedSince, false);
    }

    /** What one load delivered: the broker headlines and, with an additional source, the merged list. */
    private record Loaded(List<NewsHeadline> broker, com.aresstack.aitrader.application.news.NewsSourceState brokerState,
                          com.aresstack.aitrader.application.news.CombinedNews.Result merged) {
    }

    private void load(Instant since, boolean reloadBroker) {
        com.aresstack.aitrader.domain.Instrument instrument = instrumentFilter;
        List<NewsHeadline> known = brokerHeadlines;
        com.aresstack.aitrader.application.news.NewsSourceState knownState = brokerState;
        Task<List<NewsHeadline>> task = new Task<>() {
            private Loaded result;

            @Override protected List<NewsHeadline> call() {
                List<NewsHeadline> broker = known;
                var state = knownState;
                if (reloadBroker) {
                    try {
                        broker = news.load(since);
                        state = com.aresstack.aitrader.application.news.NewsSourceState.ok(Instant.now());
                    } catch (RuntimeException failure) {
                        // Without an additional source the failure is reported as before.
                        if (combined == null) throw failure;
                        broker = List.of();
                        state = com.aresstack.aitrader.application.news.NewsSourceState.failed(
                                demo.ui.fx.InstrumentText.failure(failure));
                    }
                }
                com.aresstack.aitrader.application.news.CombinedNews.Result merged = null;
                if (combined != null) {
                    try {
                        merged = combined.combine(broker, state, instrument);
                    } catch (RuntimeException failure) {
                        // A defect in the additional module must not cost the broker headlines.
                        java.util.logging.Logger.getLogger(LiveNewsView.class.getName())
                                .log(java.util.logging.Level.WARNING, "Zusätzliche Nachrichtenquelle ausgefallen", failure);
                    }
                }
                result = new Loaded(broker, state, merged);
                return merged == null ? broker : merged.headlines();
            }

            @Override protected void succeeded() {
                if (activeTask != this || closed) return;
                activeTask = null;
                if (reloadBroker) {
                    loadedSince = since;
                    loaded = true;
                }
                brokerHeadlines = result.broker();
                brokerState = result.brokerState();
                brokerFailure = result.brokerState().ok() ? null : result.brokerState().message();
                combinedResult = result.merged();
                entries.clear();
                if (combinedResult != null) {
                    for (var entry : combinedResult.entries()) {
                        entries.put(entry.id(), entry);
                        for (var similar : entry.similar()) entries.putIfAbsent(similar.id(), similar);
                    }
                }
                headlines.setAll(getValue());
                applyFilter();
                if (recombinePending) {
                    recombinePending = false;
                    recombine();
                } else if (reloadBroker) {
                    reloadForServerPeriod(); // the period may have widened while this load was running
                }
            }

            @Override protected void failed() {
                if (activeTask != this || closed) return;
                activeTask = null;
                status.setText(demo.ui.fx.InstrumentText.failure(getException()));
            }
        };
        activeTask = task;
        Thread.ofVirtual().name("news-snapshot").start(task);
    }

    /**
     * Take over a news list of the additional source that was copied in the browser.
     *
     * @param company true for the list of the selected instrument, false for the general market list
     */
    public void pasteNews(boolean company) {
        if (combined == null) return;
        javafx.scene.input.Clipboard clipboard = javafx.scene.input.Clipboard.getSystemClipboard();
        pasteNews(company, clipboard.hasHtml() ? clipboard.getHtml() : null);
    }

    /** As {@link #pasteNews(boolean)} with the given clipboard HTML. */
    public void pasteNews(boolean company, String html) {
        if (combined == null) return;
        var symbol = combinedResult == null ? null : combinedResult.symbol();
        try {
            if (company && (symbol == null || !symbol.known())) {
                throw new IllegalArgumentException("Dem ausgewählten Instrument ist kein US-Symbol zugeordnet.");
            }
            var items = com.aresstack.aitrader.adapter.finviz.news.FinvizNewsTable.read(html,
                    company ? symbol.symbol() : null, company && symbol.certain(), Instant.now());
            combined.importListing(company ? symbol.symbol() : null, items);
            recombine();
        } catch (RuntimeException failure) {
            status.setText(failure.getMessage());
        }
    }

    /** Menu entries for the additional source: paste a copied list, open its page, assign the US symbol, show the comparison. */
    /** Name of the additional source that carried the entry; the common name when it cannot be told. */
    private String originLabel(com.aresstack.aitrader.domain.news.NewsEntry entry) {
        if (entry != null) {
            for (var evidence : entry.evidence()) {
                if (!evidence.provider().equals(com.aresstack.aitrader.application.news.NewsMerger.COMDIRECT)) {
                    return combined.labelOf(evidence.provider());
                }
            }
        }
        return combined.externalLabel();
    }

    public List<MenuItem> sourceOptions() {
        if (combined == null) return List.of();
        String label = combined.importLabel();
        var symbol = combinedResult == null ? null : combinedResult.symbol();
        MenuItem market = new MenuItem(label + "-Marktnachrichten aus der Zwischenablage einfügen");
        market.setOnAction(event -> pasteNews(false));
        MenuItem company = new MenuItem(symbol != null && symbol.known()
                ? label + "-Nachrichten zu " + symbol.symbol() + " aus der Zwischenablage einfügen"
                : label + "-Nachrichten zum Instrument einfügen (US-Symbol fehlt)");
        company.setDisable(symbol == null || !symbol.known());
        company.setOnAction(event -> pasteNews(true));
        MenuItem page = new MenuItem(label + "-Seite im Browser öffnen");
        page.setOnAction(event -> demo.ui.fx.research.news.MarketIntelUi.browse(symbol != null && symbol.known()
                ? com.aresstack.aitrader.adapter.finviz.news.FinvizNews.COMPANY_PAGE + symbol.symbol()
                : com.aresstack.aitrader.adapter.finviz.news.FinvizNews.MARKET_PAGE));
        MenuItem assign = new MenuItem("US-Symbol zuordnen …");
        assign.setDisable(instrumentFilter == null);
        assign.setOnAction(event -> {
            if (demo.ui.fx.research.news.MarketIntelUi.askSymbol(demo.ui.fx.export.ExportActions.window(this), instrumentFilter, symbol)) {
                recombine();
            }
        });
        MenuItem feeds = new MenuItem("Nachrichtenquellen …");
        feeds.setDisable(demo.ui.fx.research.news.MarketIntel.get().feeds() == null);
        feeds.setOnAction(event -> {
            if (demo.ui.fx.research.news.MarketIntelUi.askFeeds(demo.ui.fx.export.ExportActions.window(this))) {
                combined.readAgain();
                refresh();
            }
        });
        MenuItem contact = new MenuItem("SEC-Kontaktangabe …");
        contact.setOnAction(event -> demo.ui.fx.setup.access.Accesses.running().ifPresent(accesses -> {
            accesses.open(demo.ui.fx.export.ExportActions.window(this), demo.ui.fx.research.sources.SourceCatalog.SEC.id());
            combined.readAgain();
            refresh();
        }));
        MenuItem comparison = new MenuItem("Abgleich der Quellen anzeigen …");
        comparison.setDisable(combinedResult == null);
        comparison.setOnAction(event -> {
            javafx.scene.control.Alert alert = new javafx.scene.control.Alert(javafx.scene.control.Alert.AlertType.INFORMATION,
                    (statusText(selection) + comparisonDetails()).strip());
            alert.initOwner(demo.ui.fx.export.ExportActions.window(this));
            alert.setTitle("Abgleich der Nachrichtenquellen");
            alert.setHeaderText("comdirect und " + combined.externalLabel());
            alert.showAndWait();
        });
        return List.of(feeds, contact, market, company, page, assign, comparison);
    }

    private void cancelLoad() {
        if (activeTask != null) {
            activeTask.cancel(true);
            activeTask = null;
        }
    }

    /** While the window is open the additional sources are read again on their own. */
    private javafx.animation.Timeline feedTimer;

    private void startFeedTimer() {
        if (combined == null || feedTimer != null) return;
        feedTimer = new javafx.animation.Timeline(new javafx.animation.KeyFrame(javafx.util.Duration.minutes(10), event -> recombine()));
        feedTimer.setCycleCount(javafx.animation.Animation.INDEFINITE);
        feedTimer.play();
    }

    @Override public void close() {
        closed = true;
        if (feedTimer != null) feedTimer.stop();
        cancelLoad();
        connection.stateProperty().removeListener(sessionListener);
        if (translated != null) translated.close();
        reader.close();
    }
}
