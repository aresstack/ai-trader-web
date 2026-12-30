package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.application.pullback.HeadlineRules;
import com.aresstack.aitrader.domain.pullback.CauseKind;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.*;

class DemoSetbacksTest {
    private static final Instant NOW = Instant.parse("2026-03-16T17:00:00Z");
    private static final DemoSetbacks SETBACKS = new DemoSetbacks(Clock.fixed(NOW, ZoneId.of("UTC")));

    private static double change(DemoCompanies.Company company, LocalDate day) {
        var days = DemoUsPrices.course(DemoUsCompanies.byIsin(company.isin()).orElseThrow()).days(day.minusDays(10), day);
        assertEquals(day, days.getLast().day());
        return (days.getLast().close() / days.get(days.size() - 2).close() - 1) * 100;
    }

    private static CauseKind kind(DemoSetbacks.Story story) {
        return HeadlineRules.read(story.headline(), story.company().instrument().name()).kind();
    }

    @Test void theRadarReadsAKnownReasonFromEveryStoryAndTwoWeeksShowNearlyAllKinds() {
        for (int weeks = 0; weeks < 60; weeks += 6) {
            Instant until = NOW.minusSeconds(weeks * 7 * 86_400L);
            Set<CauseKind> kinds = EnumSet.noneOf(CauseKind.class);
            for (DemoSetbacks.Story story : SETBACKS.between(until.minusSeconds(14 * 86_400), until)) kinds.add(kind(story));
            assertTrue(kinds.containsAll(List.of(CauseKind.GUIDANCE, CauseKind.DOWNGRADE, CauseKind.LEGAL, CauseKind.POLITICS, CauseKind.CAPITAL, CauseKind.DEAL, CauseKind.MANAGEMENT, CauseKind.INSIDER)),
                    until + ": " + kinds);
        }
    }

    @Test void everyHeadlineIsUnderstoodForEveryCompany() {
        Map<String, CauseKind> read = new TreeMap<>();
        List<DemoSetbacks.Story> stories = SETBACKS.between(NOW.minusSeconds(3 * 365 * 86_400L), NOW);
        assertTrue(stories.size() > 1_000, "only " + stories.size());
        for (DemoSetbacks.Story story : stories) {
            CauseKind kind = kind(story);
            String wording = story.headline().replace(story.company().instrument().name(), "…");
            CauseKind before = read.put(wording, kind);
            assertTrue(before == null || before == kind, "read differently for another company: " + story.headline());
        }
        Map<String, CauseKind> plain = new TreeMap<>(read);
        plain.values().removeIf(kind -> kind != CauseKind.REPORT);
        assertEquals(Set.of("… stellt auf der Branchenmesse neue Produkte vor", "… eröffnet neues Forschungszentrum"), plain.keySet(), "the only two that explain nothing");
        assertEquals(27, read.size(), "every wording is used: " + read.keySet());
        assertEquals(Set.of(CauseKind.EARNINGS, CauseKind.GUIDANCE, CauseKind.DOWNGRADE, CauseKind.LEGAL, CauseKind.POLITICS, CauseKind.CAPITAL, CauseKind.DEAL, CauseKind.MANAGEMENT,
                CauseKind.INSIDER, CauseKind.REPORT), Set.copyOf(read.values()));
    }

    @Test void aStoryComesBetweenTheCloseBeforeTheFallAndItsOpening() {
        for (DemoSetbacks.Story story : SETBACKS.between(NOW.minusSeconds(90 * 86_400L), NOW)) {
            if (story.company().instrument().id().equals(DemoPullback.INSTRUMENT_ID)) continue;
            assertTrue(change(story.company(), story.day()) <= -1, story.headline());
            assertTrue(story.at().isBefore(story.day().atTime(DemoUsPrices.OPEN).atZone(DemoUsPrices.ZONE).toInstant()), story.toString());
            LocalDate before = story.day().minusDays(1);
            while (!DemoUsPrices.tradingDay(before)) before = before.minusDays(1);
            assertTrue(story.at().isAfter(before.atTime(DemoUsPrices.CLOSE).atZone(DemoUsPrices.ZONE).toInstant()), story.toString());
        }
    }

    @Test void theGermanShareThatFallsTodayHasItsStoryFromThisMorning() {
        DemoCompanies.Company company = DemoCompanies.byInstrumentId(DemoPullback.INSTRUMENT_ID).orElseThrow();
        List<DemoSetbacks.Story> stories = SETBACKS.about(company.isin(), NOW.minusSeconds(5 * 86_400), NOW);
        assertEquals(1, stories.size());
        assertEquals(LocalDate.of(2026, 3, 16), stories.getFirst().day());
        assertNotEquals(CauseKind.REPORT, kind(stories.getFirst()));
        DemoSetbacks early = new DemoSetbacks(Clock.fixed(Instant.parse("2026-03-16T05:00:00Z"), ZoneId.of("UTC")));
        assertEquals(List.of(LocalDate.of(2026, 3, 13)), early.about(company.isin(), NOW.minusSeconds(5 * 86_400), NOW).stream().map(DemoSetbacks.Story::day).toList(),
                "nothing is known before it was reported: until the opening the last trading day is the one of the fall");
    }

    @Test void aStoryIsFoundAgainByItsId() {
        for (DemoSetbacks.Story story : SETBACKS.between(NOW.minusSeconds(30 * 86_400L), NOW)) assertEquals(story, DemoSetbacks.byId(story.id()).orElseThrow());
        for (String id : new String[] {null, "", "DEMO-S-", "DEMO-S-ARVX-2026-13-45", "DEMO-S-NONE-2026-03-16", "DEMO-N-2026-03-16-1"}) assertTrue(DemoSetbacks.byId(id).isEmpty(), id);
    }

    @Test void aShareIsCheaperByItsDividendFromTheOpeningOfTheExDayOnAndNoStoryIsMadeOfIt() {
        List<DemoUsCompanies.Share> shares = DemoUsCompanies.shares();
        int visible = 0, all = 0;
        for (DemoUsCompanies.Share share : shares) {
            List<LocalDate> days = DemoEventCalendar.exDays(shares.indexOf(share), LocalDate.of(2025, 1, 1), LocalDate.of(2026, 12, 31));
            if (share.yield() < 4) continue;
            assertEquals(8, days.size(), 1, share.company().instrument().name());
            for (LocalDate day : days) {
                var around = DemoUsPrices.course(share).days(day.minusDays(10), day);
                assertEquals(day, around.getLast().day());
                double before = around.get(around.size() - 2).close(), paid = share.dividend(day.getYear()).doubleValue() / 4;
                all++;
                if (before - around.getLast().open() >= paid / 2) visible++;
            }
        }
        assertTrue(all >= 60 && visible > all * 0.7, visible + " of " + all);
        // Without the dividend most of these days would have been quiet ones.
        long told = SETBACKS.between(NOW.minusSeconds(365 * 86_400L), NOW).stream().filter(story -> {
            DemoUsCompanies.Share share = DemoUsCompanies.byIsin(story.company().isin()).orElse(null);
            return share != null && !DemoEventCalendar.exDays(shares.indexOf(share), story.day(), story.day()).isEmpty();
        }).count();
        assertTrue(told < 60, "stories on ex days: " + told);
    }
}
