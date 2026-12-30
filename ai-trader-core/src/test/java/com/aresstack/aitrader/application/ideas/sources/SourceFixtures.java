package com.aresstack.aitrader.application.ideas.sources;

import com.aresstack.aitrader.application.briefing.BriefingFacts;
import com.aresstack.aitrader.application.briefing.StockBriefing;
import com.aresstack.aitrader.application.briefing.Subject;
import com.aresstack.aitrader.application.ideas.Candidate;
import com.aresstack.aitrader.application.ideas.IdeaFixtures;
import com.aresstack.aitrader.application.ideas.IdeaPreferences;
import com.aresstack.aitrader.application.ideas.IdeaRun;
import com.aresstack.aitrader.application.ideas.IdeaSource;
import com.aresstack.aitrader.application.ideas.IdeaStock;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Invented shares and pages for the tests of the idea sources. */
final class SourceFixtures {
    static final Instant NOW = IdeaFixtures.EVENING;
    static final IdeaSecurity GERMAN = IdeaFixtures.share("1", "Chemie");
    static final IdeaSecurity AMERICAN = new IdeaSecurity("XX0000000099", "demo-us", "DMU", "Demo US Corp", "USD", "us", "Halbleiter");

    private SourceFixtures() {
    }

    static IdeaRun run(List<String> notes) {
        return new IdeaRun(NOW, IdeaPreferences.of(List.of("demo")), notes::add);
    }

    /** Ninety quiet days at 100 up to the day before, then the given closes; the last one is that of today, or yesterday in America. */
    static IdeaStock stock(IdeaSecurity security, double... closes) {
        var days = IdeaFixtures.sessions("us".equals(security.market()) ? IdeaFixtures.TODAY.minusDays(1) : IdeaFixtures.TODAY, 90 + closes.length);
        List<DailyBar> bars = new ArrayList<>();
        for (int i = 0; i < days.size(); i++) {
            double close = i < 90 ? 100 : closes[i - 90];
            bars.add(IdeaFixtures.bar(days.get(i), close, close * 1.01, close * 0.99, close));
        }
        return IdeaStock.of(security, bars, true, NOW);
    }

    static List<Candidate> find(IdeaSource source, IdeaStock... stocks) {
        return find(source, new ArrayList<>(), stocks);
    }

    static List<Candidate> find(IdeaSource source, List<String> notes, IdeaStock... stocks) {
        IdeaSource.Search search = source.begin(run(notes));
        for (IdeaStock stock : stocks) search.look(stock);
        return search.finish();
    }

    /** The page of a share with these facts. */
    static StockBriefing page(IdeaSecurity security, BriefingFacts facts) {
        Instrument share = new Instrument("I-" + security.isin(), security.name(), "", security.currency(), security.isin(), "", null, List.of(), "", "Aktie", "");
        return StockBriefing.of(new Subject(share, null, null, "us".equals(security.market()) ? HomeMarket.US : HomeMarket.GERMANY, share), facts, null, NOW);
    }

    static CompanyPages pages(StockBriefing page) {
        return new CompanyPages(security -> Optional.ofNullable(page));
    }
}
