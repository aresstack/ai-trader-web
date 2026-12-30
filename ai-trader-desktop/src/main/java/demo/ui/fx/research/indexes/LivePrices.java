package demo.ui.fx.research.indexes;

import com.aresstack.aitrader.analysis.research.indexes.DayPrice;
import com.aresstack.aitrader.application.today.cards.DayCourses;
import com.aresstack.aitrader.application.today.cards.TodayInstruments.Found;
import com.aresstack.aitrader.application.today.cards.TodayQuotes;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import demo.ui.fx.BrokerInstruments;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.ui.OnScreen;
import demo.ui.fx.workspace.DesktopContext;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.util.Duration;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Lets the prices run of those rows somebody can see, and of no others. The stored days give every row a price at once, the
 * running one takes its place a moment later. A security none of whose days are stored yet is looked up at the broker.
 */
final class LivePrices implements AutoCloseable {
    /** Between two looks at what has arrived, and after the lists have moved. */
    private static final Duration BEAT = Duration.millis(1500), SOON = Duration.millis(120);
    /** So many securities are looked up at the same time. */
    private static final int AT_ONCE = 4;
    private static final long LOOK_AGAIN = TimeUnit.SECONDS.toNanos(60);

    private final DesktopContext context;
    private final String owner;
    private final Supplier<? extends Collection<? extends Quoted>> wanted;
    private final Runnable arrived;
    private final Timeline clock = new Timeline(new KeyFrame(BEAT, event -> look()));
    private final PauseTransition soon = new PauseTransition(SOON);
    private final OnScreen screen;
    /** The securities that are being looked up, and when the last look for one was in vain; by ISIN. */
    private final Set<String> looking = new HashSet<>();
    private final Map<String, Long> vain = new HashMap<>();
    private TodayQuotes watching;
    private boolean seen, closed;

    /**
     * @param owner   names the window among all that want prices
     * @param wanted  the rows on screen
     * @param arrived called after every look, with the newest prices in the rows
     */
    LivePrices(DesktopContext context, String owner, Node window, Supplier<? extends Collection<? extends Quoted>> wanted, Runnable arrived) {
        this.context = context;
        this.owner = owner;
        this.wanted = wanted;
        this.arrived = arrived;
        clock.setCycleCount(Animation.INDEFINITE);
        soon.setOnFinished(event -> look());
        screen = OnScreen.follow(window, this::seen);
        seen(OnScreen.seen(window));
    }

    private void seen(boolean now) {
        if (now == seen || closed) return;
        seen = now;
        if (now) {
            clock.play();
            soon();
        } else {
            clock.stop();
            soon.stop();
            leave();
        }
    }

    private void leave() {
        if (watching != null) watching.watched(owner, false);
        watching = null;
    }

    /** Other rows can be seen now: their prices should not wait for the next look. */
    void soon() {
        if (seen && !closed) soon.playFromStart();
    }

    private void look() {
        if (!seen || closed) return;
        TodayQuotes quotes = context.research() == null ? null : context.research().find(TodayQuotes.class).orElse(null);
        if (quotes == null) return;
        Map<Quoted, Found> papers = new LinkedHashMap<>();
        for (Quoted row : wanted.get()) row.paper().ifPresentOrElse(paper -> papers.put(row, paper), () -> find(row));
        if (watching != quotes) {
            leave();
            watching = quotes;
            quotes.watched(owner, true);
        }
        Map<ListingId, MarketDataSnapshot> prices = quotes.want(owner, papers.values().stream().map(Found::listing).toList());
        papers.forEach((row, paper) -> {
            MarketDataSnapshot quote = prices.get(paper.listing().id());
            if (quote != null) row.price(DayPrice.of(quote, DayCourses.day(paper, quote).orElse(null), row.facts()));
        });
        arrived.run();
    }

    // ── Securities without stored days ──────────────────────────

    private void find(Quoted row) {
        String isin = row.isin();
        long now = System.nanoTime();
        if (context.connection() == null || context.connection().state() != ConnectionController.State.CONNECTED || looking.size() >= AT_ONCE
                || looking.contains(isin) || vain.containsKey(isin) && now - vain.get(isin) < LOOK_AGAIN) return;
        looking.add(isin);
        try {
            context.worker().execute(() -> {
                Optional<Found> found = Optional.empty();
                boolean answered = false;
                try {
                    found = paper(row);
                    answered = true;
                } catch (RuntimeException unreachable) {
                    // Another look follows.
                }
                Found paper = found.orElse(null);
                boolean unknown = answered && paper == null;
                Platform.runLater(() -> {
                    looking.remove(isin);
                    if (paper == null) vain.put(isin, System.nanoTime());
                    if (paper != null || unknown) row.paper(paper);
                    soon();
                });
            });
        } catch (RejectedExecutionException ending) {
            looking.remove(isin);
        }
    }

    /** The security at the venue its days will be read from; blocking. */
    private Optional<Found> paper(Quoted row) {
        Instrument instrument = BrokerInstruments.byIsin(context.overview(), row.isin()).orElse(null);
        if (instrument == null) return Optional.empty();
        List<Listing> listings = context.overview().listings(instrument);
        return row.home().choose(listings).or(() -> context.listingPreference().choose(instrument, listings)).or(() -> listings.stream().findFirst())
                .map(listing -> new Found(context.overview().asKnown(instrument), listing));
    }

    @Override public void close() {
        if (closed) return;
        seen(false);
        closed = true;
        screen.close();
    }
}
