package com.aresstack.aitrader.application.ideas.sources;

import com.aresstack.aitrader.application.briefing.BriefingFacts;
import com.aresstack.aitrader.application.briefing.NewsRanking;
import com.aresstack.aitrader.application.briefing.StockBriefing;
import com.aresstack.aitrader.application.ideas.Candidate;
import com.aresstack.aitrader.application.ideas.IdeaRun;
import com.aresstack.aitrader.application.ideas.IdeaSource;
import com.aresstack.aitrader.domain.AnalystConsensus;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;
import com.aresstack.aitrader.domain.insider.InsiderRecord;
import com.aresstack.aitrader.domain.insider.InsiderTransaction;
import com.aresstack.aitrader.domain.insider.InsiderTransactionType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The sources that read the page "Aktie auf einen Blick" of the few shares that stand out. */
class PageSourcesTest {
    private static final IdeaSecurity SHARE = SourceFixtures.AMERICAN;

    private static Candidate read(java.util.function.Function<CompanyPages, IdeaSource> source, BriefingFacts facts) {
        List<Candidate> found = SourceFixtures.find(source.apply(SourceFixtures.pages(SourceFixtures.page(SHARE, facts))), SourceFixtures.stock(SHARE, 100));
        return found.isEmpty() ? null : found.getFirst();
    }

    // ---- company

    private static List<FundamentalFigure> years(String label, double... values) {
        List<FundamentalFigure> figures = new ArrayList<>();
        for (int i = 0; i < values.length; i++) {
            figures.add(new FundamentalFigure(label, String.valueOf(2025 - values.length + 1 + i), BigDecimal.valueOf(values[i]), "USD", FundamentalFigure.Kind.HISTORICAL, ""));
        }
        return figures;
    }

    @SafeVarargs private static BriefingFacts company(List<FundamentalFigure>... figures) {
        List<FundamentalFigure> all = new ArrayList<>();
        for (List<FundamentalFigure> part : figures) all.addAll(part);
        return BriefingFacts.none().with(BriefingFacts.COMPANY, List.of(new SecurityFundamentals(SHARE.isin(), "", SHARE.name(), Instant.parse("2026-03-01T10:00:00Z"),
                "Demo", "", DataAvailability.AVAILABLE, false, null, all, List.of(), null)), SourceFixtures.NOW);
    }

    @Test void growingSalesAndProfitsSpeakForTheCompany() {
        Candidate idea = read(CompanySource::new, company(years("Umsatz", 10e9, 12e9, 15e9), years("Jahresüberschuss", 1e9, 1.3e9, 1.7e9)));
        IdeaReason reason = idea.reasons().getFirst();
        assertTrue(reason.text().startsWith("Umsatz und Gewinn wachsen kräftig: Umsatz 15"), reason.text());
        assertTrue(reason.text().endsWith("Geschäftsjahr 2025."), reason.text());
        assertEquals(ReasonOrigin.COMPANY, reason.origin());
        assertEquals(List.of(), idea.objections());
    }

    @Test void aLossIsAnObjection() {
        Candidate idea = read(CompanySource::new, company(years("Umsatz", 1e9, 1.2e9), years("Jahresüberschuss", -2e8, -1.2e8)));
        assertEquals(List.of(), idea.reasons());
        assertTrue(idea.objections().getFirst().text().startsWith("Die Firma macht Verlust, 2025 waren es "), idea.objections().toString());
    }

    @Test void analystsCountWhenTheirTargetIsFarFromThePrice() {
        AnalystConsensus consensus = new AnalystConsensus(12, 4, 2, 18, new BigDecimal("125"), new BigDecimal("140"), new BigDecimal("95"), "USD", LocalDate.of(2026, 2, 20), false);
        BriefingFacts facts = BriefingFacts.none().with(BriefingFacts.ANALYSTS, new AnalystOpinions(SHARE.isin(), "", SourceFixtures.NOW, "Demo", "",
                DataAvailability.AVAILABLE, false, consensus, List.of(), null), SourceFixtures.NOW);
        assertEquals("Analysten: 12 von 18 raten zum Kauf, das mittlere Kursziel liegt 25,0 % über dem Kurs.", read(CompanySource::new, facts).reasons().getFirst().text());
    }

    @Test void anEmptyPageSaysNothing() {
        assertEquals(null, read(CompanySource::new, BriefingFacts.none()));
        assertEquals(null, read(InsiderSource::new, BriefingFacts.none()));
        assertEquals(null, read(NewsSource::new, BriefingFacts.none()));
    }

    // ---- insiders

    private static InsiderRecord trade(String person, InsiderTransactionType type, String day, double shares, boolean derivative) {
        return new InsiderRecord(new InsiderTransaction("F-" + person + day, 1, "DMU", person, "", "Director", type, "", BigDecimal.valueOf(shares), BigDecimal.valueOf(100), null, "USD",
                null, LocalDate.parse(day), Instant.parse(day + "T20:00:00Z"), "https://www.sec.gov/demo/" + person, false, null, derivative), List.of(), null, false);
    }

