package demo.ui.fx.design;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import demo.ui.fx.Theme;
import demo.ui.fx.chart.CandleChart;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.toolwindow.ToolPlacement;
import demo.ui.fx.toolwindow.ToolWindow;
import demo.ui.fx.toolwindow.ToolWindowLayout;
import demo.ui.fx.toolwindow.ToolWindowModel;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Visual design preview of the IntelliJ-style tool-window layout with synthetic data.
 *
 * <p>Nothing here talks to a broker. Run with {@code --theme=dark|light}; pass
 * {@code --snapshot=<file.png>} to render once and exit.
 */
public final class DesignPreviewApp extends Application {
    private static final Random RANDOM = new Random(42);

    @Override public void start(Stage stage) {
        Theme theme = switch (getParameters().getNamed().getOrDefault("theme", "metal")) {
            case "light" -> Theme.LIGHT;
            case "dark" -> Theme.DARK;
            default -> Theme.METAL;
        };
        Parent root = build(theme);
        Scene scene = new Scene(root, 1500, 900);
        theme.apply(scene);
        stage.setTitle("AiTrader – Design-Vorschau (synthetische Daten)");
        stage.setScene(scene);
        stage.show();
        String snapshot = getParameters().getNamed().get("snapshot");
        if (snapshot != null) {
            Platform.runLater(() -> {
                root.applyCss();
                root.layout();
                write(root.snapshot(null, null), new File(snapshot));
                Platform.exit();
            });
        }
    }

    /** Build the full preview window content for the given theme. */
    public static Parent build(Theme theme) {
        ToolWindowModel model = new ToolWindowModel();
        model.register(new ToolWindow("watchlist", "Watchlist", Icons.STAR, ToolPlacement.LEFT_TOP, DesignPreviewApp::watchlist));
        model.register(new ToolWindow("search", "Suche", Icons.SEARCH, ToolPlacement.LEFT_TOP, DesignPreviewApp::search));
        model.register(new ToolWindow("sectors", "Branchen", Icons.SECTOR, ToolPlacement.LEFT_TOP, () -> placeholder("Branchen folgen mit einer bestätigten Datenquelle.")));
        model.register(new ToolWindow("portfolio", "Depot", Icons.BRIEFCASE, ToolPlacement.LEFT_BOTTOM, DesignPreviewApp::portfolio));
        model.register(new ToolWindow("history", "Verlauf", Icons.CLOCK, ToolPlacement.LEFT_BOTTOM, DesignPreviewApp::history));
        model.register(new ToolWindow("assistant", "KI-Assistent", Icons.CHAT, ToolPlacement.RIGHT_TOP, DesignPreviewApp::assistant));
        model.register(new ToolWindow("order", "Order", Icons.TICKET, ToolPlacement.RIGHT_TOP, DesignPreviewApp::order));
        model.register(new ToolWindow("news", "Nachrichten", Icons.NEWS, ToolPlacement.RIGHT_BOTTOM, DesignPreviewApp::news));
        model.register(new ToolWindow("orders", "Orderbuch", Icons.LIST, ToolPlacement.RIGHT_BOTTOM, () -> placeholder("Eigene Orders: Antwortschema noch nicht bestätigt.")));
        model.register(new ToolWindow("alerts", "Alarme", Icons.BELL, ToolPlacement.RIGHT_BOTTOM, () -> placeholder("Kursalarme folgen.")));
        model.show("watchlist");
        model.show("portfolio");
        model.show("assistant");
        model.show("news");
        model.setWidth(ToolPlacement.Side.LEFT, 270);
        model.setWidth(ToolPlacement.Side.RIGHT, 320);
        ToolWindowLayout layout = new ToolWindowLayout(model, center(theme));
        BorderPane root = new BorderPane(layout);
        root.setTop(titleBar());
        root.setBottom(statusBar());
        return root;
    }

    // ── Chrome ─────────────────────────────────────────────────

    private static Node titleBar() {
        Button menu = iconButton(Icons.MENU, 16);
        Label title = new Label("AiTrader");
        title.getStyleClass().add("app-title");
        TextField query = new TextField();
        query.setPromptText("Instrument suchen …");
        query.setPrefColumnCount(26);
        HBox search = new HBox(Icons.of(Icons.SEARCH, 14), query);
        search.getStyleClass().add("global-search");
        search.setAlignment(Pos.CENTER_LEFT);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button settings = iconButton(Icons.GEAR, 16);
        Button minimize = windowButton(Icons.MINIMIZE);
        Button maximize = windowButton(Icons.EXPAND);
        Button close = windowButton(Icons.CLOSE);
        close.getStyleClass().add("win-close");
        HBox bar = new HBox(menu, title, search, spacer, settings, minimize, maximize, close);
        bar.getStyleClass().add("title-bar");
        bar.setAlignment(Pos.CENTER_LEFT);
        return bar;
    }

