package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.application.briefing.BriefingFacts;
import com.aresstack.aitrader.application.briefing.PageCurrency;
import com.aresstack.aitrader.application.briefing.StockBriefing;
import com.aresstack.aitrader.application.briefing.Subject;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import javafx.animation.Animation;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.util.Duration;

import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

/**
 * Follows the security of one window: finds out what it is about, keeps what is known about it up to date together with
 * its running price, and works the answers out in the background. Only finished ones reach the window, the newest always
 * last. For a product the answers are about its underlying. FX thread only.
 *
 * @param <A> what the window shows, worked out from everything known about the security
 */
public final class BriefingWatch<A> implements AutoCloseable {
    /** New answers appear at most this often while many facts arrive at once. */
    private static final Duration PACE = Duration.millis(150);
    /** The running price moves at once where it stands itself, and the answers it goes into only now and then. */
    private static final Duration PRICE_PACE = Duration.millis(1500);

    /** The window; everything reaches it on the FX thread. */
    public interface Viewer<A> {
        /** New answers, or the ones before in another currency. */
        void show(A answers);

        /** The price at the user's venue has moved; answers that depend on it follow a little later. */
        default void price(MarketDataSnapshot own) {
        }
    }

    /** What the loader said last. */
    private record Known(long page, Subject subject, BriefingFacts facts) {
    }

    private final BriefingDesk desk;
    private final Set<BriefingFacts.Part<?>> parts;
    private final Function<StockBriefing, A> workOut;
    private final Viewer<A> viewer;
    private final LiveQuote own, home;
    private final PauseTransition soon = new PauseTransition(PACE), priced = new PauseTransition(PRICE_PACE);
    private final AtomicReference<Known> known = new AtomicReference<>();
    private final AtomicBoolean told = new AtomicBoolean();
    private final Subscription links, rates;
    private Subscription watching = () -> { };
    private Selection selection;
    private StockBriefing briefing;
    private A answers;
    private PageCurrency currency = PageCurrency.NONE;
    /** Counts the securities followed, so that nothing of the one before arrives late. */
    private long page;
    private long asked, answered;
    private boolean closed;

    /**
     * @param parts   what the window needs to know; null for everything there is
     * @param workOut turns what is known into what the window shows; called in the background, again and again
     */
    public BriefingWatch(BriefingDesk desk, Set<BriefingFacts.Part<?>> parts, Function<StockBriefing, A> workOut, Viewer<A> viewer) {
        this.desk = desk;
        this.parts = parts;
        this.workOut = workOut;
        this.viewer = viewer;
        own = new LiveQuote(desk.context(), snapshot -> {
            // With the first price of a venue abroad the whole window speaks its currency at once.
            if (briefing != null && !worth(briefing).currency().equals(currency.currency())) again();
            else viewer.price(snapshot);
            pricesMoved();
        });
        home = new LiveQuote(desk.context(), snapshot -> pricesMoved());
        soon.setOnFinished(done -> compose());
        priced.setOnFinished(done -> compose());
        links = desk.links().onChange(link -> Platform.runLater(() -> linked(link)));
        rates = desk.rates().onChange(() -> Platform.runLater(() -> {
            again();
            compose();
        }));
    }

    // ── The security ──────────────────────────────────────────

    /**
     * Turns to another selection; null follows nothing.
     *
     * @return whether it is another security than before, whose answers are still to come
     */
    public boolean follow(Selection next) {
        boolean same = next != null && selection != null && next.instrument().id().equals(selection.instrument().id());
        if (same && Objects.equals(own.listing(), next.listing())) {
            selection = next;
            return false;
        }
        selection = next;
        own.follow(next == null ? null : next.listing());
        if (!same) {
            briefing = null;
            answers = null;
            currency = PageCurrency.NONE;
        }
        search();
        return !same;
    }

    /** Finds out what the security is; the loader is asked for it afterwards. */
    private void search() {
        long wanted = ++page;
        leave();
        Selection now = selection;
        if (now == null) return;
        desk.context().worker().execute(() -> {
            Subject subject = desk.subject(now.instrument(), now.listing());
            Platform.runLater(() -> {
                if (!closed && page == wanted) watch(subject, wanted);
            });
        });
    }

    private void watch(Subject subject, long wanted) {
        // Told on a thread of the loader, which must not wait: the state is laid down here and picked up on the FX thread.
        watching = desk.briefings().watch(subject, parts, (about, facts) -> {
            known.set(new Known(wanted, about, facts));
            if (told.compareAndSet(false, true)) Platform.runLater(this::heard);
        });
    }

