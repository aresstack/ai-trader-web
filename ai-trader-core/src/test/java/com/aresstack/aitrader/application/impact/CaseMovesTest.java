package com.aresstack.aitrader.application.impact;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CaseMovesTest {
    private static final Instant NOW = Instant.parse("2026-12-22T21:30:00Z");
    /** Friday 18 December, half past ten in the evening in Berlin: New York has just closed. */
    private static final Instant FRIDAY_NIGHT = Instant.parse("2026-12-18T21:30:00Z");

    private final Map<String, double[]> after = new HashMap<>();
    private final Companies companies = new Companies(List.of(
            row("XX01", "Gefallen", "halbleiter"), row("XX02", "Ruhig", "halbleiter"), row("XX03", "Mitläufer", "halbleiter"),
            row("XX04", "Gestiegen", "oelgas"), row("XX05", "Bank Eins", "banken"), row("XX06", "Bank Zwei", "banken"),
            row("XX07", "Ohne Kurs", "banken")), Industries.bundled());

    private static String[] row(String isin, String name, String industry) {
        return new String[]{isin, name, industry, "US", "US", "2", ""};
    }

    /** A quiet share: 100 on every day before the event, then the given closes on the sessions after it. */
    private Optional<CasePrices.Closes> closes(Company company) {
        double[] moved = after.get(company.isin());
        if (moved == null) return Optional.empty();
        List<Long> days = new ArrayList<>();
        List<Double> closes = new ArrayList<>();
        for (LocalDate day = LocalDate.of(2026, 9, 1); !day.isAfter(LocalDate.of(2026, 12, 18)); day = day.plusDays(1)) {
            if (day.getDayOfWeek().compareTo(DayOfWeek.FRIDAY) > 0) continue;
            days.add(day.toEpochDay());
            closes.add(100.0);
        }
        for (int i = 0; i < moved.length; i++) {
            days.add(LocalDate.of(2026, 12, 21 + i).toEpochDay());
            closes.add(moved[i]);
        }
        return Optional.of(new CasePrices.Closes("USD", days.stream().mapToLong(Long::longValue).toArray(),
                closes.stream().mapToDouble(Double::doubleValue).toArray()));
    }

    private CaseMoves.Move move(Instant since, String isin, Effect expected) {
        CaseMoves moves = new CaseMoves(this::closes, companies, Clock.fixed(NOW, ZoneOffset.UTC));
        return moves.since(since, List.of()).of(companies.find(isin).orElseThrow(), expected);
    }

    @Test
    void aFallBeyondTheMarketCountsAsPricedIn() {
        after.put("XX01", new double[]{96, 90});
        after.put("XX02", new double[]{100, 100});
        after.put("XX03", new double[]{100, 99});
        after.put("XX04", new double[]{104, 108});
        after.put("XX05", new double[]{100, 100.5});
        after.put("XX06", new double[]{100, 101.5});

        CaseMoves.Move fallen = move(FRIDAY_NIGHT, "XX01", Effect.HURTS);

        assertEquals(LocalDate.of(2026, 12, 18), fallen.from());
        assertEquals(-10, fallen.percent(), 1e-9);
        assertEquals(-6.25, fallen.today(), 1e-9);
        assertEquals(-0.5, fallen.industry().percent(), 1e-9, "the other two of its industry");
        assertEquals(2, fallen.industry().count());
        assertEquals(-1.0 / 6, fallen.market().percent(), 1e-9);
        assertEquals(CaseMoves.Verdict.MOVED, fallen.verdict());
        assertEquals("schon gefallen", fallen.verdict().text(Effect.HURTS));
        assertEquals(CaseMoves.Verdict.AGAINST, move(FRIDAY_NIGHT, "XX01", Effect.HELPS).verdict());
        assertEquals(CaseMoves.Verdict.WORSE, move(FRIDAY_NIGHT, "XX01", Effect.MIXED).verdict());
        assertEquals(CaseMoves.Verdict.MOVED, move(FRIDAY_NIGHT, "XX04", Effect.HELPS).verdict());
        assertEquals("kaum bewegt", move(FRIDAY_NIGHT, "XX05", Effect.HURTS).verdict().text(Effect.HURTS));
    }

    @Test
    void aShareThatStandsStillWhileItsIndustryFellLagsBehind() {
        after.put("XX01", new double[]{90, 88});
        after.put("XX02", new double[]{100, 100});
        after.put("XX03", new double[]{91, 90});
        after.put("XX04", new double[]{100, 104});
        after.put("XX05", new double[]{101, 101.5});
        after.put("XX06", new double[]{102, 103});

        CaseMoves.Move waiting = move(FRIDAY_NIGHT, "XX02", Effect.HURTS);

        assertEquals(-11, waiting.industry().percent(), 1e-9);
        assertEquals(CaseMoves.Verdict.AGAINST, waiting.verdict(), "better than a falling market is a move of its own");
        after.put("XX04", new double[]{100, 112});
        after.put("XX06", new double[]{102, 107});
        assertEquals(CaseMoves.Verdict.LAGS, move(FRIDAY_NIGHT, "XX02", Effect.HURTS).verdict());
    }

    @Test
    void beforeTheNextOpeningNothingCanBePricedIn() {
        after.put("XX01", new double[]{96});

        CaseMoves.Move evening = move(Instant.parse("2026-12-21T21:30:00Z"), "XX01", Effect.HURTS);

        assertNull(evening.percent());
        assertEquals(CaseMoves.Verdict.WAITING, evening.verdict());
    }

    @Test
    void anEventDuringTheSessionCountsFromTheCloseBefore() {
        after.put("XX01", new double[]{96, 90});

        assertEquals(LocalDate.of(2026, 12, 18), move(Instant.parse("2026-12-21T16:00:00Z"), "XX01", Effect.HURTS).from());
        assertEquals(LocalDate.of(2026, 12, 21), move(Instant.parse("2026-12-21T21:30:00Z"), "XX01", Effect.HURTS).from());
        assertEquals(LocalDate.of(2026, 12, 18), move(Instant.parse("2026-12-20T12:00:00Z"), "XX01", Effect.HURTS).from(), "a Sunday");
    }

    @Test
    void aShareWithoutStoredPricesSaysSo() {
        after.put("XX01", new double[]{96, 90});
        CaseMoves moves = new CaseMoves(this::closes, companies, Clock.fixed(NOW, ZoneOffset.UTC));
        CaseMoves.Reaction reaction = moves.since(FRIDAY_NIGHT, List.of());

        assertNull(reaction.of(companies.find("XX07").orElseThrow(), Effect.HURTS));
        assertNull(reaction.average(companies.in("banken")).percent());
        assertEquals(1, reaction.average(companies.all()).count());

        after.put("XX07", new double[]{100, 101});
        moves.changed(List.of("XX07"));
        assertTrue(moves.since(FRIDAY_NIGHT, List.of()).of(companies.find("XX07").orElseThrow(), Effect.HURTS).percent() > 0);
    }
}