    private static Node statusBar() {
        Label depot = new Label("Depot 1234 · Positionswert 24.180,00 EUR · Verfügbar 3.217,91 EUR");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Region dot = new Region();
        dot.getStyleClass().add("status-dot");
        Label connected = new Label("comdirect verbunden · realtime");
        HBox bar = new HBox(depot, spacer, dot, connected);
        bar.getStyleClass().add("status-bar");
        bar.setAlignment(Pos.CENTER_LEFT);
        HBox.setMargin(dot, new Insets(0, 6, 0, 0));
        return bar;
    }

    // ── Centre ─────────────────────────────────────────────────

    private static Node center(Theme theme) {
        HBox tabs = new HBox(tab("GERMANY DAX(TR)", true), tab("SAP SE", false), tab("Siemens", false), tab("+", false));
        tabs.getStyleClass().add("center-tabs");
        Label name = new Label("GERMANY DAX(TR)");
        name.getStyleClass().add("title-large");
        Label venue = new Label("IX · XXP · Index · 5 Minuten");
        venue.getStyleClass().add("muted");
        Label price = new Label("25.175,51");
        price.getStyleClass().add("value-large");
        Label change = new Label("+353,20 (+1,42 %)");
        change.getStyleClass().addAll("heading", "price-up");
        HBox priceRow = new HBox(12, price, change);
        priceRow.setAlignment(Pos.BASELINE_LEFT);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox headerRow = new HBox(24, new VBox(2, name, venue), spacer, priceRow);
        headerRow.setAlignment(Pos.CENTER_LEFT);
        headerRow.getStyleClass().add("chart-header");
        javafx.scene.layout.FlowPane pills = new javafx.scene.layout.FlowPane(2, 4);
        pills.getStyleClass().add("pill-row");
        pills.setMinWidth(0);
        ToggleGroup ranges = new ToggleGroup();
        for (String label : List.of("1T", "5T", "1M", "3M", "1J", "5J")) pills.getChildren().add(pill(label, ranges, label.equals("5T")));
        pills.getChildren().add(gap(12));
        ToggleGroup periods = new ToggleGroup();
        for (String label : List.of("1m", "5m", "15m", "1h", "1d")) pills.getChildren().add(pill(label, periods, label.equals("5m")));
        pills.getChildren().add(gap(12));
        ToggleGroup styles = new ToggleGroup();
        for (String label : List.of("Kerzen", "Linie", "Fläche")) pills.getChildren().add(pill(label, styles, label.equals("Kerzen")));
        pills.getChildren().add(gap(12));
        pills.getChildren().addAll(pill("Volumen", null, true), pill("SMA 50", null, false), pill("SMA 200", null, false));
        pills.setAlignment(Pos.CENTER_LEFT);
        headerRow.setMinWidth(0);
        name.setMinWidth(0);
        CandleChart chart = new CandleChart();
        chart.setDark(theme.dark());
        chart.setPeriod(AggregationPeriod.FIVE_MINUTES);
        chart.setCaption("");
        chart.setCandles(syntheticCandles());
        VBox.setVgrow(chart, Priority.ALWAYS);
        Label footer = new Label("144 Kerzen · 5 Tage · 5 Minuten · laufende Aktualisierung · zuletzt 17:50:12");
        footer.getStyleClass().addAll("caption", "chart-footer");
        VBox center = new VBox(tabs, headerRow, pills, chart, footer);
        center.getStyleClass().add("center-area");
        center.setMinWidth(0);
        tabs.setMinWidth(0);
        return center;
    }

    private static Node tab(String text, boolean active) {
        Label tab = new Label(text);
        tab.getStyleClass().add("center-tab");
        if (active) tab.getStyleClass().add("active");
        return tab;
    }

    private static ToggleButton pill(String text, ToggleGroup group, boolean selected) {
        ToggleButton pill = new ToggleButton(text);
        pill.getStyleClass().add("pill");
        pill.setFocusTraversable(false);
        if (group != null) pill.setToggleGroup(group);
        pill.setSelected(selected);
        return pill;
    }

    private static Region gap(double width) {
        Region gap = new Region();
        gap.setMinWidth(width);
        return gap;
    }

    // ── Tool windows ───────────────────────────────────────────

    private record Row(String name, String venue, String last, String change) { }

