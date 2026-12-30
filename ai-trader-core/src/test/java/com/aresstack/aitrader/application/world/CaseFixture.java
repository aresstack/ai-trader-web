package com.aresstack.aitrader.application.world;

import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.world.CaseReport;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Invented headlines read as the application reads real ones. A line is "2026-12-29T14:00:00Z | publisher | headline". */
public final class CaseFixture {
    public static final Instant NOW = Instant.parse("2026-12-29T20:00:00Z");

    /** What was saved last; what the next start would read. */
    public static final class Archive implements CaseArchive {
        public List<CaseReport> saved = List.of();
        public boolean broken;
        public int saves;

        @Override public List<CaseReport> load() {
            if (broken) throw new IllegalStateException("nicht lesbar");
            return saved;
        }

        @Override public void save(List<CaseReport> reports) {
            saves++;
            if (broken) throw new IllegalStateException("kein Platz");
            saved = List.copyOf(reports);
        }
    }

    private CaseFixture() {
    }

    public static List<NewsHeadline> headlines(String... lines) {
        List<NewsHeadline> found = new ArrayList<>();
        for (String line : lines) {
            String[] part = line.split("\\s*\\|\\s*", 3);
            found.add(new NewsHeadline("t" + found.size(), Instant.parse(part[0]), part[2], part[1], List.of(), List.of()));
        }
        return found;
    }

    public static WorldCases cases(String... lines) {
        return cases(CaseArchive.none(), NOW, headlines(lines));
    }

    public static WorldCases cases(CaseArchive archive, Instant now, List<NewsHeadline> headlines) {
        HeadlinePlaces places = HeadlinePlaces.bundled();
        WorldSituation situation = new WorldSituation(Clock.fixed(now, ZoneOffset.UTC), List.of(), places, (index, sessions) -> Optional.empty(),
                since -> headlines, () -> null, Optional::empty);
        return new WorldCases(situation, places, WorldCountries.bundled(places), WorldTopics.bundled(), archive);
    }
}
