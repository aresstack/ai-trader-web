package com.aresstack.aitrader.application.impact;

import com.aresstack.aitrader.application.impact.WorldImpact.Since;
import com.aresstack.aitrader.application.world.CaseFixture;
import com.aresstack.aitrader.application.world.WorldCases;
import com.aresstack.aitrader.domain.world.WorldCase;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** The moments prices can be compared with: when it began, when most was reported, and round spans. */
class WorldImpactTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

    private static WorldImpact impact(Instant now, String... lines) {
        return impact(now, company -> Optional.empty(), lines);
    }

    private static WorldImpact impact(Instant now, CasePrices prices, String... lines) {
        WorldCases cases = CaseFixture.cases(com.aresstack.aitrader.application.world.CaseArchive.none(), now, CaseFixture.headlines(lines));
        Companies companies = Companies.bundled(Industries.bundled());
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        return new WorldImpact(cases, new ImpactChain(ImpactRules.bundled(), companies, cases.countries(), isin -> List.of()),
                new CaseMoves(prices, companies, clock), List::of, words -> Optional.empty(), some -> { }, clock, BERLIN);
    }

    private static List<Since> moments(Instant now, String... lines) {
        WorldImpact impact = impact(now, lines);
        WorldCase oil = impact.cases().read().cases().get(0);
        return impact.moments(oil);
    }

    @Test void anEventOffersItsBeginningItsPeakAndRoundSpans() {
        List<Since> moments = moments(CaseFixture.NOW,
                "2026-12-20T07:00:00Z | Reuters | Oil prices climb as supply fears grow",
                "2026-12-28T07:00:00Z | Reuters | Oil prices climb again",
                "2026-12-28T09:00:00Z | AP | Crude oil rallies to a yearly high",
                "2026-12-28T11:00:00Z | dpa-AFX | Ölpreise steigen weiter");

        assertEquals(List.of("begin", "peak", "week", "month"), moments.stream().map(Since::id).toList());
        assertEquals("Beginn (20.12.)", moments.get(0).label());
        assertEquals(Instant.parse("2026-12-20T07:00:00Z"), moments.get(0).time());
        assertEquals("meiste Meldungen (28.12.)", moments.get(1).label());
    }

    /** A question asked at nine and at noon is the same question, so its answer need not be worked out again. */
    @Test void aSpanOfAWeekStaysTheSameAllDay() {
        String oil = "2026-12-20T07:00:00Z | Reuters | Oil prices climb as supply fears grow";
        Since morning = moments(Instant.parse("2026-12-29T08:00:00Z"), oil).stream().filter(since -> since.id().equals("week")).findFirst().orElseThrow();
        Since evening = moments(Instant.parse("2026-12-29T21:00:00Z"), oil).stream().filter(since -> since.id().equals("week")).findFirst().orElseThrow();

        assertEquals(morning, evening);
        // From the close of the day a week ago: the 23rd counts as the first day of seven.
        assertEquals(Instant.parse("2026-12-22T23:00:00Z"), morning.time());
    }

    /** The program collects prices by itself all the time; a share asked for must not wait until it says so. */
    @Test void pricesSomebodyElseHasStoredMeanwhileAreSeenForTheSharesAskedFor() {
        Map<String, CasePrices.Closes> stored = new HashMap<>();
        WorldImpact impact = impact(CaseFixture.NOW, company -> Optional.ofNullable(stored.get(company.isin())),
                "2026-12-22T07:00:00Z | Reuters | Oil prices climb as supply fears grow");
        Company delta = impact.companies().find("US2473617023").orElseThrow();
        Instant since = Instant.parse("2026-12-22T07:00:00Z");
        assertNull(impact.reaction(since).of(delta, Effect.HURTS));

        long friday = LocalDate.of(2026, 12, 18).toEpochDay(), monday = LocalDate.of(2026, 12, 21).toEpochDay(), later = LocalDate.of(2026, 12, 28).toEpochDay();
        stored.put(delta.isin(), new CasePrices.Closes("USD", new long[] {friday, monday, later}, new double[] {50, 50, 45}));
        assertEquals(-10, impact.reaction(since, List.of(delta)).of(delta, Effect.HURTS).percent(), 1e-9);
    }
}
