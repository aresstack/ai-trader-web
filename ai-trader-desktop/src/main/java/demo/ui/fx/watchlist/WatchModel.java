package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.watchlist.DayLines;
import com.aresstack.aitrader.application.watchlist.QuoteColumn;
import com.aresstack.aitrader.application.watchlist.WatchFigures;
import com.aresstack.aitrader.application.watchlist.WatchHint;
import com.aresstack.aitrader.application.watchlist.WatchSummary;
import com.aresstack.aitrader.application.watchlist.Watched;
import com.aresstack.aitrader.application.watchlist.smart.SmartLists;
import com.aresstack.aitrader.application.workspace.PanelSettings.WatchlistSettings.Line;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.WatchlistEntry;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.explorer.SuppliedColumn;
import demo.ui.fx.ui.WhenSeen;
import demo.ui.fx.workspace.DesktopContext;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.util.Duration;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * The values of one watchlist window with everything that arrives for them: prices at once, hints, dates and lines shortly
 * after. The views only draw its rows. Lives on the FX thread; whatever waits for the broker runs on the shared worker.
 */
final class WatchModel implements AutoCloseable {
    /** What the window does when something has arrived. */
    interface Listener {
        /** Prices or hints have changed: the order and the summary may be different now. */
        void valuesChanged();

        /** The user has written something down about one of the values, in this window or in another one. */
        default void noted() {
            valuesChanged();
        }

        void trouble(String text);
    }

    private static final Subscription PENDING = () -> { };
    /** Hints are thought over a little after the prices, all values in one go: they do not change with every tick. */
    private static final Duration THINK = Duration.millis(350);
    private static final Duration GATHER = Duration.millis(120);
    /** The first prices of a list arrive one by one; so long they are waited for. */
    private static final Duration BEGIN = Duration.seconds(3);
    /** "Vor 20 Minuten" grows old by itself. */
    private static final Duration AGE = Duration.seconds(30);
    /** Up to this many values are all looked up at once; of a longer list only those on screen. */
    private static final int ALL_AT_ONCE = 150;

    private final DesktopContext context;
    private final WatchDesk desk;
    private final Listener listener;
    private final Map<QuoteColumn, SuppliedColumn> supplied = new EnumMap<>(QuoteColumn.class);
    private final Map<ListingId, WatchRow> rows = new LinkedHashMap<>();
    private final Map<ListingId, Subscription> subscriptions = new HashMap<>();
    private final Set<ListingId> thinkOver = new HashSet<>();
    private final Set<ListingId> seen = new LinkedHashSet<>();
    private final Map<ListingId, BigDecimal> starts = new HashMap<>();
    private final List<Subscription> watching = new ArrayList<>();
    private final PauseTransition think = new PauseTransition(THINK);
    private final WhenSeen thinking;
    private final PauseTransition gather = new PauseTransition(GATHER);
    private final PauseTransition begin = new PauseTransition(BEGIN);
    private final Timeline ageing = new Timeline(new KeyFrame(AGE, event -> grownOlder()));
    private Line line = Line.DAY;
    private boolean lined = true;
    private String shown;
    private Function<WatchlistEntry, Set<WatchHint.Symbol>> reasons = entry -> Set.of();
    private long generation;
    private boolean closed;

    WatchModel(DesktopContext context, WatchDesk desk, List<SuppliedColumn> columns, Node window, Listener listener) {
        thinking = new WhenSeen(window, this::think);
        this.context = context;
        this.desk = desk;
        this.listener = listener;
        for (SuppliedColumn column : columns) {
            supplied.put(column.column(), column);
            watching.add(column.onChange(() -> Platform.runLater(this::supplyAnew)));
        }
        think.setOnFinished(event -> thinking.run());
        gather.setOnFinished(event -> lookUp());
        begin.setOnFinished(event -> begin());
        watching.add(desk.figures().onChange(id -> Platform.runLater(() -> arrived(id))));
        watching.add(desk.lines().onChange(id -> Platform.runLater(() -> draw(rows.get(id)))));
        watching.add(desk.hints().onChange(() -> Platform.runLater(() -> later(rows.keySet()))));
        watching.add(desk.book().onChange(() -> Platform.runLater(this::noted)));
        desk.opened(this);
        if (desk.complete()) {
            ageing.setCycleCount(Animation.INDEFINITE);
            ageing.play();
        }
    }

    Map<QuoteColumn, SuppliedColumn> supplied() {
        return supplied;
    }

    /** The rows by their listing, in the order they were handed over. */
    Collection<WatchRow> rows() {
        return rows.values();
    }

    WatchRow row(ListingId id) {
        return rows.get(id);
    }

