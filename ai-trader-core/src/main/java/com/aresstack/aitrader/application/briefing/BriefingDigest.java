package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.domain.research.etf.EtfMasterFacts;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.OptionalDouble;

/**
 * The page as text, for advisors: the same answers the cards give, with the numbers behind them and nothing
 * else. What is not known is said, so nobody fills the gap with a guess.
 */
public final class BriefingDigest {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd.MM. HH:mm", Locale.GERMAN).withZone(ZoneId.of("Europe/Berlin"));

    private BriefingDigest() {
    }

    /** @param portrait what the company does; empty when unknown */
    public static String text(StockBriefing briefing, String portrait) {
        List<String> lines = new ArrayList<>();
        Subject subject = briefing.subject();
        lines.add(subject.instrument().name() + " (" + subject.form().label() + (subject.instrument().isin().isBlank() ? "" : ", " + subject.instrument().isin()) + ")");
        if (!portrait.isBlank()) lines.add("Geschäft: " + portrait);
        price(briefing, lines);
        for (StockBriefing.Explanation explanation : briefing.explanations()) move(briefing, explanation, lines);
        if (subject.form() == SecurityForm.STOCK) {
            valuation(briefing.valuation(), lines);
            business(briefing.business(), lines);
        }
        dates(briefing, lines);
        opinions(briefing, lines);
        briefing.pulse().ifPresent(pulse -> pulse(pulse, lines));
        briefing.facts().value(BriefingFacts.FUND).ifPresent(fund -> lines.add("Fonds: " + fund(fund)));
        briefing.facts().value(BriefingFacts.PRODUCT).ifPresent(product -> {
            lines.add("Produkt: " + product.summary() + ". " + product.text(briefing.today()));
            product.lines(briefing.today()).forEach(line -> lines.add("- " + line.label() + ": " + line.value()));
        });
        peers(briefing, lines);
        if (!briefing.news().isEmpty()) {
            lines.add("Wichtige Nachrichten:");
            briefing.news().stream().limit(6).forEach(item -> lines.add("- " + TIME.format(item.time()) + " " + item.headline() + " (" + item.source() + ")"));
        }
        briefing.facts().value(BriefingFacts.WORLD).ifPresent(world -> world(world, lines));
        List<String> missing = missing(briefing);
        if (!missing.isEmpty()) lines.add("Dazu liegen keine Daten vor: " + String.join(", ", missing) + ".");
        return String.join("\n", lines);
    }

    private static void price(StockBriefing briefing, List<String> lines) {
        if (briefing.price() == null) return;
        StringBuilder text = new StringBuilder("Kurs an der Heimatbörse: ").append(BriefingText.price(briefing.price(), briefing.currency()));
        briefing.range().ifPresent(range -> text.append(", 52-Wochen-Spanne ").append(BriefingText.price(range.low(), "")).append(" bis ")
                .append(BriefingText.price(range.high(), "")).append(", ").append(BriefingText.percent(range.belowHigh(briefing.price()))).append(" unter dem Hoch"));
        lines.add(text.toString());
    }

    private static void move(StockBriefing briefing, StockBriefing.Explanation explanation, List<String> lines) {
        MoveComparison comparison = explanation.comparison();
        StringBuilder text = new StringBuilder("Bewegung ").append(BriefingText.session(explanation.move().session(), briefing.today())).append(": ")
                .append(BriefingText.signed(comparison.own()));
        if (comparison.sector() != null) text.append(", Branche ").append(explanation.sector()).append(" ").append(BriefingText.signed(comparison.sector()));
        if (comparison.market() != null) text.append(", ").append(explanation.market()).append(" ").append(BriefingText.signed(comparison.market()));
        if (comparison.usual() != null) text.append(", üblich am Tag ±").append(BriefingText.percent(comparison.usual()));
        text.append(". ").append(comparison.text()).append(". ");
        if (explanation.reasons().isEmpty()) text.append(explanation.reason().isEmpty() ? "" : explanation.reason() + ". ").append(explanation.searched());
        else explanation.reasons().forEach(reason -> text.append(reason.text()).append(". "));
        lines.add(text.toString().strip());
    }

    private static void valuation(Valuation valuation, List<String> lines) {
        if (valuation.measures().isEmpty()) return;
        lines.add("Bewertung: " + valuation.text());
        valuation.measures().forEach(measure -> lines.add("- " + measure.details().replace("\n", "; ") + " (" + measure.word() + ")"));
    }

    private static void business(BusinessTrend trend, List<String> lines) {
        if (trend.isEmpty()) return;
        lines.add("Geschäftsverlauf: " + trend.finding() + (trend.quarters() ? ". Einen Jahresbericht gibt es noch nicht." : ""));
        if (!trend.lately().isEmpty()) lines.add("- " + trend.lately().text() + " (" + trend.lately().numbers().replace("\n", "; ") + ")");
        for (BusinessTrend.Row row : trend.rows()) {
            lines.add("- " + row.kind().label() + ": " + String.join(", ", row.bars().stream().map(bar -> bar.time() + " " + row.text(bar.value())).toList())
                    + (row.word().isEmpty() ? "" : " (" + row.word() + ")"));
        }
    }

