package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.IndexDirectory;
import com.aresstack.aitrader.application.MarketMap;
import com.aresstack.aitrader.application.briefing.BriefingSources;
import com.aresstack.aitrader.application.briefing.CompanyDirectory;
import com.aresstack.aitrader.application.briefing.StockBriefing;
import com.aresstack.aitrader.application.briefing.StockBriefings;
import com.aresstack.aitrader.application.briefing.Subject;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.ideas.sources.CompanyPages;
import com.aresstack.aitrader.application.world.LeadIndexes;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import demo.ui.fx.research.ResearchSetup;

import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * Reads the pages of "Aktie auf einen Blick" for the few shares that stand out. Uses the loader of that window when it
 * offers one, so that nothing is asked twice, and else an own one on the same sources.
 */
final class CompanyReader implements CompanyPages.Reader, AutoCloseable {
    /** What has not come by then is missing in this run. */
    private static final Duration PATIENCE = Duration.ofSeconds(20);

    private final ResearchSetup setup;
    private final IdeaInstruments instruments;
    private final Supplier<MarketMap> map;
    private final Clock clock;
    private StockBriefings own;

    CompanyReader(ResearchSetup setup, IdeaInstruments instruments) {
        this.setup = setup;
        this.instruments = instruments;
        this.clock = setup.environment().clock();
        this.map = map(setup.context().indices());
    }

    /** The collected index members, put together again only after they have changed. */
    private static Supplier<MarketMap> map(IndexDirectory directory) {
        if (directory == null) return MarketMap::empty;
        AtomicReference<MarketMap> known = new AtomicReference<>();
        directory.observe(event -> known.set(null));
        return () -> {
            MarketMap value = known.get();
            if (value == null) {
                value = MarketMap.of(directory.catalog(), directory::composition);
                known.set(value);
            }
            return value;
        };
    }

    @Override public Optional<StockBriefing> read(IdeaSecurity security) {
        IdeaInstruments.Found found = instruments.find(security);
        StockBriefings.Known known = briefings().complete(Subject.of(found.instrument(), found.listing(), map.get()), PATIENCE);
        CurrencyRates rates = setup.services().findOr(CurrencyRates.class, CurrencyRates.none());
        return Optional.of(StockBriefing.of(known.subject(), known.facts(), null, clock.instant(), rates));
    }

    private synchronized StockBriefings briefings() {
        Optional<StockBriefings> shared = setup.services().find(StockBriefings.class);
        if (shared.isPresent()) return shared.get();
        if (own == null) {
            own = new StockBriefings(clock, map);
            // A share has no product state, so nobody has to read one.
            new BriefingSources(clock, setup.context().overview(), setup.context().news(), setup.context().securityInfo(), map, CompanyDirectory.bundled(),
                    LeadIndexes.bundled(), setup.services(), BriefingSources.Headlines.forgetful(), instrument -> null).connect(own);
        }
        return own;
    }

    @Override public synchronized void close() {
        if (own != null) own.close();
    }
}