    /** The row of a value on this venue, or else on another one; null when it is not on the list. */
    WatchRow row(Listing listing) {
        WatchRow row = rows.get(listing.id());
        return row != null ? row : rows.values().stream().filter(each -> each.entry().listing().instrumentId().equals(listing.instrumentId())).findFirst().orElse(null);
    }

    /** The price a listing has in this window; empty while only an old one is known. */
    Optional<MarketDataSnapshot> price(ListingId id) {
        WatchRow row = rows.get(id);
        return row == null || row.value().price() == null || row.value().remembered() ? Optional.empty() : Optional.of(row.value().price());
    }

    WatchSummary summary() {
        return WatchSummary.of(rows.values().stream().map(WatchRow::value).toList());
    }

    /**
     * Show these values. Rows of listings that stay keep their prices and subscriptions, so regrouping or reordering does
     * not flicker; another list starts afresh.
     *
     * @param list    tells the lists apart; null for none
     * @param reasons the kinds of hints that say why a value stands on this list
     */
    void show(String list, List<WatchlistEntry> entries, Function<WatchlistEntry, Set<WatchHint.Symbol>> reasons) {
        if (list == null || !list.equals(shown)) retireAll();
        shown = list;
        this.reasons = reasons;
        Map<ListingId, WatchRow> next = new LinkedHashMap<>();
        for (WatchlistEntry entry : entries) {
            WatchRow row = rows.get(entry.listing().id());
            if (row == null) row = new WatchRow(look(entry, null), supplied);
            else if (row.entry() != entry) row.show(look(entry, row.value()));
            next.put(entry.listing().id(), row);
        }
        for (ListingId previous : List.copyOf(rows.keySet())) if (!next.containsKey(previous)) retire(previous);
        rows.clear();
        rows.putAll(next);
        seen.retainAll(rows.keySet());
        if (rows.size() <= ALL_AT_ONCE) seen.addAll(rows.keySet());
        desk.hints().follow(this, entries);
        rows.values().forEach(this::draw);
        gather.playFromStart();
        if (connected()) subscribeMissing();
    }

    private Watched look(WatchlistEntry entry, Watched before) {
        return desk.look(entry, before).led(reasons.apply(entry));
    }

    /**
     * What the small lines show.
     *
     * @param onScreen whether there are any; the course of a day is only read for them
     */
    void line(Line wanted, boolean onScreen) {
        boolean more = onScreen && !lined;
        lined = onScreen;
        if (line == wanted && !more) return;
        line = wanted;
        rows.values().forEach(this::draw);
        gather.playFromStart();
    }

    /** A view has drawn this row, so what is missing for it is worth asking for. */
    void onScreen(WatchRow row) {
        if (row == null || row.isHead() || rows.get(row.listingId()) != row) return;
        if (seen.add(row.listingId()) && gather.getStatus() != Animation.Status.RUNNING) gather.playFromStart();
    }

    /** What is on screen comes first; the rest of a short list follows, so it can be sorted by its hints as well. */
    private void lookUp() {
        List<Listing> listings = seen.stream().map(rows::get).filter(java.util.Objects::nonNull).map(row -> row.entry().listing()).toList();
        desk.figures().want(listings);
        if (line == Line.DAY && lined) desk.lines().want(listings);
    }

    private void arrived(ListingId id) {
        WatchRow row = rows.get(id);
        if (row == null) return;
        if (line == Line.WEEKS) draw(row);
        later(List.of(id));
    }

    private void grownOlder() {
        later(rows.keySet());
        lookUp();
    }

    private void later(Collection<ListingId> ids) {
        if (closed) return;
        thinkOver.addAll(ids);
        if (!thinkOver.isEmpty() && think.getStatus() != Animation.Status.RUNNING) think.playFromStart();
    }

    private void think() {
        if (closed) return;
        for (ListingId id : thinkOver) {
            WatchRow row = rows.get(id);
            if (row != null) row.show(look(row.entry(), row.value()));
        }
        thinkOver.clear();
        listener.valuesChanged();
    }

    /** What the user has just written down stands in its rows at once, in this window and in all others. */
    private void noted() {
        if (closed) return;
        boolean any = false;
        for (WatchRow row : rows.values()) {
            if (row.value().own().equals(desk.book().of(row.entry()))) continue;
            row.show(look(row.entry(), row.value()));
            any = true;
        }
        if (any) listener.noted();
    }

    private void supplyAnew() {
        if (closed) return;
        rows.values().forEach(WatchRow::supplyAnew);
        listener.valuesChanged();
    }

    // ── Lines ──────────────────────────────────────────────────

    private void draw(WatchRow row) {
        if (row == null || closed) return;
        row.draw(line == Line.DAY ? day(row.value()) : weeks(row.value()));
    }

