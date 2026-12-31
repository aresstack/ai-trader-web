package demo.ui.fx.world;

import com.aresstack.aitrader.application.impact.CaseImpact;
import com.aresstack.aitrader.application.impact.CaseMoves;
import com.aresstack.aitrader.application.impact.CasePrices;
import com.aresstack.aitrader.application.impact.Companies;
import com.aresstack.aitrader.application.impact.Company;
import com.aresstack.aitrader.application.impact.ImpactChain;
import com.aresstack.aitrader.application.impact.ImpactRules;
import com.aresstack.aitrader.application.impact.Industries;
import com.aresstack.aitrader.application.impact.WorldImpact;
import com.aresstack.aitrader.application.world.CaseArchive;
import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.application.world.WorldCases;
import com.aresstack.aitrader.application.world.WorldCountries;
import com.aresstack.aitrader.application.world.WorldHeadlines;
import com.aresstack.aitrader.application.world.WorldSituation;
import com.aresstack.aitrader.application.world.WorldTopics;
import com.aresstack.aitrader.domain.NewsHeadline;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Invented headlines and closes, put together as the program does it, without a window and without any source. */
final class WorldSample {
    static final Instant NOW = Instant.parse("2026-12-29T20:00:00Z");
    static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    static final String NVIDIA = "US67066G1040", AMD = "US0079031078", DELTA = "US2473617023", EXXON = "US30231G1022";
    /** Tariffs on chips since 21 December, a rising oil price, an old election, and a headline that belongs to nothing. */
    static final String[] HEADLINES = {
            "2026-12-29T14:00:00Z | Reuters | Trump threatens new tariffs on semiconductors from Taiwan",
            "2026-12-28T10:00:00Z | dpa-AFX | USA wollen Zölle auf Halbleiter im Januar erhöhen",
            "2026-12-21T10:00:00Z | Reuters | Nvidia warns of higher costs from US tariffs on chips",
            "2026-12-29T07:00:00Z | Reuters | Oil prices climb as supply fears grow",
            "2026-12-05T07:00:00Z | AP | France moves presidential election forward",
            "2026-12-29T09:00:00Z | dpa-AFX | Brasilien feiert Rekordernte bei Orangen"};

    final Companies companies = Companies.bundled(Industries.bundled());
    final Map<String, double[]> closes = new HashMap<>();
    final List<WorldImpact.Own> own = new ArrayList<>();
    final WorldImpact impact;

    WorldSample() {
        this(HEADLINES);
    }

    WorldSample(String... lines) {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        HeadlinePlaces places = HeadlinePlaces.bundled();
        WorldCountries countries = WorldCountries.bundled(places);
        List<NewsHeadline> headlines = new ArrayList<>();
        for (String line : lines) {
            String[] part = line.split("\\s*\\|\\s*", 3);
            headlines.add(new NewsHeadline("t" + headlines.size(), Instant.parse(part[0]), part[2], part[1], List.of(), List.of()));
        }
        WorldSituation situation = new WorldSituation(clock, List.of(), places, (index, sessions) -> Optional.empty(), WorldHeadlines.of(headlines), Optional::empty);
        WorldCases cases = new WorldCases(situation, places, countries, WorldTopics.bundled(), CaseArchive.none());
        // Closes of 18, 23, 28 and 29 December.
        CasePrices prices = company -> Optional.ofNullable(closes.get(company.isin()))
                .map(values -> new CasePrices.Closes("USD", new long[] {day(18), day(23), day(28), day(29)}, values));
        impact = new WorldImpact(cases, new ImpactChain(ImpactRules.bundled(), companies, countries, isin -> List.of()),
                new CaseMoves(prices, companies, clock), () -> own, words -> Optional.empty(), some -> {
        }, clock, ZONE);
    }

    private static long day(int day) {
        return LocalDate.of(2026, 12, day).toEpochDay();
    }

    Company company(String isin) {
        return companies.find(isin).orElseThrow();
    }

    /** The user watches this share. */
    WorldSample watches(String isin) {
        own.add(new WorldImpact.Own(company(isin), false, true));
        return this;
    }

    WorldView view() {
        return WorldView.of(impact, impact.cases().read(), NOW);
    }

    /** @param title a part of the event's title */
    CaseImpact event(String title) {
        return view().entries().stream().filter(entry -> entry.worldCase().title().contains(title)).findFirst().orElseThrow().impact();
    }
}
