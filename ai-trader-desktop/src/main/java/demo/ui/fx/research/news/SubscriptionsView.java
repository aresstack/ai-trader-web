package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.subscriptions.NewsSubscription;
import com.aresstack.aitrader.application.subscriptions.NewsSubscriptions;
import com.aresstack.aitrader.application.subscriptions.SubscriptionFeeds;
import com.aresstack.aitrader.domain.news.ExternalNewsItem;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.setup.report.Confidential;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.Toolbar;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * Everything that is read as a standing news order, in one place: what it reads, what it is for, who ordered it
 * (the user or an advisor) and when it last answered. Below the list stand the headlines the selected
 * subscription brought. A new one is ordered here, any one is cancelled here.
 */
public final class SubscriptionsView extends BorderPane implements AutoCloseable {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd.MM.yy HH:mm").withZone(ZoneId.systemDefault());
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yy").withZone(ZoneId.systemDefault());

    /** A country edition a search is asked for. */
    private record Edition(String label, String language, String country) {
    }

    private static final List<Edition> EDITIONS = List.of(new Edition("USA, englisch", "en", "US"),
            new Edition("Deutschland, deutsch", "de", "DE"), new Edition("Großbritannien, englisch", "en", "GB"));

    private final NewsSubscriptions subscriptions;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("Nachrichten-Abos");
    private final TableView<NewsSubscription> table = new TableView<>();
    private final TableView<ExternalNewsItem> headlines = new TableView<>();
    private final Button cancel = new Button("Abbestellen");
    private final Label status = new Label();
    private final Runnable changed = () -> Platform.runLater(this::render);
    private boolean closed;

    /** @param subscriptions null shows that no subscriptions are set up */
    public SubscriptionsView(NewsSubscriptions subscriptions) {
        this.subscriptions = subscriptions;
        setId("news-subscriptions");
        IconButton add = new IconButton(Icons.PLUS, "Abo anlegen: Feed-Adresse oder Suche");
        add.setId("subscription-add");
        add.setOnAction(event -> askNew());
        IconButton read = new IconButton(Icons.REFRESH, "Alle Abos jetzt lesen");
        read.setId("subscription-read");
        AdvisorMay.press(read).setOnAction(event -> readAll());
        cancel.setId("subscription-cancel");
        cancel.setFocusTraversable(false);
        cancel.setTooltip(new Tooltip("Das gewählte Abo beenden; seine gesammelten Meldungen werden verworfen"));
        cancel.setOnAction(event -> askCancel());
        add.setDisable(subscriptions == null);
        read.setDisable(subscriptions == null);
        Toolbar bar = new Toolbar(add, read).spacer();
        bar.getChildren().add(cancel);
        setTop(bar);
        configure();
        SplitPane split = new SplitPane(table, headlines);
        split.setOrientation(Orientation.VERTICAL);
        split.setDividerPositions(0.45);
        setCenter(split);
        status.getStyleClass().add("panel-status");
        status.setMaxWidth(Double.MAX_VALUE);
        status.setId("subscription-status");
        setBottom(status);
        table.getSelectionModel().selectedItemProperty().addListener((property, old, next) -> showSelected());
        if (subscriptions != null) subscriptions.onChange(changed);
        render();
    }

    public ObservableValue<String> titleProperty() {
        return title.getReadOnlyProperty();
    }

    private void configure() {
        table.setId("subscription-table");
        table.setPlaceholder(new Label(subscriptions == null ? "Nachrichten-Abos sind nicht eingerichtet." : "Es läuft kein Abo."));
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        TableColumn<NewsSubscription, String> name = column("Name", 150, NewsSubscription::label);
        table.getColumns().add(name);
        table.getColumns().add(column("Art", 60, subscription -> subscription.kind().label()));
        table.getColumns().add(column("Von", 110, NewsSubscription::createdBy));
        table.getColumns().add(column("Seit", 70, subscription -> DAY.format(subscription.createdAt())));
        table.getColumns().add(column("Gelesen", 100, subscription -> {
            NewsSubscriptions.State state = subscriptions.state(subscription.id());
            return state.failure().isEmpty() ? time(state.lastRead()) : "gescheitert";
        }));
        table.getColumns().add(column("Meldungen", 80, subscription -> String.valueOf(subscriptions.state(subscription.id()).items())));
        TableColumn<NewsSubscription, String> purpose = column("Wofür", 220, NewsSubscription::purpose);
        // What the user wants to read about, and why: an advisor gives the user's own securities as the reason.
        Confidential.mark(name);
        Confidential.mark(purpose);
        table.getColumns().add(purpose);
        table.setRowFactory(view -> new TableRow<>() {
            @Override protected void updateItem(NewsSubscription subscription, boolean empty) {
                super.updateItem(subscription, empty);
                setTooltip(empty || subscription == null ? null : new Tooltip(describe(subscription)));
            }
        });
        headlines.setId("subscription-headlines");
        headlines.setPlaceholder(new Label(""));
        headlines.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        headlines.getColumns().add(column("Zeit", 100, item -> time(item.publishedAt())));
        headlines.getColumns().add(column("Verlag", 140, ExternalNewsItem::publisher));
        headlines.getColumns().add(column("Überschrift", 420, ExternalNewsItem::title));
        headlines.setRowFactory(view -> {
            TableRow<ExternalNewsItem> row = new TableRow<>() {
                @Override protected void updateItem(ExternalNewsItem item, boolean empty) {
                    super.updateItem(item, empty);
                    setTooltip(empty || item == null ? null : new Tooltip((item.summary().isEmpty() ? "" : item.summary() + "\n")
                            + item.url() + "\nDoppelklick öffnet den Artikel im Browser"));
                }
            };
            row.setOnMouseClicked(event -> {
                if (event.getClickCount() == 2 && row.getItem() != null) MarketIntelUi.browse(row.getItem().url());
            });
            return row;
        });
    }

