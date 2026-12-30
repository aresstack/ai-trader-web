package com.aresstack.aitrader.application.watchlist.smart;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.pullback.PullbackList;
import com.aresstack.aitrader.application.pullback.PullbackRadar;
import com.aresstack.aitrader.application.watchlist.WatchFalls;
import com.aresstack.aitrader.application.watchlist.WatchHint;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.ideas.Dislike;
import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.IdeaBoard;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.PriceLevels;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import com.aresstack.aitrader.domain.ideas.WatchIdea;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackCase;
import com.aresstack.aitrader.domain.pullback.PullbackDrop;
import com.aresstack.aitrader.domain.pullback.PullbackMark;
import com.aresstack.aitrader.domain.pullback.PullbackReview;
import com.aresstack.aitrader.domain.pullback.PullbackSpan;
import com.aresstack.aitrader.domain.pullback.PullbackStock;
import com.aresstack.aitrader.domain.pullback.PullbackUniverse;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

import static com.aresstack.aitrader.application.watchlist.smart.Invented.BERLIN;
import static com.aresstack.aitrader.application.watchlist.smart.Invented.CLOCK;
import static com.aresstack.aitrader.application.watchlist.smart.Invented.NOW;
import static com.aresstack.aitrader.application.watchlist.smart.Invented.entry;
import static com.aresstack.aitrader.application.watchlist.smart.Invented.grouped;
import static com.aresstack.aitrader.application.watchlist.smart.Invented.isin;
import static com.aresstack.aitrader.application.watchlist.smart.Invented.listing;
import static org.junit.jupiter.api.Assertions.assertEquals;

class IdeasListTest {
    private static final LocalDate TODAY = LocalDate.ofInstant(NOW, BERLIN);

    /** A radar that tells what the test hands it, and counts who follows which stocks. */
    private static final class Radar implements PullbackRadar {
        private final List<String> followed = new ArrayList<>();
        private Consumer<PullbackList> listener = list -> { };

        @Override public PullbackList list(PullbackUniverse universe, PullbackSpan span, int limit) {
            throw new AssertionError("a list on screen never asks for a single answer");
        }

        @Override public PullbackList await(PullbackUniverse universe, PullbackSpan span, int limit, Duration patience) {
            throw new AssertionError("a list on screen never waits");
        }

        @Override public Subscription follow(PullbackUniverse universe, PullbackSpan span, int limit, Consumer<PullbackList> told) {
            followed.add(universe.id());
            listener = told;
            return () -> followed.remove(universe.id());
        }

        @Override public Optional<PullbackCase> explain(Instrument instrument, PullbackSpan span) {
            return Optional.empty();
        }

        @Override public Map<PullbackSpan, Double> changes(Instrument instrument) {
            return Map.of();
        }

        @Override public Subscription examine(Instrument instrument, PullbackSpan span, Consumer<PullbackCase> told, Consumer<String> nothing) {
            return () -> { };
        }

        @Override public void mark(Pullback pullback, PullbackMark.Kind kind) {
        }

        @Override public List<PullbackReview> reviews() {
            return List.of();
        }

        void tell(PullbackUniverse universe, Pullback... rows) {
            listener.accept(new PullbackList(universe, PullbackSpan.WEEK, List.of(rows), rows.length,
                    new PullbackList.Progress(PullbackList.State.READY, 60, 60, 0, 0, ""), "Demo-Index", -0.4, TODAY, NOW));
        }
    }

    private static Pullback fall(String letter, double percent) {
        Instrument stock = new Instrument("id-" + letter, "Demo " + letter, "NNM", "USD", isin(letter), "", null, List.of());
        return new Pullback(new PullbackStock(isin(letter), "Demo " + letter, stock, listing(letter, "NNM"), "", "us"), PullbackSpan.WEEK,
                new PullbackDrop(percent, 100 + percent, null, 100, TODAY.minusDays(7), TODAY, TODAY, percent), List.of(), null, null, null, null, null, null, null);
    }

