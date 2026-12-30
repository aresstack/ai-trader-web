package com.aresstack.aitrader.analysis.contribution;

import com.aresstack.aitrader.analysis.contribution.ContributionMatrix.Cell;
import com.aresstack.aitrader.analysis.contribution.ContributionMatrix.Unit;
import com.aresstack.aitrader.analysis.contribution.IndexMembershipPort.Membership;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.IndexMember;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Loading for the contribution view: alignment, membership periods, kept series and abandoned requests. */
class IndexContributionsTest {
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private static final Instant START = Instant.parse("2026-03-02T08:00:00Z");
    private static final HistoryRequest REQUEST = new HistoryRequest(LocalDate.of(2026, 3, 1), AggregationPeriod.FIVE_MINUTES);

    /** A clock the test moves by hand. */
    private static final class Hand extends Clock {
        Instant now = START.plus(Duration.ofHours(8));

        @Override public ZoneId getZone() {
            return ZONE;
        }

        @Override public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override public Instant instant() {
            return now;
        }
    }

    private static Candle candle(Instant time, double close) {
        BigDecimal value = BigDecimal.valueOf(close);
        return new Candle(time, value, value, value, value, 0L);
    }

    private static List<Candle> candles(Duration step, double... closes) {
        List<Candle> candles = new ArrayList<>();
        for (int i = 0; i < closes.length; i++) candles.add(candle(START.plus(step.multipliedBy(i)), closes[i]));
        return candles;
    }

    @Test void memberCandlesAreAlignedByTime_andAnIntervalWithoutATradeIsUnchanged() {
        Duration step = Duration.ofMinutes(5);
        List<Candle> index = candles(step, 1_000, 1_010, 1_020, 1_030);
        // The member has no candle for the third interval and one that belongs to no index column.
        List<Candle> member = List.of(candle(START, 50), candle(START.plus(step), 51), candle(START.plus(step.multipliedBy(3)), 52),
                candle(START.plus(Duration.ofHours(5)), 99));
        try (IndexContributions service = new IndexContributions(isin -> List.of(new Membership("M", "Member", "Chemie", null, null)),
                (isin, name, request) -> Optional.of(new MemberPricePort.Prices(member, "Xetra", "EUR", true)),
                (isin, series) -> Optional.of(new IndexWeights(Map.of("M", 0.5), -1, IndexWeights.Quality.PUBLISHED, "Test", null)),
                new Hand(), ZONE)) {
            IndexContributions.Result result = service.load("IX", index, AggregationPeriod.FIVE_MINUTES, REQUEST, () -> false, null).orElseThrow();
            ContributionMatrix.Row row = result.matrix().rows().get(0);
            assertEquals(Cell.VALUE, row.cell(1));
            // Inside the day no candle means no trade: the price stood still, it is not unknown.
            assertEquals(Cell.VALUE, row.cell(2));
            assertEquals(0, row.value(2, Unit.PERCENT), 1e-9);
            assertEquals(Cell.VALUE, row.cell(3));
            assertEquals(1.0 / 51 * 100, row.value(3, Unit.PERCENT), 1e-9);
            assertEquals("Chemie", row.member().group());
            assertEquals("Xetra", row.member().source());
            assertTrue(result.notes().isEmpty(), result.notes().toString());
        }
    }

    @Test void dailyCandlesAreAlignedByTradingDay() {
        // The index day starts at midnight, the share's at the opening of its venue.
        List<Candle> index = List.of(candle(Instant.parse("2026-03-02T23:00:00Z"), 1_000), candle(Instant.parse("2026-03-03T23:00:00Z"), 1_010));
        List<Candle> member = List.of(candle(Instant.parse("2026-03-03T08:00:00Z"), 20), candle(Instant.parse("2026-03-04T08:00:00Z"), 21));
        try (IndexContributions service = new IndexContributions(isin -> List.of(new Membership("M", "Member", "", null, null)),
                (isin, name, request) -> Optional.of(new MemberPricePort.Prices(member, "Xetra", "EUR", false)), null, new Hand(), ZONE)) {
            IndexContributions.Result result = service.load("IX", index, AggregationPeriod.ONE_DAY,
                    new HistoryRequest(LocalDate.of(2026, 3, 1), AggregationPeriod.ONE_DAY), () -> false, null).orElseThrow();
            assertEquals(5, result.matrix().rows().get(0).value(1, Unit.PERCENT), 1e-9);
            assertFalse(result.matrix().hasPoints());
            assertTrue(result.notes().stream().anyMatch(note -> note.startsWith("Keine belastbaren Gewichte")));
            assertTrue(result.notes().stream().anyMatch(note -> note.contains("nicht gesichert")));
        }
    }

