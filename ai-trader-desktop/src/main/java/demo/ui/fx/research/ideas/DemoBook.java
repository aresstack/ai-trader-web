package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.analysis.ideas.ChartIdeas;
import com.aresstack.aitrader.analysis.ideas.ChartPlanner;
import com.aresstack.aitrader.analysis.ideas.HoldingRules;
import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.ideas.Candidate;
import com.aresstack.aitrader.application.ideas.IdeaFacts;
import com.aresstack.aitrader.application.ideas.IdeaMarkets;
import com.aresstack.aitrader.application.ideas.IdeaPreferences;
import com.aresstack.aitrader.application.ideas.IdeaProducts;
import com.aresstack.aitrader.application.ideas.IdeaProposal;
import com.aresstack.aitrader.application.ideas.IdeaRun;
import com.aresstack.aitrader.application.ideas.IdeaSource;
import com.aresstack.aitrader.application.ideas.IdeaStock;
import com.aresstack.aitrader.application.ideas.IdeaStore;
import com.aresstack.aitrader.application.ideas.InMemoryIdeaStore;
import com.aresstack.aitrader.application.ideas.TradeIdeas;
import com.aresstack.aitrader.application.ideas.sources.CompanySource;
import com.aresstack.aitrader.application.ideas.sources.InsiderSource;
import com.aresstack.aitrader.application.ideas.sources.NewsSource;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.ideas.Dislike;
import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.IdeaDirection;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;
import com.aresstack.aitrader.domain.ideas.RefusedIdea;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Supplier;

/**
 * The idea book of the demonstration: the program's own rules run once more as of days long ago, seeing no price that
 * came later, and every idea is followed to its end. Nothing is picked, so it shows losses as well as gains, the way a
 * real book does.
 */
final class DemoBook {
    private static final int FIRST_WEEK = 34, LAST_WEEK = 5;
    /** So many bars are needed before the first of those days for a rule to say anything. */
    private static final int ENOUGH_BARS = 500;

    private static final String BASIS = "Erfunden für die Demo";

    /** What an advisor adds to what the rules see in the chart. */
    private record Word(String advisor, ReasonOrigin origin, String text) {
    }

    private static final List<Word> WORDS = List.of(
            new Word(Advisor.RESEARCH, ReasonOrigin.COMPANY, "Der Umsatz wächst seit drei Jahren schneller als die Kosten."),
            new Word(Advisor.POLITICS, ReasonOrigin.NEWS, "Ein Förderprogramm für die Branche ist auf dem Weg durch das Parlament."),
            new Word(Advisor.TRADE, ReasonOrigin.SECTOR, "Die ganze Branche läuft seit Wochen besser als der Markt."));

    /** What the sources that need more than prices might have known about some shares in some weeks. */
    private record Told(String id, ReasonOrigin origin, String text, int points) implements IdeaSource {
        @Override public String name() {
            return id;
        }

        @Override public String description() {
            return "";
        }

        @Override public Stage stage() {
            return Stage.NARROW;
        }

        @Override public Search begin(IdeaRun run) {
            List<Candidate> found = new ArrayList<>();
            return new Search() {
                @Override public void look(IdeaStock stock) {
                    if (Math.floorMod((id + stock.security().key() + run.now()).hashCode(), 4) != 0) return;
                    found.add(Candidate.support(id, stock.security(), IdeaDirection.RISING).because(new IdeaReason(id, origin, text, BASIS, points)).build());
                }

                @Override public List<Candidate> finish() {
                    return found;
                }
            };
        }
    }

    private static final List<IdeaSource> TOLD = List.of(
            new Told(CompanySource.ID, ReasonOrigin.COMPANY, "Der Gewinn je Aktie lag im letzten Quartal über der Schätzung.", 10),
            new Told(InsiderSource.ID, ReasonOrigin.COMPANY, "2 Mitglieder der Führung haben eigene Aktien gekauft.", 16),
            new Told(NewsSource.ID, ReasonOrigin.NEWS, "Die Meldungen der letzten Tage klingen zuversichtlich.", 8));

    private final IdeaStore store;
    private final IdeaMarkets markets;
    private final IdeaFacts facts;
    private final Supplier<IdeaPreferences> preferences;
    private final Clock clock;
    /** The book of a demonstration that ran before stays as it is. */
    private final boolean first;

    DemoBook(IdeaStore store, IdeaMarkets markets, IdeaFacts facts, Supplier<IdeaPreferences> preferences, Clock clock) {
        this.store = store;
        this.markets = markets;
        this.facts = facts;
        this.preferences = preferences;
        this.clock = clock;
        this.first = store.entries().isEmpty();
    }