    private void leave() {
        watching.close();
        watching = () -> { };
        home.follow(null);
    }

    /** Somebody has named the underlying of the product shown here, e.g. the user among several that fit. */
    private void linked(ProductLink link) {
        if (closed || selection == null || !link.known() || !InstrumentRef.of(link.instrument()).sameInstrument(InstrumentRef.of(selection.instrument()))) return;
        Known now = current();
        // While the product itself is still being asked about, the answer arrives there anyway.
        if (now == null || now.facts().fact(BriefingFacts.PRODUCT).loading()) return;
        Instrument company = now.subject().company();
        if (company == null || !company.id().equals(link.subject().id())) search();
    }

    // ── The answers ───────────────────────────────────────────

    private Known current() {
        Known now = known.get();
        return closed || now == null || now.page() != page ? null : now;
    }

    private void heard() {
        told.set(false);
        if (closed) return;
        // The first answers appear at once, a flood of further ones in steps.
        if (briefing == null) compose();
        else if (soon.getStatus() != Animation.Status.RUNNING) soon.playFromStart();
    }

    private void pricesMoved() {
        if (priced.getStatus() != Animation.Status.RUNNING) priced.playFromStart();
    }

    private void compose() {
        Known now = current();
        if (now == null) return;
        followHome(now);
        StockBriefing.Quote quote = quote(now);
        long number = ++asked;
        desk.context().worker().execute(() -> {
            StockBriefing next = StockBriefing.of(now.subject(), now.facts(), quote, desk.clock().instant(), desk.rates());
            A worked = workOut.apply(next);
            Platform.runLater(() -> {
                if (closed || now.page() != page || number < answered) return;
                answered = number;
                show(next, worked);
            });
        });
    }

    private void show(StockBriefing next, A worked) {
        briefing = next;
        answers = worked;
        currency = worth(next);
        viewer.show(worked);
    }

    /** Shows the same answers once more, e.g. because a translation has arrived. */
    public void again() {
        if (!closed && briefing != null) show(briefing, answers);
    }

    /** Works everything out anew from what is known, e.g. because the user has changed what the answers depend on. */
    public void reckon() {
        compose();
    }

    /** Looking at Tradegate, one still wants to know what the share does in New York: its price runs along unseen. */
    private void followHome(Known now) {
        home.follow(atHome(now) ? null : now.facts().value(BriefingFacts.PRICES).map(DailySeries::listing).orElse(null));
    }

    /** Whether the user looks at the very market the daily prices come from, so that his price goes on with them. */
    private static boolean atHome(Known now) {
        Subject subject = now.subject();
        if (!subject.atHome() || subject.company() != subject.instrument()) return false;
        String kept = now.facts().value(BriefingFacts.PRICES).map(series -> series.listing().currency()).orElse("");
        return kept.isBlank() || subject.listing().currency().isBlank() || kept.equalsIgnoreCase(subject.listing().currency());
    }

    private StockBriefing.Quote quote(Known now) {
        MarketDataSnapshot last = atHome(now) ? own.last() : home.last();
        if (last == null || last.last().isEmpty()) return null;
        return new StockBriefing.Quote(last.last().get().price(), last.previousClose().orElse(null), last.listing().currency(), last.last().get().time(), true);
    }

    private PageCurrency worth(StockBriefing next) {
        MarketDataSnapshot last = own.last();
        boolean live = last != null && last.last().isPresent();
        return PageCurrency.of(next, live ? last.last().get().price() : null, live ? last.listing().currency() : "", desk.rates());
    }

    // ── What is shown ─────────────────────────────────────────

    /** The security as the window has shown it last; null until the first answers. */
    public StockBriefing briefing() {
        return briefing;
    }

    /** The one currency all prices of the window are told in: that of the price at the user's venue. */
    public PageCurrency currency() {
        return currency;
    }

    /** The last price at the user's venue; null while there is none. */
    public MarketDataSnapshot price() {
        return own.last();
    }

    /** Whether something is still being asked for. */
    public boolean loading() {
        if (selection == null) return false;
        Known now = current();
        return now == null || (parts == null ? now.facts().loading() : parts.stream().anyMatch(part -> now.facts().fact(part).loading()));
    }

    /** Asks every source once more. */
    public void refresh() {
        Known now = current();
        if (now != null) desk.context().worker().execute(() -> desk.briefings().refresh(now.subject()));
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        page++;
        leave();
        soon.stop();
        priced.stop();
        own.close();
        home.close();
        links.close();
        rates.close();
    }
}