    @Test void seriesAreKeptForAShortWhile_andAnUnknownOrFailingMemberDoesNotStopTheRest() {
        Duration step = Duration.ofMinutes(5);
        List<Candle> index = candles(step, 1_000, 1_010);
        AtomicInteger requests = new AtomicInteger();
        Hand clock = new Hand();
        try (IndexContributions service = new IndexContributions(
                isin -> List.of(new Membership("A", "A", "", null, null), new Membership("B", "B", "", null, null),
                        new Membership("C", "C", "", null, null)),
                (isin, name, request) -> {
                    requests.incrementAndGet();
                    if (isin.equals("B")) return Optional.empty();
                    if (isin.equals("C")) throw new IllegalStateException("Quelle nicht erreichbar");
                    return Optional.of(new MemberPricePort.Prices(candles(step, 10, 11), "Xetra", "EUR", true));
                }, null, clock, ZONE)) {
            IndexContributions.Result first = service.load("IX", index, AggregationPeriod.FIVE_MINUTES, REQUEST, () -> false, null).orElseThrow();
            assertEquals(3, first.matrix().coverage().members());
            assertEquals(1, first.matrix().coverage().priced());
            assertTrue(first.notes().get(0).startsWith("2 von 3 Titeln ohne Kursreihe (1 Abrufe fehlgeschlagen)"), first.notes().toString());
            assertEquals(3, requests.get());
            // A live update shortly after asks again only for the member whose request failed.
            service.load("IX", index, AggregationPeriod.FIVE_MINUTES, REQUEST, () -> false, null);
            assertEquals(4, requests.get());
            clock.now = clock.now.plus(Duration.ofMinutes(2));
            service.load("IX", index, AggregationPeriod.FIVE_MINUTES, REQUEST, () -> false, null);
            assertEquals(7, requests.get());
        }
    }

    @Test void caseI_anAbandonedRequestGivesNoResult() {
        Duration step = Duration.ofMinutes(5);
        AtomicBoolean moved = new AtomicBoolean();
        try (IndexContributions service = new IndexContributions(isin -> List.of(new Membership("A", "A", "", null, null)),
                (isin, name, request) -> {
                    // The user picks another index while the series is on its way.
                    moved.set(true);
                    return Optional.of(new MemberPricePort.Prices(candles(step, 10, 11), "Xetra", "EUR", true));
                }, null, new Hand(), ZONE)) {
            assertThrows(CancellationException.class,
                    () -> service.load("IX", candles(step, 1_000, 1_010), AggregationPeriod.FIVE_MINUTES, REQUEST, moved::get, null));
        }
    }

    @Test void anIndexWithoutMembersGivesNothing() {
        try (IndexContributions service = new IndexContributions(isin -> List.of(), (isin, name, request) -> Optional.empty(), null, new Hand(), ZONE)) {
            assertTrue(service.load("IX", candles(Duration.ofMinutes(5), 1, 2), AggregationPeriod.FIVE_MINUTES, REQUEST, () -> false, null).isEmpty());
        }
    }

    @Test void caseE_membershipPeriodsFollowTheCollectedSnapshots() {
        Instant first = Instant.parse("2026-01-10T10:00:00Z");
        Instant second = Instant.parse("2026-03-23T10:00:00Z");
        List<IndexComposition> snapshots = List.of(
                snapshot(second, IndexComposition.Status.COMPLETE, "STAY", "NEW"),
                snapshot(Instant.parse("2026-02-01T10:00:00Z"), IndexComposition.Status.PARTIAL, "STAY"),
                snapshot(first, IndexComposition.Status.COMPLETE, "STAY", "OLD"));
        List<Membership> members = Memberships.fromSnapshots(snapshots);
        Membership stay = members.stream().filter(member -> member.isin().equals("STAY")).findFirst().orElseThrow();
        Membership joined = members.stream().filter(member -> member.isin().equals("NEW")).findFirst().orElseThrow();
        Membership left = members.stream().filter(member -> member.isin().equals("OLD")).findFirst().orElseThrow();
        assertNull(stay.validFrom());
        assertNull(stay.validTo());
        assertEquals(second, joined.validFrom());
        assertNull(joined.validTo());
        // An incomplete snapshot proves no removal.
        assertEquals(second, left.validTo());
        assertNull(left.validFrom());
    }

    private static IndexComposition snapshot(Instant at, IndexComposition.Status status, String... isins) {
        List<IndexMember> members = new ArrayList<>();
        for (String isin : isins) members.add(new IndexMember(isin, isin, null, null, ""));
        int counted = status == IndexComposition.Status.COMPLETE ? isins.length : isins.length + 1;
        return new IndexComposition("IX", "Index", at, status, counted, members, "Test", null);
    }

    /** Angelo's live test 2026-12-28: liquid shares looked empty because minutes without a trade counted as unknown. */
    @Test void insideADayAnIntervalWithoutATradeKeepsTheLastClose_butNothingIsAssumedAtTheEdges() {
        double nan = Double.NaN;
        // Four minutes of one day, then two of the next: the night between 11 and 12 is not filled.
        double[] closes = {nan, 10, nan, 11, nan, 12, nan, 13, nan};
        Instant day = Instant.parse("2026-03-02T09:00:00Z");
        Instant next = Instant.parse("2026-03-03T09:00:00Z");
        Instant[] times = {day, day.plusSeconds(60), day.plusSeconds(120), day.plusSeconds(180), day.plusSeconds(240),
                next, next.plusSeconds(60), next.plusSeconds(120), next.plusSeconds(180)};
        IndexContributions.carryForward(closes, times, ZONE);
        org.junit.jupiter.api.Assertions.assertArrayEquals(new double[] {nan, 10, 10, 11, nan, 12, 12, 13, nan}, closes);
    }
}