    /** Fills a new book as soon as the prices are there. Returns whether there is nothing left to do. */
    boolean fill() {
        if (!first) return true;
        IdeaPreferences now = preferences.get();
        // Without the watchlists, so that the book is the same for everybody.
        IdeaPreferences wanted = new IdeaPreferences(now.markets(), false, now.horizons(), now.product(), now.falling());
        Past past = new Past(markets, markets.securities(wanted));
        if (!past.complete()) return false;
        InMemoryIdeaStore written = new InMemoryIdeaStore();
        Then then = new Then(clock.instant());
        List<IdeaSource> sources = new ArrayList<>(ChartIdeas.sources(past));
        sources.addAll(TOLD);
        TradeIdeas ideas = new TradeIdeas(new TradeIdeas.Parts(then, written, past, new Rates(facts), new ChartPlanner(), new HoldingRules(), sources,
                IdeaProducts.none(), () -> wanted, List::of, IdeaAuthors::name));
        for (int week = FIRST_WEEK; week >= LAST_WEEK; week--) {
            then.weeksAgo(week);
            past.until(then.instant());
            ideas.refresh();
            if (week % 2 == 0) propose(ideas, WORDS.get(week / 2 % WORDS.size()));
        }
        then.weeksAgo(0);
        past.until(then.instant());
        ideas.book().follow(past, facts);
        // What still runs is left out: the ideas of today are found by the rules of today.
        List<IdeaEntry> ended = written.entries().stream().filter(entry -> !entry.open()).toList();
        for (int i = 0; i < ended.size(); i++) {
            IdeaEntry entry = ended.get(i);
            store.add(i % 9 == 4 ? entry.aside(Dislike.NOT_NOW, entry.idea().createdAt().plus(Duration.ofHours(3))) : entry);
        }
        return true;
    }

    /** An advisor knows more about a share the rules alone did not dare to propose. */
    private static void propose(TradeIdeas ideas, Word word) {
        for (RefusedIdea refused : ideas.board().refused()) {
            IdeaReason reason = new IdeaReason(IdeaProposal.SOURCE, word.origin(), word.text(), BASIS, 20);
            if (ideas.propose(new IdeaProposal(word.advisor(), refused.security(), IdeaDirection.RISING, Horizon.WEEKS, null, null, List.of(reason), List.of(), "")).accepted()) return;
        }
    }

    /** A clock that stands at one of those days. */
    private static final class Then extends Clock {
        private final Instant now;
        private Instant instant;

        Then(Instant now) {
            this.now = now;
            this.instant = now;
        }

        void weeksAgo(int weeks) {
            instant = now.minus(Duration.ofDays(7L * weeks));
        }

        @Override public Instant instant() {
            return instant;
        }

        @Override public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override public Clock withZone(ZoneId zone) {
            return this;
        }
    }

    /** What money is worth; nobody knows what else was said on those days. */
    private record Rates(IdeaFacts facts) implements IdeaFacts {
        @Override public OptionalDouble euros(String currency) {
            return facts.euros(currency);
        }

        @Override public OptionalDouble rate(String currency, int days) {
            return facts.rate(currency, days);
        }
    }

    /** The prices as they were known on one of those days. */
    private static final class Past implements IdeaMarkets {
        private final IdeaMarkets all;
        private final Map<IdeaSecurity, Bars> bars = new HashMap<>();
        private final Map<String, List<DailyBar>> indexes = new HashMap<>();
        private final int wanted;
        private final List<IdeaSecurity> securities = new ArrayList<>();
        private LocalDate day = LocalDate.MAX;

        Past(IdeaMarkets all, List<IdeaSecurity> wanted) {
            this.all = all;
            this.wanted = wanted.size();
            for (IdeaSecurity security : wanted) {
                all.bars(security).filter(known -> known.days().size() >= ENOUGH_BARS).ifPresent(known -> {
                    securities.add(security);
                    bars.put(security, known);
                });
            }
        }

        boolean complete() {
            return !securities.isEmpty() && securities.size() == wanted;
        }

        /** Nothing of the day itself, because its last price was not known yet. */
        void until(Instant instant) {
            day = LocalDate.ofInstant(instant, ZoneOffset.UTC);
        }

        private List<DailyBar> cut(List<DailyBar> whole) {
            int end = whole.size();
            while (end > 0 && !whole.get(end - 1).session().isBefore(day)) end--;
            return whole.subList(0, end);
        }

        @Override public List<Market> choices() {
            return all.choices();
        }

        @Override public List<IdeaSecurity> securities(IdeaPreferences preferences) {
            return securities;
        }

        @Override public Optional<Bars> bars(IdeaSecurity security) {
            return Optional.ofNullable(bars.get(security)).map(whole -> new Bars(cut(whole.days()), whole.homeVolume()));
        }

        @Override public List<DailyBar> index(String homeMarket) {
            return cut(indexes.computeIfAbsent(homeMarket, all::index));
        }

        @Override public String indexName(String homeMarket) {
            return all.indexName(homeMarket);
        }
    }
}
