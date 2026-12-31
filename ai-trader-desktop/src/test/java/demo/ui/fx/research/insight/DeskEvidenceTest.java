package demo.ui.fx.research.insight;

import com.aresstack.aitrader.application.LiveNews;
import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.insight.Evidence;
import com.aresstack.aitrader.application.news.story.NewsDesk;
import com.aresstack.aitrader.application.port.SecurityInfoPort;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.insight.Hypothesis;
import demo.ui.fx.informer.JsonSecurityInfoStore;
import demo.ui.fx.research.news.NewsDesks;
import demo.ui.fx.workspace.DesktopContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the hypotheses are measured by: only days that are over have a close, and a company nobody has looked at yet is read. */
class DeskEvidenceTest {
    private static final Hypothesis.Security CHIP = new Hypothesis.Security("DEMO00000001", "", "Demo Chip AG");

    @TempDir Path home;
    /** A Wednesday, one o'clock in Frankfurt. */
    private Instant now = Instant.parse("2026-03-04T12:00:00Z"), read = now;
    private Duration tooOld = Duration.ofDays(7);
    private volatile boolean answers = true;
    private int asked;
    private NewsDesk desk;
    private final Clock clock = new Clock() {
        @Override public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override public Instant instant() {
            return now;
        }
    };

    private Evidence evidence() {
        ResearchServices services = new ResearchServices();
        if (desk != null) services.provide(NewsDesk.class, desk);
        services.provide(DailyHistory.class, (isin, name, market, sessions) -> Optional.of(new DailySeries(isin, "demo-chip", "DCH", name, "", new Listing(new ListingId("demo-chip-etr"), "demo-chip", "ETR", "Xetra", "EUR", BigDecimal.ONE), true,
                LocalDate.of(2026, 3, 2), Stream.of("2026-03-02", "2026-03-03", "2026-03-04").map(day -> new DailyBar(LocalDate.parse(day), null, null, null, new BigDecimal(day.substring(8)), BigDecimal.TEN)).toList(), read)));
        SecurityInformation companies = new SecurityInformation(new SecurityInfoPort() {
            @Override public SecurityFundamentals collectFundamentals(String isin) {
                asked++;
                if (!answers) throw new IllegalStateException("Die Seite antwortet nicht.");
                return new SecurityFundamentals(isin, "", "Demo Chip AG", Instant.now(), "Demo-Informer", "", DataAvailability.AVAILABLE, true, null,
                        List.of(new FundamentalFigure("Umsatz", "2025", new BigDecimal("472"), "Mio. EUR", FundamentalFigure.Kind.HISTORICAL, null)), List.of(), null);
            }

            @Override public AnalystOpinions collectAnalysts(String isin) {
                throw new AssertionError("nobody asked for analysts");
            }
        }, new JsonSecurityInfoStore(home), () -> tooOld);
        return new DeskEvidence(new DesktopContext(null, new LiveNews(List::of), null, null, null, null, null, Runnable::run, null, companies, null), services, clock);
    }

    private static LocalDate newest(Evidence evidence) {
        return evidence.prices(CHIP, 30).orElseThrow().bars().getLast().day();
    }

    @Test void aDayThatIsStillRunningHasNoClose() {
        Evidence evidence = evidence();
        assertEquals(LocalDate.of(2026, 3, 3), newest(evidence));
        assertEquals(LocalDate.of(2026, 3, 3), evidence.closed(CHIP).orElseThrow());

        now = Instant.parse("2026-03-04T18:00:00Z");
        assertEquals(LocalDate.of(2026, 3, 4), evidence.closed(CHIP).orElseThrow());
        assertEquals(LocalDate.of(2026, 3, 3), newest(evidence), "what was read at noon is no close in the evening either");
        read = now;
        assertEquals(LocalDate.of(2026, 3, 4), newest(evidence));
    }

    @Test void aCompanyNobodyHasLookedAtIsReadOnceAndAfterAFailureNotAgainAtOnce() {
        Evidence evidence = evidence();
        answers = false;
        assertEquals(Optional.empty(), evidence.fundamentals(CHIP.isin()));
        answers = true;
        assertEquals(Optional.empty(), evidence.fundamentals(CHIP.isin()));
        assertEquals(1, asked, "a page that does not answer is left alone for a while");
        now = now.plus(Duration.ofMinutes(31));
        assertTrue(evidence.fundamentals(CHIP.isin()).orElseThrow().available());
        assertTrue(evidence.fundamentals(CHIP.isin()).isPresent());
        assertEquals(2, asked, "what is there is not read again");
    }

    @Test void aNewsFeedThatFailsIsNotOneThatHasNothingToReport() throws Exception {
        assertEquals("Keine Nachrichtenquelle angebunden.", evidence().headlines(now).note());
        NewsHeadline raised = new NewsHeadline("n1", now.minus(Duration.ofHours(2)), "Demo Chip AG hebt Prognose an", "Agentur", List.of(CHIP.isin()));
        try (NewsDesk read = NewsDesks.of(new LiveNews(() -> {
            if (!answers) throw new IllegalStateException("Es besteht keine Verbindung.");
            return List.of(raised);
        }), clock)) {
            desk = read;
            Evidence evidence = evidence();
            Instant since = now.minus(Duration.ofDays(14));
            assertEquals(new Evidence.Headlines("news", List.of(raised), ""), evidence.headlines(since));

            answers = false;
            CountDownLatch told = new CountDownLatch(1);
            desk.onChange(() -> {
                if (desk.board().sources().getFirst().failed()) told.countDown();
            });
            desk.read();
            assertTrue(told.await(10, TimeUnit.SECONDS));
            Evidence.Headlines later = evidence.headlines(since);
            assertEquals(List.of(raised), later.items(), "what was read stays");
            assertTrue(later.note().startsWith("Zuletzt nicht geantwortet: comdirect (Es besteht keine Verbindung, zuletzt gelesen heute, 12:00)."), later.note());
        }
    }

    @Test void whoWantsToReadCompanyDataByHandIsNotOverruled() {
        tooOld = null;
        assertEquals(Optional.empty(), evidence().fundamentals(CHIP.isin()));
        assertEquals(0, asked);
    }
}