    /** The course of the day; null while it is read. */
    WatchRow.Course day(Watched value) {
        DayLines.Line course = desk.lines().of(value.entry().listing()).orElse(null);
        if (course == null) return null;
        // Against the close before that day; the price tells it as long as both belong to the same day.
        BigDecimal before = value.price() == null || !course.day().equals(value.session()) ? null : value.price().previousClose().orElse(null);
        return new WatchRow.Course(course.places(), course.prices(), before);
    }

    /** The course of the last four weeks up to now; null while the daily prices are read. */
    static WatchRow.Course weeks(Watched value) {
        WatchFigures figures = value.figures();
        if (figures == null) return null;
        List<BigDecimal> prices = figures.weeksWith(value.session(), value.last().orElse(null));
        List<Double> places = new ArrayList<>(prices.size());
        for (int i = 0; i < prices.size(); i++) places.add(prices.size() == 1 ? 0 : (double) i / (prices.size() - 1));
        return new WatchRow.Course(places, prices, null);
    }

    // ── Prices ─────────────────────────────────────────────────

    private boolean connected() {
        return context.connection().state() == ConnectionController.State.CONNECTED;
    }

    /** After a new connection every price is asked for again; the rows keep the last ones until then. */
    void reconnect() {
        generation++;
        List<Subscription> previous = new ArrayList<>(subscriptions.values());
        subscriptions.clear();
        close(previous);
        if (!connected()) return;
        subscribeMissing();
        lookUp();
    }

    private void subscribeMissing() {
        for (WatchRow row : rows.values()) if (!subscriptions.containsKey(row.listingId())) subscribe(row, generation);
    }

    private void subscribe(WatchRow row, long version) {
        ListingId id = row.listingId();
        subscriptions.put(id, PENDING);
        Listing listing = row.entry().listing();
        context.worker().execute(() -> {
            try {
                Subscription created = context.overview().subscribeMarketData(listing,
                        value -> Platform.runLater(() -> { if (current(id, version, row)) price(row, value); }),
                        error -> Platform.runLater(() -> {
                            if (current(id, version, row) && !context.connection().isLinkDown()) listener.trouble(error.getMessage());
                        }));
                Platform.runLater(() -> {
                    if (current(id, version, row)) subscriptions.put(id, created);
                    else context.worker().execute(created::close);
                });
            } catch (RuntimeException failure) {
                Platform.runLater(() -> { if (current(id, version, row)) listener.trouble(failure.getMessage()); });
            }
        });
    }

    private boolean current(ListingId id, long version, WatchRow row) {
        return !closed && generation == version && rows.get(id) == row;
    }

    private void price(WatchRow row, MarketDataSnapshot price) {
        Watched before = row.value();
        row.show(before.withPrice(price, desk.now()));
        price.last().ifPresent(last -> {
            desk.lines().price(before.entry().listing(), last.price(), last.time());
            // On a list that fills itself nobody keeps since when a value is watched.
            boolean kept = desk.complete() && !SmartLists.automatic(shown);
            if (kept && before.entry().since().isEmpty() && starts.putIfAbsent(row.listingId(), last.price()) == null) begin.playFromStart();
        });
        draw(row);
        later(List.of(row.listingId()));
    }

    /** From its first price on, a value is measured against that price; all of a list are noted down in one go. */
    private void begin() {
        if (starts.isEmpty()) return;
        Map<ListingId, BigDecimal> first = Map.copyOf(starts);
        starts.clear();
        context.worker().execute(() -> {
            try {
                context.watchlists().startWatching(first, desk.now().toLocalDate());
            } catch (RuntimeException unsaved) {
                // Without it only the change since the beginning is missing; the next price tries again.
            }
        });
    }

    private void retire(ListingId id) {
        Subscription previous = subscriptions.remove(id);
        WatchRow row = rows.get(id);
        if (row != null) row.retire();
        if (previous != null) close(List.of(previous));
    }

    private void retireAll() {
        generation++;
        rows.values().forEach(WatchRow::retire);
        List<Subscription> previous = new ArrayList<>(subscriptions.values());
        subscriptions.clear();
        rows.clear();
        seen.clear();
        thinkOver.clear();
        close(previous);
    }

    private void close(List<Subscription> previous) {
        if (!previous.isEmpty()) context.worker().execute(() -> previous.forEach(Subscription::close));
    }

    @Override public void close() {
        closed = true;
        thinking.forget();
        think.stop();
        gather.stop();
        ageing.stop();
        begin.stop();
        begin();
        watching.forEach(Subscription::close);
        desk.closed(this);
        desk.hints().follow(this, List.of());
        retireAll();
    }
}
