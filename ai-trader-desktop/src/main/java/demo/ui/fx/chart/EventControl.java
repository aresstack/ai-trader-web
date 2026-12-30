package demo.ui.fx.chart;

import com.aresstack.aitrader.application.chart.ChartEvents;
import com.aresstack.aitrader.application.chart.ChartEvents.Kind;
import com.aresstack.aitrader.application.chart.ChartEvents.Query;
import com.aresstack.aitrader.application.chart.ChartEvents.Shown;
import com.aresstack.aitrader.application.chart.EventPlaces;
import com.aresstack.aitrader.application.chart.VenueHours;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.ui.IconButton;
import javafx.animation.Animation;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.CustomMenuItem;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.util.Duration;

import java.math.BigDecimal;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import java.util.prefs.Preferences;
import java.util.stream.Collectors;

/**
 * What happened to the charted security, from the button that says which kinds of events are shown to the marks at the
 * time axis and what a click on one does. The chart view only tells which candles are on screen. Which kinds are shown
 * holds for every chart and is remembered.
 */
public final class EventControl implements AutoCloseable {
    /** Marks standing on a line. */
    public static final String ICON = "M3 19 H21 M8 19 V13 M8 13 A3 3 0 1 0 8 7 A3 3 0 1 0 8 13 M16.5 19 V11 M16.5 11 A3 3 0 1 0 16.5 5 A3 3 0 1 0 16.5 11";
    private static final Preferences PREFERENCES = Preferences.userNodeForPackage(EventControl.class);
    private static final String HIDDEN_KEY = "chart.hiddenEvents";
    /** Every chart follows when the user shows or hides a kind in one of them. */
    private static final List<EventControl> OPEN = new java.util.concurrent.CopyOnWriteArrayList<>();
    /** The letter in its ring, as in the chart. */
    private static final String SIGN = "-fx-min-width: 16; -fx-min-height: 16; -fx-max-height: 16; -fx-alignment: center; -fx-font-size: 9px; -fx-font-weight: bold;"
            + " -fx-padding: 0; -fx-border-color: -fx-text-background-color; -fx-border-radius: 8;";
    /** So much of a title fits into a menu. */
    private static final int MENU_TEXT = 70;
    /** The sources answer from memory, so one thread is enough for all charts; the interface never waits for it. */
    private static final ExecutorService ASKING = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "chart-events");
        thread.setDaemon(true);
        return thread;
    });

    private final CandleChart chart;
    private final ZoneId zone;
    private final IconButton button = new IconButton(ICON, "Ereignisse an der Zeitachse");
    private final ContextMenu menu = new ContextMenu();
    /** While the program reads its calendars there is something new every moment; that is one new picture now and then. */
    private final PauseTransition gathering = new PauseTransition(Duration.millis(250));
    private ChartEvents events;
    private Subscription news = () -> { };
    private Query query;
    private BiConsumer<ChartEvents.Event, String> onAskAdvisor;
    private long asked;
    private boolean closed;

    /** @param zone the zone whose date a daily candle carries */
    public EventControl(CandleChart chart, ZoneId zone) {
        this.chart = chart;
        this.zone = zone;
        button.setId("chart-events");
        AdvisorMay.open(button, () -> {
            fill();
            return menu.getItems();
        }).setOnAction(event -> {
            if (menu.isShowing()) {
                menu.hide();
                return;
            }
            fill();
            menu.show(button, javafx.geometry.Side.BOTTOM, 0, 2);
        });
        menu.setId("chart-events-menu");
        chart.setOnEvents(this::clicked, this::menu);
        gathering.setOnFinished(event -> refresh());
        offer(false);
        OPEN.add(this);
    }

    /** The button behind which the kinds are chosen; gone while nobody tells the chart about events. */
    public IconButton button() {
        return button;
    }

    private void offer(boolean on) {
        button.setVisible(on);
        button.setManaged(on);
    }

    /** Where the events come from; null takes them out of the chart. */
    public void setSource(ChartEvents next) {
        news.close();
        if (events != null) events.showing(this, null);
        events = next;
        news = next == null ? () -> { } : next.listen(() -> Platform.runLater(this::soon));
        if (next != null) next.showing(this, query);
        offer(next != null);
        refresh();
    }

    /** The close before the first candle, for what the first price of a day made of it. */
    public void setPriceBefore(Supplier<BigDecimal> price) {
        chart.setPriceBefore(price);
    }

    /** Who hands an event with its description to the advisor; without it the menu does not offer it. */
    public void setOnAskAdvisor(BiConsumer<ChartEvents.Event, String> handler) {
        onAskAdvisor = handler;
    }

    // ── What the chart shows ───────────────────────────────────

    /** Called with every new list of candles; asks anew only when another security or another time is on screen. */
    public void candles(Instrument charted, Listing venue, List<Candle> candles, AggregationPeriod period, VenueHours hours) {
        if (charted == null) {
            cleared();
            return;
        }
        if (candles.isEmpty()) {
            // The marks of another security never stand under the first candles of this one.
            if (query != null && !query.instrument().id().equals(charted.id())) cleared();
            return;
        }
        Query next = new Query(charted, venue, EventPlaces.from(candles, period, hours, zone), period == AggregationPeriod.ONE_DAY);
        if (!next.equals(query)) ask(next);
    }

    public void cleared() {
        if (query != null || !chart.events().isEmpty()) ask(null);
    }

    private void ask(Query next) {
        query = next;
        if (events != null) events.showing(this, next);
        refresh();
    }

    private void soon() {
        if (gathering.getStatus() != Animation.Status.RUNNING) gathering.playFromStart();
    }

    private void refresh() {
        long number = ++asked;
        if (closed) return;
        if (events == null || query == null) {
            chart.setEvents(List.of());
            return;
        }
        ChartEvents from = events;
        Query about = query;
        Set<Kind> kinds = shown();
        ASKING.execute(() -> {
            List<Shown> found = from.events(about, kinds);
            Platform.runLater(() -> {
                if (closed || number != asked) return;
                chart.setEvents(found);
                if (menu.isShowing()) counts();
            });
        });
    }

    // ── Which kinds ─────────────────────────────────────────────

    /** The kinds the charts show. */
    public static Set<Kind> shown() {
        Set<Kind> shown = EnumSet.allOf(Kind.class);
        String hidden = PREFERENCES.get(HIDDEN_KEY, "");
        shown.removeIf(kind -> Arrays.asList(hidden.split(",")).contains(kind.name()));
        return shown;
    }

    public static void show(Kind kind, boolean on) {
        Set<Kind> hidden = EnumSet.complementOf(EnumSet.copyOf(shown().isEmpty() ? EnumSet.noneOf(Kind.class) : shown()));
        if (on ? !hidden.remove(kind) : !hidden.add(kind)) return;
        PREFERENCES.put(HIDDEN_KEY, hidden.stream().map(Kind::name).collect(Collectors.joining(",")));
        for (EventControl control : OPEN) control.refresh();
    }

    private String missing(Kind kind) {
        return events == null ? "" : events.missing(kind, query == null ? null : query.instrument());
    }

    /** How many events of a kind stand in the chart, also outside the part on screen. */
    private long count(Kind kind) {
        return chart.eventMarks().stream().flatMap(mark -> mark.events().stream()).filter(shown -> shown.event().kind() == kind).count();
    }

    private void fill() {
        Set<Kind> shown = shown();
        List<MenuItem> rows = new ArrayList<>();
        for (Kind kind : Kind.values()) {
            String reason = missing(kind);
            CheckBox box = new CheckBox(kind.label());
            box.setId("chart-event-" + kind.name().toLowerCase(java.util.Locale.ROOT));
            Label sign = new Label(kind.sign());
            sign.setStyle(SIGN);
            box.setGraphic(sign);
            box.setGraphicTextGap(6);
            box.setFocusTraversable(false);
            box.setSelected(shown.contains(kind));
            box.setDisable(!reason.isEmpty());
            box.selectedProperty().addListener((observable, before, on) -> {
                show(kind, on);
                counts();
            });
            Region space = new Region();
            HBox.setHgrow(space, Priority.ALWAYS);
            Label count = new Label();
            count.getStyleClass().add("caption");
            count.setUserData(kind);
            HBox row = new HBox(10, box, space, count);
            row.setAlignment(Pos.CENTER_LEFT);
            // A menu gives its rows no more than they ask for; the counts stand below each other at the right.
            row.setPrefWidth(300);
            if (!reason.isEmpty()) Tooltip.install(row, new Tooltip(reason));
            CustomMenuItem item = new CustomMenuItem(row, false);
            item.setId("chart-event-row-" + kind.name().toLowerCase(java.util.Locale.ROOT));
            rows.add(item);
        }
        menu.getItems().setAll(rows);
        counts();
    }

    private void counts() {
        for (MenuItem item : menu.getItems()) {
            HBox row = (HBox) ((CustomMenuItem) item).getContent();
            Label count = (Label) row.getChildren().getLast();
            Kind kind = (Kind) count.getUserData();
            long there = shown().contains(kind) ? count(kind) : 0;
            count.setText(there == 0 ? "" : String.valueOf(there));
        }
    }

    /** The kinds as choices, for whoever sets them without the mouse. */
    public List<Presentable.Choice> choices() {
        if (events == null) return List.of();
        List<Presentable.Choice> choices = new ArrayList<>();
        Set<Kind> shown = shown();
        for (Kind kind : Kind.values()) {
            if (!missing(kind).isEmpty()) continue;
            choices.add(new Presentable.Choice("Ereignisse: " + kind.label(), shown.contains(kind) ? "eingeblendet" : "ausgeblendet",
                    List.of("eingeblendet", "ausgeblendet"), value -> show(kind, value.equals("eingeblendet")), "Ereignisse an der Zeitachse > " + kind.label()));
        }
        return choices;
    }

    // ── A mark is clicked ──────────────────────────────────────

    private void clicked(CandleChart.EventSpot spot) {
        List<Shown> there = spot.mark().events();
        if (there.size() == 1) {
            if (!there.getFirst().event().open().isEmpty()) open(there.getFirst());
            return;
        }
        ContextMenu choice = new ContextMenu();
        for (Shown shown : there) {
            MenuItem item = new MenuItem(text(shown.event()));
            item.setDisable(shown.event().open().isEmpty());
            item.setOnAction(event -> open(shown));
            choice.getItems().add(item);
        }
        choice.show(chart, spot.screenX(), spot.screenY());
    }

    private void menu(CandleChart.EventSpot spot) {
        ContextMenu choice = new ContextMenu();
        List<Shown> there = spot.mark().events();
        for (Shown shown : there) {
            List<MenuItem> items = actions(shown);
            if (items.isEmpty()) continue;
            if (there.size() == 1) {
                choice.getItems().addAll(items);
            } else {
                Menu one = new Menu(text(shown.event()));
                one.getItems().addAll(items);
                choice.getItems().add(one);
            }
        }
        if (!choice.getItems().isEmpty()) choice.show(chart, spot.screenX(), spot.screenY());
    }

    private List<MenuItem> actions(Shown shown) {
        List<MenuItem> items = new ArrayList<>();
        if (!shown.event().open().isEmpty()) {
            MenuItem open = new MenuItem(shown.event().open());
            open.setOnAction(event -> open(shown));
            items.add(open);
        }
        if (onAskAdvisor != null) {
            MenuItem ask = new MenuItem("Berater fragen");
            ask.setOnAction(event -> onAskAdvisor.accept(shown.event(), chart.describe(shown.event())));
            items.add(ask);
        }
        return items;
    }

    private void open(Shown shown) {
        if (query != null) shown.source().open(shown.event(), query.instrument(), query.listing());
    }

    /** Opens an event by its id, as a click on its mark does; false when the chart does not hold it. */
    public boolean open(String id) {
        for (EventPlaces.Mark mark : chart.eventMarks()) {
            for (Shown shown : mark.events()) {
                if (!shown.event().id().equals(id) || shown.event().open().isEmpty()) continue;
                open(shown);
                return true;
            }
        }
        return false;
    }

    private static String text(ChartEvents.Event event) {
        String title = event.title().length() > MENU_TEXT ? event.title().substring(0, MENU_TEXT).strip() + "…" : event.title();
        return event.when().isEmpty() ? title : event.when() + "  " + title;
    }

    @Override public void close() {
        closed = true;
        OPEN.remove(this);
        news.close();
        gathering.stop();
        if (events != null) events.showing(this, null);
        menu.hide();
    }
}