    private static void dates(StockBriefing briefing, List<String> lines) {
        for (UpcomingDates.Date date : briefing.dates().dates()) {
            lines.add("Termin: " + date.kind().label() + " " + date.when(briefing.today()) + (date.detail().isEmpty() ? "" : ", " + date.detail()));
        }
        ReportReactions reactions = briefing.reactions();
        if (reactions.isEmpty()) return;
        lines.add("Kursreaktion auf die letzten Berichte: " + String.join(", ", reactions.reactions().stream()
                .map(reaction -> BriefingText.shortDay(reaction.release().date()) + " " + BriefingText.signed(reaction.percent())).toList())
                + (reactions.text().isEmpty() ? "" : ". " + reactions.text()));
    }

    private static void opinions(StockBriefing briefing, List<String> lines) {
        OpinionSummary opinions = briefing.opinions();
        if (opinions.advice() != null) lines.add("Analysten: " + opinions.advice().text());
        if (opinions.targets() != null) {
            OptionalDouble distance = briefing.toTarget(briefing.price(), briefing.currency());
            lines.add("Kursziele: " + BriefingText.price(opinions.targets().low(), "") + " bis " + BriefingText.price(opinions.targets().high(), opinions.targets().currency())
                    + ", im Schnitt " + BriefingText.price(opinions.targets().average(), opinions.targets().currency())
                    + (distance.isEmpty() ? "" : " (" + BriefingText.signed(distance.getAsDouble()) + " zum Kurs)"));
        }
        if (opinions.latest() != null) lines.add("Neueste Einstufung: " + BriefingText.day(opinions.latest().date(), briefing.today()) + ", " + opinions.latest().text());
        if (opinions.insiders() != null) lines.add(opinions.insiders().text());
    }

    private static void pulse(IndexPulse pulse, List<String> lines) {
        lines.add("Mitglieder: " + pulse.members() + (pulse.breadth().isEmpty() ? "" : ", " + pulse.breadth()));
        if (!pulse.winners(5).isEmpty()) lines.add("Gewinner: " + moves(pulse.winners(5)));
        if (!pulse.losers(5).isEmpty()) lines.add("Verlierer: " + moves(pulse.losers(5)));
        if (!pulse.sections().isEmpty()) {
            lines.add("Branchen: " + String.join(", ", pulse.sections().stream().limit(8).map(section -> section.industry() + " " + section.members()).toList()));
        }
    }

    private static String moves(List<IndexPulse.MemberMove> moves) {
        return String.join(", ", moves.stream().map(move -> move.name() + " " + BriefingText.signed(move.percent())).toList());
    }

    static String fund(EtfMasterFacts fund) {
        List<String> parts = new ArrayList<>();
        if (!fund.benchmark().isEmpty()) parts.add("bildet " + fund.benchmark() + " nach");
        if (fund.ongoingCharges() != null) parts.add("kostet " + BriefingText.number(fund.ongoingCharges(), 2) + " % im Jahr");
        if (fund.fundVolume() != null) parts.add("Größe " + BriefingText.money(fund.fundVolume().amount(), fund.fundVolume().currency()));
        return String.join(", ", parts);
    }

    private static void peers(StockBriefing briefing, List<String> lines) {
        if (briefing.peers().isEmpty()) return;
        String industry = briefing.facts().value(BriefingFacts.PEERS).map(BriefingFacts.Neighbourhood::industry).orElse("");
        lines.add("Ähnliche Werte" + (industry.isBlank() ? "" : " (" + industry + ")") + ": " + String.join(", ", briefing.peers().stream()
                .map(peer -> peer.name() + (peer.percent() == null ? "" : " " + BriefingText.signed(peer.percent()))
                        + (peer.pe() == null ? "" : ", KGV " + BriefingText.number(peer.pe(), 0))).toList()));
    }

    private static void world(WorldAround world, List<String> lines) {
        lines.add("Weltlage: " + world.verdict() + (world.events().isEmpty() ? "" : ". " + world.basis().replace("\n", " ")));
        for (WorldAround.Event event : world.events()) {
            lines.add("- " + event.title() + " [" + event.id() + "]" + (event.heading().isEmpty() ? "" : " (" + event.heading() + ")") + ": " + event.effect() + ", "
                    + event.certainty() + ". " + event.reason() + (event.next().isEmpty() ? "" : " Als Nächstes: " + event.next() + "."));
        }
        world.business().forEach(line -> lines.add("- " + line.text()));
    }

    private static List<String> missing(StockBriefing briefing) {
        List<String> missing = new ArrayList<>();
        if (briefing.bars().isEmpty()) missing.add("Kurse");
        if (briefing.subject().form() == SecurityForm.STOCK) {
            if (briefing.figures().isEmpty()) missing.add("Geschäftszahlen");
            if (briefing.opinions().targets() == null && briefing.opinions().advice() == null) missing.add("Analysten");
        }
        if (briefing.news().isEmpty()) missing.add("Nachrichten");
        return missing;
    }
}