    private static <T> TableColumn<T, String> column(String name, double width, Function<T, String> value) {
        TableColumn<T, String> column = new TableColumn<>(name);
        column.setPrefWidth(width);
        column.setCellValueFactory(cell -> new javafx.beans.property.ReadOnlyStringWrapper(value.apply(cell.getValue())));
        return column;
    }

    private static String time(Instant value) {
        return value == null ? "" : TIME.format(value);
    }

    /** What the row's tooltip tells: the address read, the conditions of a search service, the last failure. */
    private String describe(NewsSubscription subscription) {
        StringBuilder text = new StringBuilder(subscription.address());
        if (!subscription.purpose().isEmpty()) text.insert(0, "Wofür: " + wrapped(subscription.purpose()) + "\n");
        if (!subscription.query().isEmpty()) text.insert(0, "Suche „" + subscription.query() + "“\n");
        for (SubscriptionFeeds.Engine engine : subscriptions.feeds().engines()) {
            if (engine.id().equals(subscription.engine())) text.append('\n').append(engine.label()).append(": ").append(wrapped(engine.terms()));
        }
        String failure = subscriptions.state(subscription.id()).failure();
        if (!failure.isEmpty()) text.append("\nLetzter Abruf gescheitert: ").append(failure);
        return text.toString();
    }

    private static String wrapped(String text) {
        return text.replaceAll("(.{60,90}?)\\s", "$1\n");
    }

    private void render() {
        if (closed || subscriptions == null) {
            cancel.setDisable(true);
            return;
        }
        NewsSubscription selected = table.getSelectionModel().getSelectedItem();
        List<NewsSubscription> all = subscriptions.list();
        table.getItems().setAll(all);
        table.refresh();
        if (selected != null) {
            for (NewsSubscription subscription : all) {
                if (subscription.id().equals(selected.id())) table.getSelectionModel().select(subscription);
            }
        }
        if (table.getSelectionModel().getSelectedItem() == null && !all.isEmpty()) table.getSelectionModel().selectFirst();
        title.set(all.isEmpty() ? "Nachrichten-Abos" : "Nachrichten-Abos · " + all.size());
        showSelected();
    }

    private void showSelected() {
        NewsSubscription selected = table.getSelectionModel().getSelectedItem();
        cancel.setDisable(selected == null);
        if (selected == null || subscriptions == null) {
            headlines.getItems().clear();
            status.setText("");
            return;
        }
        headlines.getItems().setAll(subscriptions.items(selected.id()));
        String failure = subscriptions.state(selected.id()).failure();
        status.setText(failure.isEmpty() ? "" : selected.label() + ": " + failure);
    }

    /** Read every subscription now, in the background; the list follows when the answers are in. */
    public void readAll() {
        if (subscriptions == null) return;
        status.setText("Abos werden gelesen …");
        Thread.ofVirtual().name("subscriptions-read").start(() -> {
            for (NewsSubscription subscription : subscriptions.list()) {
                try {
                    subscriptions.readNow(subscription.id());
                } catch (RuntimeException failure) {
                    // The failure stands in the list's state and is shown with the row.
                }
            }
            Platform.runLater(this::render);
        });
    }

    /** Cancel a subscription as the user. */
    public void unsubscribe(String id) {
        if (subscriptions != null) subscriptions.unsubscribe(id, NewsSubscription.USER);
    }

