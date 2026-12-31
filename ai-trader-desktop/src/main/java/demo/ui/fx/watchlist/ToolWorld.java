package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.briefing.SecurityNotes;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.watchlist.PersonalBook;
import com.aresstack.aitrader.application.watchlist.Watched;
import com.aresstack.aitrader.application.watchlist.many.ManyValues;
import com.aresstack.aitrader.application.watchlist.many.ValueLookup;
import com.aresstack.aitrader.application.watchlist.many.WrittenValue;
import com.aresstack.aitrader.application.watchlist.smart.SmartList;
import com.aresstack.aitrader.application.watchlist.tools.NamedList;
import com.aresstack.aitrader.application.watchlist.tools.WatchTools;
import com.aresstack.aitrader.application.workspace.CommandResult;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelSettings.WatchlistSettings;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.workspace.ActiveDesk;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * What the advisors' tools for the watchlists know of the program and do in it. An advisor hears what the user sees: the same
 * prices, the same reasons for a look, the same lists. Used on the thread of a tool, which waits.
 */
final class ToolWorld implements WatchTools.World {
    /** So long the prices and figures of a list may take together, and the headlines and dates among them; the rest is told without. */
    private static final Duration LOOK = Duration.ofSeconds(8), REASONS = Duration.ofSeconds(3);
    /** So long a list may take to fill itself, and after so long without a change it is full. */
    private static final Duration FILL = Duration.ofSeconds(4), QUIET = Duration.ofMillis(400);
    /** More questions at once would only wait for each other at the broker's. */
    private static final int AT_ONCE = 4;
    private static final int STEP = 50;

    private final DesktopContext context;
    private final ManyValues.Broker broker;

    ToolWorld(DesktopContext context) {
        this.context = context;
        broker = new BrokerValues(context);
    }

    /** Opened with the first question, when every other part of the program is there. Only on the FX thread. */
    private WatchDesk desk() {
        return WatchDesk.of(context);
    }

    // ── The lists ──────────────────────────────────────────────

    @Override public List<NamedList> lists() {
        return onFx(() -> {
            String standard = Stars.of(context).lists().standard().map(Watchlist::id).orElse(null);
            List<NamedList> lists = new ArrayList<>(context.watchlists().all().stream().map(list -> NamedList.of(list, list.id().equals(standard))).toList());
            desk().automatic().visible().forEach(list -> lists.add(NamedList.of(list)));
            return lists;
        });
    }

    @Override public Optional<String> front() {
        return onFx(() -> workspace().map(FxWorkspace::state).flatMap(ToolWorld::front).flatMap(panel -> {
            if (panel.settings() instanceof WatchlistSettings settings && settings.watchlistId() != null) return Optional.of(settings.watchlistId());
            // A window where nobody has chosen a list yet shows the first one.
            return context.watchlists().all().stream().findFirst().map(Watchlist::id);
        }));
    }

    /** The watchlist the user has before them: the window they work in, else the one at the side, else the one that lies highest. */
    private static Optional<PanelState> front(WorkspaceState state) {
        List<PanelState> shown = state.fromBackToFront().reversed().stream().filter(panel -> panel.kind() == PanelKind.WATCHLIST && state.onScreen(panel)).toList();
        return state.frontWindow().filter(shown::contains).or(() -> shown.stream().filter(panel -> !state.inCenter(panel.panelId())).findFirst()).or(() -> shown.stream().findFirst());
    }

    @Override public List<WatchlistEntry> filled(SmartList list) {
        Semaphore changes = new Semaphore(0);
        Subscription following = onFx(() -> list.follow(changes::release));
        long end = System.nanoTime() + FILL.toNanos();
        try {
            boolean quiet = false;
            while (!(quiet && !filling(list)) && System.nanoTime() < end) {
                quiet = !changes.tryAcquire(QUIET.toMillis(), TimeUnit.MILLISECONDS);
                changes.drainPermits();
            }
            return list.entries();
        } catch (InterruptedException stopped) {
            throw stopped();
        } finally {
            Platform.runLater(following::close);
        }
    }

    /** While it is still being looked up, the list says so with a sentence that has no end. */
    private static boolean filling(SmartList list) {
        return list.entries().isEmpty() && list.nothing().endsWith("…");
    }

    // ── Their values ───────────────────────────────────────────

    @Override public boolean online() {
        return context.connection() != null && context.connection().state() == ConnectionController.State.CONNECTED;
    }

    @Override public List<Watched> look(List<WatchlistEntry> entries) {
        List<Listing> listings = entries.stream().map(WatchlistEntry::listing).toList();
        Object reader = new Object();
        long start = System.nanoTime(), end = start + LOOK.toNanos();
        WatchDesk desk = onFx(() -> {
            WatchDesk opened = desk();
            opened.hints().follow(reader, entries);
            opened.figures().want(listings);
            return opened;
        });
        try {
            Map<ListingId, MarketDataSnapshot> prices = new ConcurrentHashMap<>(onFx(() -> desk.prices(listings)));
            if (online()) {
                fetch(listings.stream().filter(listing -> !prices.containsKey(listing.id())).toList(), prices, end);
                await(() -> !desk.figures().coming(listings), end);
                await(() -> !desk.reading(), Math.min(end, start + REASONS.toNanos()));
            }
            return onFx(() -> entries.stream().map(entry -> {
                MarketDataSnapshot price = prices.get(entry.listing().id());
                return desk.look(entry, price == null ? null : Watched.of(entry, price));
            }).toList());
        } finally {
            Platform.runLater(() -> desk.hints().follow(reader, List.of()));
        }
    }

