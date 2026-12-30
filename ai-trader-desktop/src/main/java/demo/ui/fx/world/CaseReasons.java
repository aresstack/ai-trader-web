package demo.ui.fx.world;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.impact.CaseImpact;
import com.aresstack.aitrader.application.impact.CaseImpact.CompanyStep;
import com.aresstack.aitrader.application.impact.CaseImpact.CountryStep;
import com.aresstack.aitrader.application.impact.CaseImpact.IndustryStep;
import com.aresstack.aitrader.application.impact.CaseImpact.Reason;
import com.aresstack.aitrader.application.impact.CaseMoves;
import com.aresstack.aitrader.application.impact.Companies;
import com.aresstack.aitrader.application.impact.Company;
import com.aresstack.aitrader.application.impact.Effect;
import com.aresstack.aitrader.application.impact.Source;
import com.aresstack.aitrader.application.world.CaseDates;
import com.aresstack.aitrader.domain.world.CaseDirection;
import com.aresstack.aitrader.domain.world.CaseReport;
import com.aresstack.aitrader.domain.world.Certainty;
import com.aresstack.aitrader.domain.world.WorldCase;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

/**
 * Why an event reaches a share or an industry, one step after the other: event, countries, industry, company, price.
 * Plain values, so what the user reads there is testable without a window.
 */
final class CaseReasons {
    private static final int MOST_HEADLINES = 3, MOST_INDUSTRIES = 3, MOST_DATES = 6;

    /**
     * One link of the chain.
     *
     * @param kind      "Vorgang", "Länder", "Termine", "Branche", "Firma", "Kurs"
     * @param certainty null where there is nothing to doubt
     */
    record Step(String kind, String title, Certainty certainty, List<Line> lines) {
    }

    /** @param sources where it was read; empty for what the reports themselves say, and for a guess */
    record Line(String text, List<Source> sources) {
        Line(String text) {
            this(text, List.of());
        }
    }

    private CaseReasons() {
    }

    /**
     * @param row      what the user looks at: a share, an industry, or null for the event as a whole
     * @param reaction the moves since the chosen moment; null until they are read
     * @param words    how a headline is shown
     */
    static List<Step> of(CaseImpact impact, ImpactRow row, CaseMoves.Reaction reaction, Companies companies, ZoneId zone, UnaryOperator<String> words) {
        List<Step> steps = new ArrayList<>();
        steps.add(event(impact));
        CompanyStep company = row == null ? null : row.company();
        IndustryStep industry = row == null ? null : row.industry();
        steps.add(countries(impact, company == null && industry == null));
        Set<String> told = new LinkedHashSet<>();
        if (company != null) {
            List<IndustryStep> mine = impact.industries().stream().filter(step -> step.industry() != null
                    && step.companies().stream().anyMatch(member -> member.isin().equals(company.company().isin())))
                    // What concerns its main business says more than what a small part of it does.
                    .sorted(Comparator.comparing(step -> !step.industry().code().equals(company.company().main())))
                    .limit(MOST_INDUSTRIES).toList();
            for (IndustryStep step : mine) steps.add(industry(step, told));
            steps.add(company(impact, company, companies, told, zone, words));
        } else if (industry != null) {
            steps.add(industry(industry, told));
        }
        Step price = price(row, reaction, zone);
        if (price != null) steps.add(price);
        return List.copyOf(steps);
    }

    /** What the event is heading for, one line per date with the page it stands on; null when nothing is known. */
    static Step dates(List<CaseDates.Ahead> dates, LocalDate today) {
        if (dates.isEmpty()) return null;
        return new Step("Termine", "Was ansteht", null, dates.stream().limit(MOST_DATES).map(date -> {
            String line = date.line(today);
            return new Line(Character.toUpperCase(line.charAt(0)) + line.substring(1) + ". " + date.meaning(),
                    List.of(new Source("", date.publisher(), "", date.url())));
        }).toList());
    }

    private static Step event(CaseImpact impact) {
        WorldCase worldCase = impact.worldCase();
        WorldCase.Votes votes = worldCase.votes();
        String words = worldCase.words(impact.assumed());
        String text;
        if (impact.reported()) {
            int saying = impact.assumed() == CaseDirection.TOWARDS ? votes.towards() : votes.back();
            text = words + (votes.total() == 0 ? "." : votes.total() == 1 ? ": So steht es in einer Meldung."
                    : saying == votes.total() ? ": Darauf deuten alle " + saying + " Meldungen hin, die etwas dazu sagen."
                    : ": Darauf deuten " + saying + " von " + votes.total() + " Meldungen hin.");
        } else if (worldCase.direction() == CaseDirection.OPEN) {
            text = "Angenommen: " + words + ". " + (votes.total() == 0 ? "Die Meldungen sagen noch nicht, wohin es geht."
                    : "Die Meldungen sind sich nicht einig.");
        } else {
            text = "Angenommen: " + words + ". Die Meldungen deuten eher auf das Gegenteil.";
        }
        return new Step("Vorgang", worldCase.title(), null, List.of(new Line(text)));
    }