    private static IdeaSecurity security(String letter) {
        return new IdeaSecurity(isin(letter), "id-" + letter, "DEM" + letter, "Demo " + letter, "USD", "us", "");
    }

    private static IdeaEntry idea(String letter) {
        return IdeaEntry.open(new TradeIdea("idea-" + letter, security(letter), Horizon.DAYS, NOW, TODAY, null, PriceLevels.of(100, 95, 112), "",
                List.of(new IdeaReason("test", ReasonOrigin.CHART, "Rücksetzer im Aufwärtstrend", "Tageskurse", 30)), List.of(), "", List.of(), null, List.of("test"),
                TradeIdea.RULES, List.of(), List.of()));
    }

    private static WatchIdea missing(String letter) {
        return new WatchIdea(security(letter), true, new BigDecimal("105"), true, "Steht kurz vor einem Ausbruch", List.of(), null, new BigDecimal("101"), TODAY, List.of("test"), 20);
    }

    private final Radar radar = new Radar();
    private PullbackUniverse universe = PullbackUniverse.GERMANY;
    private IdeaBoard board = IdeaBoard.empty();
    private final List<Runnable> heard = new ArrayList<>();
    private final WatchFalls falls = new WatchFalls(radar, () -> universe, CLOCK, Runnable::run);
    private final EntryFinder finder = new EntryFinder(() -> List.of(), security -> Optional.of(entry(security.isin().substring(11))), EntryFinder.Store.inMemory(), CLOCK,
            Runnable::run, Duration.ZERO);
    private final IdeasList list = new IdeasList(() -> board, listener -> {
        heard.add(listener);
        return () -> heard.remove(listener);
    }, falls, finder);

    @Test void ideasStandBeforeWhatStillWaitsAndBeforeFallenStocks() {
        assertEquals("Ideen und gefallene Aktien werden gesucht …", list.nothing());
        assertEquals(List.of(), radar.followed, "the radar rests while nobody looks at the list");
        try (var window = list.follow(() -> { })) {
            assertEquals(List.of("de"), radar.followed);
            board = new IdeaBoard(NOW, TODAY, List.of(idea("A"), idea("B").aside(Dislike.values()[0], NOW)), List.of(), List.of(missing("C")), List.of(), 60, 3, List.of());
            List.copyOf(heard).forEach(Runnable::run);
            radar.tell(PullbackUniverse.GERMANY, fall("D", -9), fall("A", -8), fall("E", -0.4));
            assertEquals(List.of("[Kaufideen]", "Demo A", "[Fehlt noch ein Schritt]", "Demo C", "[Rücksetzer]", "Demo D"), grouped(list),
                    "what the user put aside is gone, and what is an idea already does not come twice");
            assertEquals(List.of(Set.of(WatchHint.Symbol.IDEA), Set.of(WatchHint.Symbol.IDEA), Set.of(WatchHint.Symbol.PULLBACK)),
                    list.entries().stream().map(list::reasons).toList(), "each says why it stands in its group");
        }
        assertEquals(List.of(), radar.followed);
        assertEquals(List.of(), heard);
        assertEquals(1, falls.best().stream().filter(row -> row.isin().equals(isin("D"))).count(), "what is known explains rows until the evening is over");
    }

    @Test void withTheOpeningInNewYorkTheRadarTurnsThere() {
        try (var window = list.follow(() -> { })) {
            universe = PullbackUniverse.USA;
            radar.tell(PullbackUniverse.GERMANY, fall("D", -9));
            assertEquals(List.of("us"), radar.followed);
            radar.tell(PullbackUniverse.USA, fall("F", -7));
            assertEquals(List.of("[Rücksetzer]", "Demo F"), grouped(list));
        }
        assertEquals(List.of(), radar.followed);
    }

    @Test void aQuietDayIsSaidAsSuch() {
        board = new IdeaBoard(NOW, TODAY, List.of(), List.of(), List.of(), List.of(), 60, 0, List.of());
        try (var window = list.follow(() -> { })) {
            radar.tell(PullbackUniverse.GERMANY);
            assertEquals("Gerade drängt sich nichts auf.", list.nothing());
        }
    }
}