    private static Node watchlist() {
        TableView<Row> table = new TableView<>();
        table.getColumns().add(column("Instrument", Row::name, 0.5));
        table.getColumns().add(column("Letzter", Row::last, 0.27));
        TableColumn<Row, String> change = column("%", Row::change, 0.2);
        change.setCellFactory(ignored -> new TableCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty ? null : item);
                getStyleClass().removeAll("price-up", "price-down");
                if (!empty && item != null) getStyleClass().add(item.startsWith("-") ? "price-down" : "price-up");
                setStyle("-fx-alignment: CENTER_RIGHT;");
            }
        });
        table.getColumns().add(change);
        table.getItems().addAll(
                new Row("GERMANY DAX(TR)", "IX", "25.175,51", "+1,42"),
                new Row("SAP SE", "ETR", "184,50", "+1,24"),
                new Row("Siemens AG", "ETR", "171,20", "-0,72"),
                new Row("Allianz SE", "ETR", "289,40", "+0,36"),
                new Row("BASF SE", "ETR", "44,18", "-1,42"),
                new Row("Deutsche Telekom", "ETR", "29,74", "+0,21"));
        table.getSelectionModel().select(0);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        Label list = new Label("Meine Watchlist");
        list.getStyleClass().add("heading");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox head = new HBox(8, list, spacer, iconButton(Icons.MORE, 14));
        head.setAlignment(Pos.CENTER_LEFT);
        head.setPadding(new Insets(8, 8, 4, 12));
        BorderPane pane = new BorderPane(table);
        pane.setTop(head);
        return pane;
    }

    private static Node search() {
        TextField query = new TextField("dax");
        HBox field = new HBox(Icons.of(Icons.SEARCH, 14), query);
        field.getStyleClass().add("global-search");
        field.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(query, Priority.ALWAYS);
        ListView<String> hits = new ListView<>();
        hits.getItems().addAll("GERMANY DAX(TR) · Index · IX", "iShares Core DAX · Fonds · ETR",
                "DAX Future Dez 26 · Future · EUX", "Xtrackers DAX · Fonds · ETR");
        BorderPane pane = new BorderPane(hits);
        pane.setTop(field);
        BorderPane.setMargin(field, new Insets(8, 10, 6, 10));
        return pane;
    }

    private static Node portfolio() {
        GridPane grid = new GridPane();
        grid.getStyleClass().add("kv-grid");
        kv(grid, 0, "Konto", "1234…789");
        kv(grid, 1, "Positionswert", "24.180,00 EUR");
        kv(grid, 2, "Verfügbar", "3.217,91 EUR");
        kv(grid, 3, "Tagesergebnis", "+312,40 EUR");
        Label positions = new Label("POSITIONEN");
        positions.getStyleClass().add("section-title");
        ListView<String> list = new ListView<>();
        list.getItems().addAll("SAP SE · 40 Stk · 7.380,00", "Allianz SE · 25 Stk · 7.235,00", "Siemens AG · 30 Stk · 5.136,00");
        list.setPrefHeight(100);
        return new VBox(grid, positions, list);
    }

    private static Node history() {
        ListView<String> list = new ListView<>();
        list.getItems().addAll("SAP SE · 17:42", "GERMANY DAX(TR) · 17:38", "Siemens AG · 16:55", "BASF SE · 15:10");
        return list;
    }

    private static Node assistant() {
        VBox messages = new VBox(8,
                bubble("Warum ist der DAX heute gestiegen?", true),
                bubble("Der Index liegt 1,42 % über dem Vortag. Die Branchen Industrie und Finanzen führen; "
                        + "unternehmensspezifische Meldungen zu SAP gibt es keine. Ich habe den Anstieg im Chart markiert.", false),
                bubble("Vergleiche mit dem EURO STOXX 50.", true));
        messages.setPadding(new Insets(10));
        VBox.setVgrow(messages, Priority.ALWAYS);
        TextField input = new TextField();
        input.setPromptText("Nachricht an den Assistenten …");
        HBox.setHgrow(input, Priority.ALWAYS);
        HBox composer = new HBox(input, iconButton(Icons.MIC, 14), iconButton(Icons.SEND, 14));
        composer.getStyleClass().add("chat-composer");
        composer.setAlignment(Pos.CENTER_LEFT);
        Label model = new Label("Ollama · qwen3:8b · lokal");
        model.getStyleClass().add("caption");
        VBox bottom = new VBox(6, composer, model);
        bottom.setPadding(new Insets(6, 10, 10, 10));
        BorderPane pane = new BorderPane(messages);
        pane.setBottom(bottom);
        return pane;
    }

    private static Node bubble(String text, boolean user) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.setMaxWidth(260);
        HBox box = new HBox(label);
        box.getStyleClass().add("chat-bubble");
        if (user) box.getStyleClass().add("user");
        box.setMaxWidth(Region.USE_PREF_SIZE);
        HBox line = new HBox(box);
        line.setAlignment(user ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
        return line;
    }

    private static Node order() {
        GridPane grid = new GridPane();
        grid.getStyleClass().add("kv-grid");
        kv(grid, 0, "Instrument", "GERMANY DAX(TR) · IX");
        kv(grid, 1, "Geld / Brief", "25.170,00 / 25.181,00");
        ToggleButton buy = new ToggleButton("Kauf");
        buy.getStyleClass().add("buy");
        buy.setSelected(true);
        ToggleButton sell = new ToggleButton("Verkauf");
        sell.getStyleClass().add("sell");
        HBox side = new HBox(4, buy, sell);
        TextField quantity = new TextField("10");
        TextField limit = new TextField("25.150,00");
        GridPane fields = new GridPane();
        fields.getStyleClass().add("kv-grid");
        fields.add(new Label("Menge"), 0, 0);
        fields.add(quantity, 1, 0);
        fields.add(new Label("Limit"), 0, 1);
        fields.add(limit, 1, 1);
        Label value = new Label("Kurswert ca. 251.500,00 EUR · ohne Kosten");
        value.getStyleClass().add("caption");
        Button check = new Button("Prüfen");
        check.getStyleClass().add("primary");
        HBox actions = new HBox(6, check, new Button("Kosten"), new Button("Senden"));
        VBox pane = new VBox(8, grid, side, fields, value, actions);
        pane.setPadding(new Insets(4, 12, 12, 12));
        return pane;
    }

    private static Node news() {
        ListView<String> list = new ListView<>();
        list.getItems().addAll("17:50  ROUNDUP/Aktien Frankfurt Schluss: Dax weiter erholt",
                "17:38  Aktien Frankfurt Schluss: Dax weiter auf Erholungskurs",
                "16:02  Europas Börsen legen zu – Zinshoffnungen stützen",
                "15:15  dpa-AFX Überblick: UNTERNEHMEN", "14:35  SAP legt Quartalszahlen vor");
        Label filter = new Label("139 von 2646 · GERMANY DAX(TR)");
        filter.getStyleClass().add("caption");
        BorderPane pane = new BorderPane(list);
        pane.setBottom(filter);
        BorderPane.setMargin(filter, new Insets(4, 10, 6, 10));
        return pane;
    }

    private static Node placeholder(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("placeholder");
        label.setPadding(new Insets(16));
        return new StackPane(label);
    }

    // ── Helpers ────────────────────────────────────────────────

    private static void kv(GridPane grid, int row, String key, String value) {
        Label k = new Label(key);
        k.getStyleClass().add("kv-key");
        Label v = new Label(value);
        v.getStyleClass().add("kv-value");
        grid.add(k, 0, row);
        grid.add(v, 1, row);
    }

    private static <T> TableColumn<T, String> column(String title, java.util.function.Function<T, String> value, double share) {
        TableColumn<T, String> column = new TableColumn<>(title);
        column.setCellValueFactory(cell -> new ReadOnlyStringWrapper(value.apply(cell.getValue())));
        column.setMaxWidth(1f * Integer.MAX_VALUE * share);
        return column;
    }

    private static Button iconButton(String path, double size) {
        Button button = new Button();
        button.setGraphic(Icons.of(path, size));
        button.getStyleClass().add("icon-button");
        button.setFocusTraversable(false);
        return button;
    }

    private static Button windowButton(String path) {
        Button button = iconButton(path, 12);
        button.getStyleClass().add("win-btn");
        return button;
    }

    private static List<Candle> syntheticCandles() {
        List<Candle> candles = new ArrayList<>();
        ZonedDateTime start = ZonedDateTime.of(2026, 12, 15, 9, 0, 0, 0, ZoneId.systemDefault());
        double price = 24_820;
        for (int day = 0; day < 3; day++) {
            for (int i = 0; i < 102; i++) {
                double open = price;
                double close = open + RANDOM.nextGaussian() * 14 + 1.2;
                double high = Math.max(open, close) + RANDOM.nextDouble() * 9;
                double low = Math.min(open, close) - RANDOM.nextDouble() * 9;
                candles.add(new Candle(start.plusDays(day).plusMinutes(5L * i).toInstant(), decimal(open), decimal(high),
                        decimal(low), decimal(close), decimal(200_000 + RANDOM.nextInt(1_800_000))));
                price = close;
            }
        }
        return candles;
    }

    private static BigDecimal decimal(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
    }

    private static void write(WritableImage image, File file) {
        try {
            int width = (int) image.getWidth();
            int height = (int) image.getHeight();
            BufferedImage buffered = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) buffered.setRGB(x, y, image.getPixelReader().getArgb(x, y));
            }
            file.getAbsoluteFile().getParentFile().mkdirs();
            ImageIO.write(buffered, "png", file);
        } catch (java.io.IOException failure) {
            throw new IllegalStateException("Snapshot konnte nicht geschrieben werden.", failure);
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}