    private static Step countries(CaseImpact impact, boolean all) {
        List<CountryStep> acting = impact.countries().stream().filter(CountryStep::acting).toList();
        List<CountryStep> shown = all || acting.isEmpty() ? impact.countries() : acting;
        List<Line> lines = new ArrayList<>();
        for (CountryStep step : shown) {
            for (Reason reason : step.reasons()) {
                // How often a country is named is no reason where a better one stands.
                if (step.reasons().size() > 1 && reason.sources().isEmpty() && reason != step.reasons().get(0)) continue;
                lines.add(new Line(step.name() + ": " + reason.text(), reason.sources()));
            }
        }
        Certainty certainty = shown.stream().map(CountryStep::certainty).reduce(Certainty.GUESS, Certainty::or);
        List<CountryStep> titled = acting.isEmpty() ? shown : acting;
        return new Step(titled.size() == 1 ? "Land" : "Länder", list(titled.stream().map(CountryStep::name).toList()), certainty, lines);
    }

    private static Step industry(IndustryStep step, Set<String> told) {
        List<Line> lines = new ArrayList<>();
        for (Reason reason : step.reasons()) {
            told.add(reason.text());
            lines.add(new Line(reason.text(), reason.sources()));
        }
        return new Step("Branche", step.title(), step.certainty(), lines);
    }

    private static Step company(CaseImpact impact, CompanyStep step, Companies companies, Set<String> told, ZoneId zone, UnaryOperator<String> words) {
        List<Line> lines = new ArrayList<>();
        for (Reason reason : step.reasons()) {
            if (told.contains(reason.text())) continue;
            // The headlines themselves follow; their number alone says less.
            if (step.named() > 0 && reason.sources().isEmpty() && reason.text().contains("diesem Vorgang")) continue;
            lines.add(new Line((reason.part().isEmpty() ? "" : "Betrifft nur einen Teil des Geschäfts, " + reason.part() + ": ") + reason.text(), reason.sources()));
        }
        if (step.named() > 0) {
            int shown = 0;
            for (CaseReport report : impact.worldCase().reports()) {
                if (!companies.named(report.headline()).contains(step.company().isin())) continue;
                if (shown++ == MOST_HEADLINES) break;
                String when = report.time() == null ? "" : ", " + CaseText.day(report.time(), zone);
                lines.add(new Line("„" + words.apply(report.headline()) + "“ (" + report.origin() + when + ")"));
            }
        }
        if (lines.isEmpty()) lines.add(new Line("Die Firma gehört zu dieser Branche."));
        return new Step("Firma", step.company().name(), step.certainty(), lines);
    }

    /** What the price did since; null while nothing is known and for a group. */
    private static Step price(ImpactRow row, CaseMoves.Reaction reaction, ZoneId zone) {
        if (row == null || reaction == null) return null;
        String since = "Kurs seit " + CaseText.day(reaction.since(), zone);
        if (row.industry() != null) {
            CaseMoves.Average average = row.average();
            if (average == null || average.percent() == null) return null;
            boolean american = row.industry().companies().stream().filter(Company::american).count() * 2
                    >= row.industry().companies().size();
            return new Step("Kurs", since, null, List.of(new Line("Im Schnitt " + BriefingText.signed(average.percent()) + " ("
                    + (average.count() == 1 ? "1 Aktie" : average.count() + " Aktien") + ")" + market(reaction, american) + ".")));
        }
        if (row.company() == null) return null;
        if (row.move() == null) return new Step("Kurs", since, null, List.of(new Line(CaseMoves.Verdict.UNKNOWN.meaning(row.effect()))));
        CaseMoves.Move move = row.move();
        List<Line> lines = new ArrayList<>();
        if (move.percent() != null) {
            lines.add(new Line(row.name() + " " + BriefingText.signed(move.percent())
                    + (move.industry().percent() == null ? "" : ", die Branche " + BriefingText.signed(move.industry().percent()))
                    + market(reaction, row.company().company().american()) + "."));
        }
        lines.add(new Line(move.verdict().meaning(row.effect())));
        return new Step("Kurs", since, null, lines);
    }

    private static String market(CaseMoves.Reaction reaction, boolean american) {
        Double percent = reaction.market(american).percent();
        return percent == null ? "" : ", der Markt " + BriefingText.signed(percent);
    }

    private static String list(List<String> names) {
        if (names.size() < 2) return names.isEmpty() ? "" : names.get(0);
        return names.stream().limit(names.size() - 1L).collect(Collectors.joining(", ")) + " und " + names.get(names.size() - 1);
    }

    /** What the three degrees of certainty mean, for tooltips. */
    static String meaning(Certainty certainty) {
        return switch (certainty) {
            case PROVEN -> "belegt: Eine Meldung nennt es, oder eine veröffentlichte Zahl zeigt es genau für diesen Fall.";
            case LIKELY -> "wahrscheinlich: ein üblicher Zusammenhang mit Quelle, aber nicht für genau diese Firma gezeigt.";
            case GUESS -> "Vermutung: naheliegend, aber ohne Quelle.";
        };
    }

    /** What "Rückenwind" and the others mean, for tooltips. */
    static String meaning(Effect effect) {
        return switch (effect) {
            case HELPS -> "Rückenwind: Der Vorgang hilft dem Geschäft.";
            case HURTS -> "Gegenwind: Der Vorgang schadet dem Geschäft.";
            case MIXED -> "gemischt: Ein Teil des Geschäfts gewinnt, ein anderer leidet.";
            case OPEN -> "offen: Die Meldungen nennen die Firma, aber keine Regel sagt, was es für sie heißt.";
        };
    }
}
