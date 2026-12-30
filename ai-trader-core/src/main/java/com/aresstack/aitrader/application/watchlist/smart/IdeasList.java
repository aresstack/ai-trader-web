package com.aresstack.aitrader.application.watchlist.smart;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.watchlist.WatchFalls;
import com.aresstack.aitrader.application.watchlist.WatchHint;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.ideas.IdeaBoard;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.pullback.PullbackStock;
import com.aresstack.aitrader.domain.trading.InstrumentRef;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;

/** What the program would look at: the trade ideas, those that still wait for a step of the price, and stocks that have fallen. */
public final class IdeasList extends SharedList {
    static final String BUY = "Kaufideen", MISSING = "Fehlt noch ein Schritt", FALLEN = "Rücksetzer";

    private final Supplier<IdeaBoard> board;
    private final Function<Runnable, Subscription> changes;
    private final WatchFalls falls;
    private final EntryFinder finder;

    /**
     * @param board   the ideas as they stand; never waits
     * @param changes registers whoever wants to hear of new ones
     * @param falls   stocks that have fallen; null when nobody looks for them
     */
    public IdeasList(Supplier<IdeaBoard> board, Function<Runnable, Subscription> changes, WatchFalls falls, EntryFinder finder) {
        super("ideas", "Ideen und Rücksetzer", "Die Handelsideen von heute und Aktien, die in dieser Woche stark gefallen sind.");
        this.board = board;
        this.changes = changes;
        this.falls = falls;
        this.finder = finder;
    }

    private Stream<IdeaSecurity> bought() {
        return board.get().buy().stream().filter(entry -> !entry.hidden()).map(entry -> entry.idea().security());
    }

    private Stream<IdeaSecurity> missing() {
        return board.get().watch().stream().map(idea -> idea.security());
    }

    private static InstrumentRef ref(IdeaSecurity security) {
        return new InstrumentRef(security.instrumentId(), "", security.isin(), security.name());
    }

    private Stream<WatchlistEntry> found(Stream<IdeaSecurity> securities, String group) {
        return securities.flatMap(security -> finder.of(ref(security)).map(entry -> entry.withGroup(group)).stream());
    }

    @Override public List<WatchlistEntry> entries() {
        Stream<WatchlistEntry> fallen = falls == null ? Stream.empty() : falls.best().stream().map(fall -> entry(fall.stock()));
        return Entries.each(Stream.concat(Stream.concat(found(bought(), BUY), found(missing(), MISSING)), fallen));
    }

    private static WatchlistEntry entry(PullbackStock stock) {
        return new WatchlistEntry(stock.name(), stock.listing(), FALLEN, stock.isin(), stock.instrument().wkn());
    }

    @Override public String nothing() {
        boolean busy = !board.get().computed() || falls != null && falls.searching() || Stream.concat(bought(), missing()).map(IdeasList::ref).anyMatch(finder::searching);
        return busy ? "Ideen und gefallene Aktien werden gesucht …" : "Gerade drängt sich nichts auf.";
    }

    @Override public Order order() {
        return Order.GIVEN;
    }

    @Override public String brief() {
        return "Ideen";
    }

    @Override public Set<WatchHint.Symbol> reasons(WatchlistEntry entry) {
        return Set.of(FALLEN.equals(entry.group()) ? WatchHint.Symbol.PULLBACK : WatchHint.Symbol.IDEA);
    }

    private void ask() {
        finder.want(Stream.concat(bought(), missing()).map(IdeasList::ref).toList());
        changed();
    }

    @Override List<Subscription> begin() {
        List<Subscription> work = new ArrayList<>(List.of(finder.onChange(this::changed), changes.apply(this::ask)));
        if (falls != null) {
            work.add(falls.onChange(this::changed));
            work.add(falls.follow());
        }
        ask();
        return work;
    }
}
