package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.application.briefing.BriefingFacts;
import com.aresstack.aitrader.application.briefing.StockBriefings;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.DemoDesk;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/** Notes for a test what the sources are asked about a company from now on, whichever window wants to know it. */
public final class Questions implements AutoCloseable {
    private static final Set<BriefingFacts.Part<?>> PARTS = Set.of(BriefingFacts.COMPANY, BriefingFacts.ANALYSTS, BriefingFacts.PRICES, BriefingFacts.MARKET, BriefingFacts.CALENDAR);

    private final List<String> asked = new CopyOnWriteArrayList<>();
    private final Subscription listening;

    private Questions(StockBriefings briefings, StockBriefings.Known page) {
        listening = briefings.watch(page.subject(), Set.of(), (subject, facts) -> {
            for (BriefingFacts.Part<?> part : PARTS) if (facts.fact(part).loading()) asked.add(part.label());
        });
    }

    /** Begins once everything a window shows about the company has been read. */
    public static Questions about(DemoDesk desk, Instrument company) throws Exception {
        StockBriefings briefings = briefings(desk);
        DemoDesk.await("a window about " + company.name() + " with all it needs", () -> page(briefings, company) != null
                && PARTS.stream().noneMatch(part -> page(briefings, company).facts().fact(part).loading()));
        return new Questions(briefings, page(briefings, company));
    }

    /** Whether any window still looks at the company. */
    public static boolean watched(DemoDesk desk, Instrument company) {
        return page(briefings(desk), company) != null;
    }

    private static StockBriefings briefings(DemoDesk desk) {
        return desk.services().find(BriefingDesk.class).orElseThrow().briefings();
    }

    private static StockBriefings.Known page(StockBriefings briefings, Instrument company) {
        return briefings.watched().stream().filter(known -> known.subject().instrument().id().equals(company.id())).findFirst().orElse(null);
    }

    /** What was asked, by the names of the parts. */
    public List<String> asked() {
        return List.copyOf(asked);
    }

    @Override public void close() {
        listening.close();
    }
}