    /** Prices no window shows at the moment; one that cannot be had is left out, the last close is told instead. */
    private void fetch(List<Listing> listings, Map<ListingId, MarketDataSnapshot> prices, long end) {
        if (listings.isEmpty()) return;
        Queue<Listing> left = new ConcurrentLinkedQueue<>(listings);
        CountDownLatch done = new CountDownLatch(listings.size());
        for (int i = 0; i < Math.min(AT_ONCE, listings.size()); i++) context.worker().execute(() -> {
            for (Listing listing = left.poll(); listing != null; listing = left.poll()) {
                try {
                    MarketDataSnapshot price = context.overview().marketData(listing);
                    if (price != null && price.last().isPresent()) prices.put(listing.id(), price);
                } catch (RuntimeException unknown) {
                    // See above.
                } finally {
                    done.countDown();
                }
            }
        });
        try {
            if (!done.await(end - System.nanoTime(), TimeUnit.NANOSECONDS)) left.clear();
        } catch (InterruptedException stopped) {
            left.clear();
            throw stopped();
        }
    }

    private static void await(BooleanSupplier so, long end) {
        try {
            while (!so.getAsBoolean() && System.nanoTime() < end) Thread.sleep(STEP);
        } catch (InterruptedException stopped) {
            throw stopped();
        }
    }

    @Override public ValueLookup.Answer find(WrittenValue value) {
        return broker.find(value);
    }

    @Override public Optional<WatchlistEntry> entry(Instrument instrument) {
        return broker.entry(instrument);
    }

    // ── Changing something ─────────────────────────────────────

    @Override public void add(String list, String name, List<WatchlistEntry> entries) {
        run(new WorkspaceCommand.AddManyToWatchlist(list, name, entries));
    }

    @Override public void remove(String list, List<WatchlistEntry> entries) {
        for (WatchlistEntry entry : entries) run(new WorkspaceCommand.RemoveFromWatchlist(list, entry.listing().id().value()));
    }

    @Override public void show(String list) {
        WorkspaceState state = onFx(() -> open().state());
        PanelState panel = front(state).orElseGet(() -> {
            CommandResult opened = run(new WorkspaceCommand.OpenPanel(PanelKind.WATCHLIST, null, null, true));
            return opened.state().panel(opened.reference()).orElseThrow(() -> new IllegalStateException("Die Watchlist lässt sich gerade nicht öffnen."));
        });
        WatchlistSettings settings = panel.settings() instanceof WatchlistSettings known ? known : WatchlistSettings.defaults();
        run(new WorkspaceCommand.ConfigureWatchlist(panel.panelId(), settings.withWatchlist(list)));
    }

    @Override public PersonalBook book() {
        return onFx(this::desk).book();
    }

    @Override public SecurityNotes notes() {
        return context.research().find(SecurityNotes.class).orElseThrow(() -> new IllegalStateException("Notizen gibt es in diesem Programm gerade nicht."));
    }

    @Override public void offerBack(Watched value, String done, Runnable back) {
        onFx(this::desk).offerBack(value, done, () -> context.worker().execute(back));
    }

    // ── The way to the screen ──────────────────────────────────

    private Optional<FxWorkspace> workspace() {
        return context.research().find(ActiveDesk.class).map(ActiveDesk::get);
    }

    private FxWorkspace open() {
        return workspace().orElseThrow(() -> new IllegalStateException("Das Programm ist noch nicht so weit."));
    }

    private CommandResult run(WorkspaceCommand command) {
        CommandResult result = wait(onFx(this::open).execute(command));
        if (!result.ok()) throw new IllegalArgumentException(result.message());
        return result;
    }

    private static <T> T onFx(Supplier<T> question) {
        CompletableFuture<T> answer = new CompletableFuture<>();
        Runnable ask = () -> {
            try {
                answer.complete(question.get());
            } catch (RuntimeException | Error failure) {
                answer.completeExceptionally(failure);
            }
        };
        if (Platform.isFxApplicationThread()) ask.run();
        else Platform.runLater(ask);
        return wait(answer);
    }

    private static <T> T wait(CompletableFuture<T> coming) {
        try {
            return coming.get(Stagehand.PATIENCE, TimeUnit.SECONDS);
        } catch (ExecutionException failure) {
            if (failure.getCause() instanceof RuntimeException said) throw said;
            throw new IllegalStateException(failure.getCause());
        } catch (TimeoutException slow) {
            throw new IllegalStateException("Die Oberfläche antwortet gerade nicht.");
        } catch (InterruptedException stopped) {
            throw stopped();
        }
    }

    private static CancellationException stopped() {
        Thread.currentThread().interrupt();
        return new CancellationException("abgebrochen");
    }
}
