package demo.ui.fx;

import com.aresstack.aitrader.application.LiveNews;
import com.aresstack.aitrader.application.ReadNewsArticle;
import javafx.geometry.Orientation;
import com.aresstack.aitrader.domain.NewsHeadline;
import demo.ui.fx.connection.ConnectionController;
import javafx.beans.value.ChangeListener;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.transformation.FilteredList;
import javafx.collections.transformation.SortedList;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.scene.control.*;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import java.time.LocalDate;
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
    private final FilteredList<NewsHeadline> filtered = new FilteredList<>(headlines);
    private final SortedList<NewsHeadline> sorted = new SortedList<>(filtered);
    private final TableView<NewsHeadline> table = new TableView<>(sorted);
    private final ComboBox<String> range = new demo.ui.fx.ui.CompactComboBox<>();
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
        range.getItems().setAll("Heute", "Alle");
        range.getSelectionModel().select("Alle");
        range.valueProperty().addListener((o, old, next) -> applyFilter());
        search.textProperty().addListener((o, old, next) -> applyFilter());
        filterToggle.setVisible(false);
        filterToggle.setManaged(false);
        filterToggle.selectedProperty().addListener((o, old, next) -> {
            if (onlySelectedInstrument == next) return;
            setOnlySelectedInstrument(next);
            onOnlySelectedChanged.accept(next);
        });
        demo.ui.fx.ui.Toolbar filters = new demo.ui.fx.ui.Toolbar(range, search, filterToggle).grow(search);
        status.getStyleClass().add("panel-status");
        setTop(filters);
    }

    private void applyFilter() {
        String query = search.getText().strip().toLowerCase(Locale.ROOT);
        LocalDate today = LocalDate.now();
        boolean restrict = onlySelectedInstrument && instrumentFilter != null;
        filtered.setPredicate(item -> (!"Heute".equals(range.getValue())
                || item.time().atZone(ZoneId.systemDefault()).toLocalDate().equals(today))
                && (!restrict || item.mentions(instrumentFilter.id()))
                && (item.headline().toLowerCase(Locale.ROOT).contains(query)
                || item.source().toLowerCase(Locale.ROOT).contains(query)));
        if (activeTask == null && connection.state() == ConnectionController.State.CONNECTED) {
            boolean untagged = restrict && !headlines.isEmpty()
                    && headlines.stream().allMatch(h -> h.instrumentIds().isEmpty());
            status.setText(untagged ? "Keine Instrumentzuordnung vom Anbieter"
                    : filtered.size() + " von " + headlines.size()
                    + (restrict ? " · " + instrumentFilter.name() : ""));
        }
    }

    private void sessionChanged(ConnectionController.State state) {
        if (closed) return;
        if (state == ConnectionController.State.CONNECTED) {
            refresh();
        } else {
            cancelLoad();
            headlines.clear();
            reader.clear();
            status.setText(state == ConnectionController.State.CONNECTING ? "Anmeldung …" : "Nicht verbunden");
        }
    }

    public void refresh() {
        if (closed || activeTask != null || connection.state() != ConnectionController.State.CONNECTED) return;
        status.setText("");
        Task<List<NewsHeadline>> task = new Task<>() {
            @Override protected List<NewsHeadline> call() { return news.load(); }
        };
        activeTask = task;
        task.setOnSucceeded(event -> {
            if (activeTask != task || closed) return;
            activeTask = null;
            NewsHeadline previous = table.getSelectionModel().getSelectedItem();
            headlines.setAll(task.getValue());
            if (previous != null) {
                headlines.stream().filter(item -> item.id().equals(previous.id())).findFirst()
                        .ifPresent(item -> table.getSelectionModel().select(item));
            }
            applyFilter();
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
