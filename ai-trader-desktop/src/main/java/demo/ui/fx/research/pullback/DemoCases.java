package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.adapter.demo.app.DemoSetbacks;
import com.aresstack.aitrader.adapter.demo.app.DemoStockFigures;
import com.aresstack.aitrader.application.pullback.CauseCandidate;
import com.aresstack.aitrader.application.pullback.CauseSource;
import com.aresstack.aitrader.application.pullback.CauseSources;
import com.aresstack.aitrader.application.pullback.PullbackCompanies;
import com.aresstack.aitrader.application.pullback.PullbackText;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.pullback.CauseKind;
import com.aresstack.aitrader.domain.pullback.CauseReport;
import com.aresstack.aitrader.domain.pullback.PullbackFacts;
import com.aresstack.aitrader.domain.pullback.PullbackStock;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** The invented reasons, dividends and report days of the demo mode, told to the radar like those of a real source. */
final class DemoCases {
    private static final String NEWS = "Demo-Nachrichten", DATES = "Demo-Termine";
    private static final ZoneId GERMANY = ZoneId.of("Europe/Berlin");
    private static final int DAYS_AHEAD = 100;

    private DemoCases() {
    }

    /** Why the invented shares fell; a report opens inside the program like one of the broker's. */
    static CauseSource stories(Clock clock) {
        DemoSetbacks setbacks = new DemoSetbacks(clock);
        return new CauseSource() {
            @Override public String name() {
                return NEWS;
            }

            @Override public Effort effort() {
                return Effort.NONE;
            }

            @Override public Answer reports(PullbackStock stock, Instant from, Instant until) {
                List<CauseCandidate> found = new ArrayList<>();
                for (DemoSetbacks.Story story : setbacks.about(stock.isin(), from, until)) {
                    found.add(CauseCandidate.headline(CauseReport.at(CauseSources.BROKER + story.id(), story.headline(), NEWS, story.at(), GERMANY, "", "de", true)));
                }
                for (DemoSetbacks.ExDay day : DemoSetbacks.dividends(stock.isin(), from.atZone(GERMANY).toLocalDate(), until.atZone(GERMANY).toLocalDate())) {
                    String amount = PullbackText.price(day.amount(), stock.currency()) + " je Aktie";
                    found.add(new CauseCandidate(new CauseReport("demo-dividend:" + stock.isin() + ":" + day.day(), "Ex-Tag der Dividende: " + amount, DATES, day.day(), null,
                            MarketPhase.BEFORE_OPEN, "", "de", true), CauseKind.DIVIDEND, "Dividendenabschlag " + amount));
                }
                return Answer.of(found);
            }
        };
    }

    /** What the program knows about a company anyway, with the dividends and report days of the invented market. */
    static PullbackCompanies companies(PullbackCompanies known, Clock clock) {
        return new PullbackCompanies() {
            private LocalDate asked;
            private Map<String, LocalDate> reports = Map.of();

            @Override public List<ExDividend> dividends(PullbackStock stock, LocalDate from, LocalDate to) {
                List<ExDividend> found = new ArrayList<>(known.dividends(stock, from, to));
                for (DemoSetbacks.ExDay day : DemoSetbacks.dividends(stock.isin(), from, to)) found.add(new ExDividend(day.day(), day.amount(), stock.currency(), DATES, ""));
                return found;
            }

            @Override public PullbackFacts facts(PullbackStock stock, boolean thorough) {
                PullbackFacts facts = known.facts(stock, thorough);
                LocalDate day = facts.nextReport() != null ? null : reports().get(stock.isin());
                return day == null ? facts : facts.reporting(day, true);
            }

            private synchronized Map<String, LocalDate> reports() {
                LocalDate today = LocalDate.now(clock);
                if (!today.equals(asked)) {
                    // Whoever reported today has nothing to report any more.
                    reports = DemoStockFigures.reports(today.plusDays(1), today.plusDays(DAYS_AHEAD));
                    asked = today;
                }
                return reports;
            }
        };
    }
}