    private void askCancel() {
        NewsSubscription selected = table.getSelectionModel().getSelectedItem();
        if (selected == null) return;
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION, "„" + selected.label() + "“ abbestellen? Die gesammelten Meldungen werden verworfen.",
                ButtonType.OK, ButtonType.CANCEL);
        alert.initOwner(getScene() == null ? null : getScene().getWindow());
        alert.setHeaderText(null);
        alert.setTitle("Abo abbestellen");
        if (alert.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK) unsubscribe(selected.id());
    }

    private void askNew() {
        ComboBox<NewsSubscription.Kind> kind = new CompactComboBox<>(NewsSubscription.Kind::label);
        kind.getItems().setAll(NewsSubscription.Kind.values());
        kind.setValue(NewsSubscription.Kind.FEED);
        kind.setId("subscription-kind");
        ComboBox<SubscriptionFeeds.Suggestion> proposal = new CompactComboBox<>(value -> value.label() + " · " + value.topic());
        proposal.getItems().setAll(subscriptions.feeds().suggestions());
        proposal.setPromptText("Vorschlag");
        proposal.setId("subscription-proposal");
        ComboBox<SubscriptionFeeds.Engine> engine = new CompactComboBox<>(SubscriptionFeeds.Engine::label);
        engine.getItems().setAll(subscriptions.feeds().engines());
        engine.setValue(engine.getItems().get(0));
        engine.setId("subscription-engine");
        Tooltip terms = new Tooltip();
        engine.setTooltip(terms);
        Runnable showTerms = () -> terms.setText(engine.getValue() == null ? "" : wrapped(engine.getValue().terms()));
        engine.valueProperty().addListener((property, old, next) -> showTerms.run());
        showTerms.run();
        ComboBox<Edition> edition = new CompactComboBox<>(Edition::label);
        edition.getItems().setAll(EDITIONS);
        edition.setValue(EDITIONS.get(0));
        TextField what = new TextField();
        what.setId("subscription-what");
        what.setPrefColumnCount(34);
        TextField name = new TextField();
        name.setId("subscription-name");
        TextField purpose = new TextField();
        purpose.setId("subscription-purpose");
        proposal.valueProperty().addListener((property, old, next) -> {
            if (next == null) return;
            what.setText(next.address());
            name.setText(next.label());
            proposal.setTooltip(new Tooltip(wrapped(next.terms())));
        });
        Label whatLabel = new Label();
        GridPane grid = new GridPane();
        grid.setHgap(8);
        grid.setVgap(6);
        grid.setPadding(new Insets(10));
        grid.addRow(0, new Label("Art"), kind, proposal);
        grid.addRow(1, whatLabel, what);
        GridPane.setColumnSpan(what, 2);
        Label engineLabel = new Label("Suchdienst");
        grid.addRow(2, engineLabel, engine, edition);
        grid.addRow(3, new Label("Name"), name);
        GridPane.setColumnSpan(name, 2);
        grid.addRow(4, new Label("Wofür"), purpose);
        GridPane.setColumnSpan(purpose, 2);
        Runnable kindChanged = () -> {
            boolean search = kind.getValue() == NewsSubscription.Kind.SEARCH;
            whatLabel.setText(search ? "Suchwörter" : "Adresse");
            what.setPromptText(search ? "z. B. US tariffs semiconductors" : "https://…");
            for (javafx.scene.Node node : List.of(engineLabel, engine, edition)) {
                node.setVisible(search);
                node.setManaged(search);
            }
            proposal.setVisible(!search);
        };
        kind.valueProperty().addListener((property, old, next) -> kindChanged.run());
        kindChanged.run();
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.initOwner(getScene() == null ? null : getScene().getWindow());
        dialog.setTitle("Abo anlegen");
        dialog.setHeaderText(null);
        dialog.getDialogPane().setContent(grid);
        dialog.getDialogPane().getButtonTypes().setAll(ButtonType.OK, ButtonType.CANCEL);
        Optional<ButtonType> answer = dialog.showAndWait();
        if (answer.isEmpty() || answer.get() != ButtonType.OK) return;
        boolean search = kind.getValue() == NewsSubscription.Kind.SEARCH;
        subscribe(search, what.getText(), engine.getValue().id(), edition.getValue().language(), edition.getValue().country(),
                name.getText(), purpose.getText());
    }

    /** Order as the user; the address is read once in the background, a refusal is shown and nothing is stored. */
    public void subscribe(boolean search, String what, String engine, String language, String country, String name, String purpose) {
        if (subscriptions == null) return;
        status.setText("Die Adresse wird gelesen …");
        Thread.ofVirtual().name("subscription-add").start(() -> {
            String refused = "";
            try {
                if (search) subscriptions.subscribeSearch(engine, what, language, country, name, purpose, NewsSubscription.USER);
                else subscriptions.subscribeFeed(what, name, purpose, NewsSubscription.USER);
            } catch (IllegalArgumentException | IllegalStateException failure) {
                refused = failure.getMessage() == null ? "nicht lesbar" : failure.getMessage();
            }
            String message = refused;
            Platform.runLater(() -> {
                if (closed) return;
                render();
                status.setText(message.isEmpty() ? "" : "Nicht abonniert: " + message);
            });
        });
    }

    @Override public void close() {
        closed = true;
        if (subscriptions != null) subscriptions.removeListener(changed);
    }
}
