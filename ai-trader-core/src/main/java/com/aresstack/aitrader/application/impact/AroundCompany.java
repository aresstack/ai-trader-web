package com.aresstack.aitrader.application.impact;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.briefing.WorldAround;
import com.aresstack.aitrader.application.impact.CaseImpact.CompanyStep;
import com.aresstack.aitrader.application.impact.CaseImpact.Reason;
import com.aresstack.aitrader.application.impact.ImpactChain.CompanyCase;
import com.aresstack.aitrader.application.impact.ImpactRules.Exposure;
import com.aresstack.aitrader.application.world.CaseDates;
import com.aresstack.aitrader.application.world.WorldCases;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.world.CaseDirection;
import com.aresstack.aitrader.domain.world.WorldCase;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/** "Welche Weltlage betrifft sie?": the events around one company in words, for the page about it. */
public final class AroundCompany implements WorldAround.Source {
    /** Older events are read again before they are told. */
    private static final Duration FRESH = Duration.ofMinutes(15);
    private static final int MOST_REASONS = 3, MOST_PLACES = 5;
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMANY);

    private final WorldImpact impact;
    private final Function<Instrument, Optional<Company>> companies;

    /** @param companies the company a security stands for; empty for an index, a fund and whatever else is none */
    public AroundCompany(WorldImpact impact, Function<Instrument, Optional<Company>> companies) {
        this.impact = impact;
        this.companies = companies;
    }

    @Override public Optional<WorldAround> known(Instrument company) {
        return impact.cases().last().readAt() == null ? Optional.empty() : companies.apply(company).map(this::around);
    }

    @Override public Optional<WorldAround> read(Instrument company) {
        Optional<Company> found = companies.apply(company);
        if (found.isEmpty()) return Optional.empty();
        WorldCases.Board board = impact.cases().last();
        if (board.readAt() == null || Duration.between(board.readAt(), impact.clock().instant()).compareTo(FRESH) > 0) board = impact.cases().read();
        // Somewhere in the world there is always something; without any event nobody has answered.
        if (board.cases().isEmpty()) throw new IllegalStateException("Meldungen aus aller Welt sind gerade nicht erreichbar.");
        return found.map(this::around);
    }

    private WorldAround around(Company company) {
        List<CompanyCase> cases = new ArrayList<>(impact.cases(company));
        // Being named without a consequence says least.
        cases.sort(Comparator.comparing(entry -> entry.step().effect() == Effect.OPEN));
        Map<String, List<CaseDates.Ahead>> dates = impact.dates().of(cases.stream().map(CompanyCase::worldCase).toList());
        LocalDate today = impact.dates().today();
        Instant read = impact.cases().last().readAt();
        List<WorldAround.Event> events = cases.stream().map(entry -> event(entry, dates.getOrDefault(entry.worldCase().id(), List.of()), today)).toList();
        return new WorldAround(verdict(cases.stream().map(CompanyCase::step).toList()), "Das sind übliche Zusammenhänge, keine Vorhersage. Belegte zählen dabei mehr als vermutete."
                + (read == null ? "" : "\nMeldungen von " + CLOCK.format(read.atZone(impact.zone())) + " Uhr."), events, business(impact.chain().exposures(company.isin())));
    }

    private static WorldAround.Event event(CompanyCase entry, List<CaseDates.Ahead> dates, LocalDate today) {
        WorldCase worldCase = entry.worldCase();
        CompanyStep step = entry.step();
        List<String> reasons = step.reasons().stream().limit(MOST_REASONS).map(AroundCompany::sentence).toList();
        String heading = worldCase.direction() != CaseDirection.OPEN ? worldCase.words(worldCase.direction()) : worldCase.twoWays() ? "Richtung noch offen" : "";
        return new WorldAround.Event(worldCase.id(), worldCase.title(), heading, step.effect().arrow() + " " + step.effect().label(), step.certainty().label(),
                String.join(" ", reasons), dates.isEmpty() ? "" : dates.getFirst().title() + " " + dates.getFirst().when(today));
    }

    private static String sentence(Reason reason) {
        return (reason.part().isEmpty() ? "" : "Betrifft nur einen Teil des Geschäfts, " + reason.part() + ": ") + reason.text();
    }

    /** What all the events say together, in one line. */
    static String verdict(List<CompanyStep> steps) {
        int all = steps.size();
        int helping = 0, hurting = 0, help = 0, harm = 0;
        for (CompanyStep step : steps) {
            int weight = 3 - step.certainty().ordinal();
            if (step.effect() == Effect.HELPS) {
                helping++;
                help += weight;
            } else if (step.effect() == Effect.HURTS) {
                hurting++;
                harm += weight;
            }
        }
        if (all == 0) return "Kein laufender Vorgang trifft sie";
        if (helping == 0 && hurting == 0) {
            boolean named = steps.stream().allMatch(step -> step.effect() == Effect.OPEN);
            return (all == 1 ? "Ein Vorgang " + (named ? "nennt" : "trifft") : all + " Vorgänge " + (named ? "nennen" : "treffen")) + " sie, "
                    + (named ? "die Wirkung ist offen" : "mit gemischter Wirkung");
        }
        if (help >= 2 * harm) return side("Rückenwind", helping, all, "hilft", "helfen");
        if (harm >= 2 * help) return side("Gegenwind", hurting, all, "schadet", "schaden");
        return "Gemischt: " + (helping == 1 ? "1 Vorgang hilft" : helping + " Vorgänge helfen") + " ihr, " + hurting + (hurting == 1 ? " schadet" : " schaden");
    }

    private static String side(String wind, int count, int all, String one, String many) {
        if (all == 1) return wind + " durch einen Vorgang";
        if (count == all) return wind + ": " + (all == 2 ? "Beide" : "Alle " + all) + " Vorgänge " + many + " ihr";
        return "Eher " + wind + ": " + count + " von " + all + " Vorgängen " + (count == 1 ? one : many) + " ihr";
    }

    private List<WorldAround.Line> business(List<Exposure> exposures) {
        List<WorldAround.Line> lines = new ArrayList<>();
        List<Exposure> sales = exposures.stream().filter(exposure -> !exposure.supply()).toList();
        boolean money = sales.stream().allMatch(exposure -> exposure.what().equals(Exposure.SALES));
        line(money ? "Umsatz" : "Absatz", sales).ifPresent(lines::add);
        line("Einkauf", exposures.stream().filter(Exposure::supply).toList()).ifPresent(lines::add);
        return lines;
    }

    private Optional<WorldAround.Line> line(String what, List<Exposure> places) {
        if (places.isEmpty()) return Optional.empty();
        List<String> named = new ArrayList<>(), reasons = new ArrayList<>();
        for (Exposure exposure : places.subList(0, Math.min(MOST_PLACES, places.size()))) {
            named.add(impact.chain().countries().brief(exposure.country()) + (exposure.percent() == null ? "" : " " + BriefingText.percent(exposure.percent())));
            reasons.add(impact.chain().describe(exposure) + (exposure.source() == null ? "" : " Quelle: " + exposure.source().describe()));
        }
        return Optional.of(new WorldAround.Line(what + ": " + String.join(", ", named), String.join("\n", reasons)));
    }
}