    private static BriefingFacts insiders(InsiderRecord... records) {
        return BriefingFacts.none().with(BriefingFacts.INSIDERS, List.of(records), SourceFixtures.NOW);
    }

    @Test void severalBuyersAreAGoodSign() {
        Candidate idea = read(InsiderSource::new, insiders(trade("Ada", InsiderTransactionType.PURCHASE, "2026-02-20", 4000, false),
                trade("Bob", InsiderTransactionType.PURCHASE, "2026-03-02", 3000, false), trade("Bob", InsiderTransactionType.PURCHASE, "2026-02-27", 500, false),
                trade("Cem", InsiderTransactionType.GRANT, "2026-03-03", 9000, false), trade("Dora", InsiderTransactionType.PURCHASE, "2025-11-03", 9000, false),
                trade("Emil", InsiderTransactionType.PURCHASE, "2026-03-04", 9000, true)));
        assertEquals("2 Mitglieder der Führung haben eigene Aktien für zusammen 750.000 $ gekauft, zuletzt am 2. März.", idea.reasons().getFirst().text());
        assertEquals(20, idea.points());
        assertEquals("https://www.sec.gov/demo/Bob", idea.reasons().getFirst().link());
    }

    @Test void singleSalesSayNothing() {
        assertEquals(null, read(InsiderSource::new, insiders(trade("Ada", InsiderTransactionType.SALE, "2026-02-20", 4000, false))));
        Candidate many = read(InsiderSource::new, insiders(trade("Ada", InsiderTransactionType.SALE, "2026-02-20", 100, false), trade("Bob", InsiderTransactionType.SALE, "2026-02-20", 100, false),
                trade("Cem", InsiderTransactionType.SALE, "2026-02-20", 100, false), trade("Dora", InsiderTransactionType.SALE, "2026-02-20", 100, false)));
        assertEquals("4 Mitglieder der Führung haben eigene Aktien für zusammen 40.000 $ verkauft, niemand hat gekauft.", many.objections().getFirst().text());
    }

    // ---- news

    private static NewsRanking.Ranked news(String headline, String day) {
        NewsRanking.Topic topic = NewsRanking.topic(headline);
        return new NewsRanking.Ranked(headline, Instant.parse(day + "T15:00:00Z"), headline, "Demo-Agentur", "https://example.org/" + day, true, topic, topic == null ? 1 : topic.weight(), 0);
    }

    private static BriefingFacts news(NewsRanking.Ranked... items) {
        return BriefingFacts.none().with(BriefingFacts.NEWS, List.of(items), SourceFixtures.NOW);
    }

    @Test void clearNewsCountsOnItsSide() {
        Candidate idea = read(NewsSource::new, news(news("Demo US hebt Prognose für das Gesamtjahr an", "2026-03-09"), news("Demo US beats estimates with record revenue", "2026-03-06"),
                news("Demo US ernennt neuen Finanzchef", "2026-03-05"), news("Behörde ermittelt gegen Demo US", "2026-03-04"),
                news("Demo US hebt Prognose an", "2026-01-15")));
        assertEquals(1, idea.reasons().size(), "eine gute Nachricht genügt: " + idea.reasons());
        assertEquals("Gute Nachricht vom 9. März: „Demo US hebt Prognose für das Gesamtjahr an“", idea.reasons().getFirst().text());
        assertEquals(ReasonOrigin.NEWS, idea.reasons().getFirst().origin());
        assertEquals("https://example.org/2026-03-09", idea.reasons().getFirst().link());
        assertEquals("Schlechte Nachricht vom 4. März: „Behörde ermittelt gegen Demo US“", idea.objections().getFirst().text());
    }

    // ---- pages

    @Test void aPageIsReadOncePerRunForAllSources() {
        AtomicInteger read = new AtomicInteger();
        StockBriefing page = SourceFixtures.page(SHARE, insiders(trade("Ada", InsiderTransactionType.PURCHASE, "2026-02-20", 4000, false)));
        CompanyPages pages = new CompanyPages(security -> {
            read.incrementAndGet();
            if (security == SourceFixtures.GERMAN) throw new IllegalStateException("nicht erreichbar");
            return Optional.of(page);
        });
        IdeaRun run = SourceFixtures.run(new ArrayList<>());
        for (IdeaSource source : List.of(new CompanySource(pages), new InsiderSource(pages), new NewsSource(pages))) {
            IdeaSource.Search search = source.begin(run);
            search.look(SourceFixtures.stock(SHARE, 100));
            search.look(SourceFixtures.stock(SourceFixtures.GERMAN, 100));
            assertEquals(source.id().equals(InsiderSource.ID) ? 1 : 0, search.finish().size(), "was nicht lesbar ist, fehlt nur: " + source.name());
        }
        assertEquals(2, read.get(), "eine Seite je Aktie");
        assertEquals(1, SourceFixtures.find(new InsiderSource(pages), SourceFixtures.stock(SHARE, 100)).size());
        assertEquals(3, read.get(), "der nächste Lauf liest neu");
    }
}
