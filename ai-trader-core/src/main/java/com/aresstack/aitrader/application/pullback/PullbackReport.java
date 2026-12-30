package com.aresstack.aitrader.application.pullback;

import com.aresstack.aitrader.application.evidence.EvidenceText;
import com.aresstack.aitrader.domain.pullback.CauseFinding;
import com.aresstack.aitrader.domain.pullback.CauseKind;
import com.aresstack.aitrader.domain.pullback.CauseReport;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackCase;
import com.aresstack.aitrader.domain.pullback.PullbackCause;
import com.aresstack.aitrader.domain.pullback.PullbackDrop;
import com.aresstack.aitrader.domain.pullback.PullbackPlan;
import com.aresstack.aitrader.domain.pullback.PullbackPoint;
import com.aresstack.aitrader.domain.pullback.PullbackReview;
import com.aresstack.aitrader.domain.pullback.PullbackSpan;
import com.aresstack.aitrader.domain.pullback.PullbackVerdict;
import com.aresstack.aitrader.domain.pullback.SimilarCases;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** What the radar knows, written out: for the advisors, who answer with the same figures and sources the window shows. */
public final class PullbackReport {
    private static final int EVIDENCE = 3, OTHERS = 4;

    private PullbackReport() {
    }

    // ---- the list

    /** The falls line by line, the first ones to look at, and how far the search has come. */
    public static String of(PullbackList list) {
        StringBuilder text = new StringBuilder("Rücksetzer ").append(list.universe().label()).append(", ").append(list.span().phrase());
        if (list.day() != null) text.append(" (Kurse vom ").append(PullbackText.day(list.day())).append(')');
        if (list.change() != null) text.append(": ").append(list.market()).append(' ').append(PullbackText.percent(list.change()));
        text.append(".\n");
        PullbackList.Progress progress = list.progress();
        if (progress.members() > 0) text.append(list.fallen()).append(" von ").append(progress.members()).append(" Werten gefallen.");
        if (!progress.note().isEmpty()) text.append(' ').append(progress.note());
        if (!progress.settled()) text.append(" Die Suche nach Gründen läuft noch, ").append(progress.searched()).append(" von ").append(progress.toSearch()).append(" sind durch.");
        text.append('\n');
        int number = 1;
        for (Pullback row : list.rows()) text.append(number++).append(". ").append(line(row)).append('\n');
        List<Pullback> first = list.interesting(3);
        if (!first.isEmpty()) {
            text.append("Zuerst ansehen: ").append(String.join("; ", first.stream().map(row -> row.stock().name()
                    + (row.verdict() == null ? "" : ", " + verdict(row.verdict()))).toList())).append(".\n");
        }
        return text.append(EvidenceText.LIMITS).toString();
    }

    /** One fall in one line. */
    public static String line(Pullback row) {
        StringBuilder text = new StringBuilder(row.stock().name()).append(" (").append(row.isin()).append("): ").append(fall(row));
        if (!row.company().isEmpty()) text.append(", ").append(row.company());
        text.append(". Grund: ").append(reason(row));
        String later = PullbackText.brief(row.cases());
        if (!later.isEmpty()) text.append(". Ähnliche Fälle nach 20 Tagen: ").append(later);
        if (row.verdict() != null) text.append(". Einschätzung: ").append(verdict(row.verdict()));
        if (row.mark() != null) text.append(". Vom Nutzer ").append(row.mark().kind().label());
        return text.append('.').toString();
    }

    private static String reason(Pullback row) {
        String brief = PullbackText.reason(row);
        if (row.finding().state() == CauseFinding.State.FOUND && brief.equals(row.finding().brief())) return cause(row.finding().causes().getFirst());
        return brief.isEmpty() ? "noch nicht gesucht" : brief;
    }

    private static String fall(Pullback row) {
        PullbackDrop drop = row.drop();
        return PullbackText.percent(drop.percent()) + " " + row.span().phrase() + " (" + PullbackText.way(drop, row.stock().currency()) + ")";
    }

    /** "abwarten (fällt noch)". */
    private static String verdict(PullbackVerdict verdict) {
        return verdict.stance().label() + (verdict.reason().isEmpty() ? "" : " (" + verdict.reason() + ")");
    }

    /** A date closes with a full stop of its own. */
    private static String sentence(String text) {
        return text.endsWith(".") ? text : text + ".";
    }

    // ---- one stock

    /** Everything about one fall with its evidence; what is missing is said and not left out. */
    public static String of(PullbackCase found, String product) {
        Pullback row = found.pullback();
        PullbackDrop drop = row.drop();
        String currency = row.stock().currency();
        List<String> lines = new ArrayList<>();
        lines.add(sentence(row.stock().name() + " (" + row.isin() + "): " + fall(row) + ", " + (drop.running() ? "Kurs vom " + PullbackText.time(drop.priceAt()) : "Schlusskurs vom " + PullbackText.day(drop.until()))
                + (row.span() == PullbackSpan.TODAY || !drop.fell() ? "" : ", schlimmster Tag " + PullbackText.day(drop.worstDay()) + " mit " + PullbackText.percent(drop.worstPercent()))));
        String others = spans(found);
        if (!others.isEmpty()) lines.add("Andere Zeiträume: " + others + ".");
        if (row.adjustment() != null) lines.add(PullbackText.adjustment(row.adjustment()) + ".");
        if (!drop.fell()) {
            // Reasons and earlier cases belong to a fall; where the price stands is worth knowing all the same.
            lines.add("In diesem Zeitraum ist der Kurs nicht gefallen, also gibt es keinen Rückgang zu erklären.");
            points("Dafür spricht", found.pros(), lines);
            points("Dagegen spricht", found.contras(), lines);
            lines.add(EvidenceText.LIMITS);
            return String.join("\n", lines);
        }
        if (row.slight()) lines.add("Das ist nicht mehr als die übliche Schwankung.");
        if (row.parts() != null) lines.add("Zerlegung in Prozentpunkten: " + PullbackText.parts(row.parts()) + ". Also " + row.parts().nature().label() + ".");
        reasons(row.finding(), lines);
        if (row.finding().grave().isEmpty()) cases(row.cases(), product, lines);
        else lines.add("Ähnliche Fälle und ein Einstieg: keine Angabe, mit einem gewöhnlichen Rückgang ist das nicht zu vergleichen.");
        points("Dafür spricht", found.pros(), lines);
        points("Dagegen spricht", found.contras(), lines);
        if (found.plan() != null) lines.add(plan(found.plan(), currency));
        if (row.verdict() != null) lines.add("Einschätzung: " + verdict(row.verdict()) + ". Das ist eine Einordnung aus Daten, keine Empfehlung.");
        if (row.mark() != null) lines.add("Der Nutzer hat diesen Rücksetzer am " + PullbackText.day(row.mark().markedDay()) + " " + row.mark().kind().label() + ".");
        lines.add(EvidenceText.LIMITS);
        return String.join("\n", lines);
    }

    private static String spans(PullbackCase found) {
        List<String> others = new ArrayList<>();
        for (Map.Entry<PullbackSpan, Double> each : found.changes().entrySet()) {
            if (each.getKey() != found.pullback().span()) others.add(each.getKey().label() + " " + PullbackText.percent(each.getValue()));
        }
        return String.join(", ", others);
    }

    private static void reasons(CauseFinding finding, List<String> lines) {
        switch (finding.state()) {
            case OPEN -> lines.add("Grund: noch nicht gesucht.");
            case SEARCHING -> lines.add("Grund: wird noch gesucht, bisher nichts Passendes.");
            case NONE -> lines.add("Grund: kein Grund gefunden. Nichts vermuten, sondern genau das sagen.");
            case FOUND -> {
                lines.add("Gründe mit Beleg, der wahrscheinlichste zuerst:");
                for (PullbackCause cause : finding.causes()) lines.add("  " + cause(cause));
            }
        }
        if (!finding.others().isEmpty()) {
            lines.add("Weitere Meldungen aus dieser Zeit, die keinen Grund nennen:");
            finding.others().stream().limit(OTHERS).forEach(report -> lines.add("  " + evidence(report)));
        }
        if (!finding.silent().isEmpty()) lines.add("Nicht gefragt werden konnten: " + String.join("; ", finding.silent()) + ".");
    }

    private static String cause(PullbackCause cause) {
        // "Mit dem Gesamtmarkt gefallen" and "Dividendenabschlag" need no heading.
        boolean plain = !cause.sentence().isEmpty() && (cause.reports().isEmpty() || cause.kind().reach() == CauseKind.Reach.NONE);
        StringBuilder text = new StringBuilder(plain ? cause.sentence() : cause.kind().label());
        if (!plain && !cause.sentence().isEmpty()) text.append(": ").append(cause.sentence());
        cause.reports().stream().limit(EVIDENCE).forEach(report -> text.append("; ").append(evidence(report)));
        return text.toString();
    }

    private static String evidence(CauseReport report) {
        String place = report.url().isEmpty() ? "" : ", " + report.url();
        return "„" + report.headline() + "“ (" + report.source() + ", " + PullbackText.time(report) + place + ")"
                + (report.certain() ? "" : " [nur über den Firmennamen zugeordnet]");
    }

    private static void cases(SimilarCases cases, String product, List<String> lines) {
        if (cases == null) {
            lines.add("Ähnliche Fälle: noch nicht ausgewertet.");
            return;
        }
        if (!cases.enough()) {
            lines.add("Ähnliche Fälle (" + cases.basis() + "): zu wenige Fälle (" + cases.count() + "), daraus lässt sich nichts ablesen.");
            return;
        }
        lines.add(cases.count() + " ähnliche Fälle bei " + cases.stocks() + " Aktien von " + PullbackText.month(cases.from()) + " bis " + PullbackText.month(cases.to())
                + " (" + cases.basis() + "), gekauft zur Eröffnung danach:");
        for (SimilarCases.Outcome outcome : cases.outcomes()) {
            lines.add("  nach " + outcome.sessions() + " Handelstagen: " + (outcome.count() < SimilarCases.ENOUGH ? "zu wenige Fälle"
                    : PullbackText.outcome(outcome) + ", schlechtester Fall " + PullbackText.percent(outcome.worst()) + ", " + outcome.count() + " Fälle"));
        }
        String recovery = PullbackText.recovery(cases, product);
        if (!recovery.isEmpty()) lines.add("  " + recovery);
    }

    private static void points(String title, List<PullbackPoint> points, List<String> lines) {
        if (points.isEmpty()) return;
        lines.add(title + ":");
        for (PullbackPoint point : points) lines.add("  " + point.text() + (point.basis().isEmpty() ? "" : " [" + point.basis() + "]"));
    }

    /** "Einstiegszone 82,00 $ bis 84,50 $, Stopp 79,90 $, das sind 5,4 % Risiko. Schluss über 85,10 $". */
    private static String plan(PullbackPlan plan, String currency) {
        return "Einstiegszone " + PullbackText.price(plan.entryLow(), currency) + " bis " + PullbackText.price(plan.entryHigh(), currency) + ", Stopp " + PullbackText.price(plan.stop(), currency)
                + ", das sind " + PullbackText.percent(-plan.risk()).replace("−", "") + " Risiko." + (plan.waitFor().isEmpty() ? "" : " Worauf man warten könnte: " + sentence(plan.waitFor()));
    }

    // ---- what became of them

    /** What the falls the user marked led to, dismissed ones included. */
    public static String of(List<PullbackReview> reviews) {
        if (reviews.isEmpty()) return "Der Nutzer hat noch keinen Rücksetzer angesehen, beobachtet oder verworfen, zu dem es spätere Kurse gibt.";
        StringBuilder text = new StringBuilder("Was aus den Rücksetzern wurde, die der Nutzer angesehen, beobachtet oder verworfen hat (nach ").append(PullbackReview.AFTER)
                .append(" Handelstagen, vorher der Stand jetzt):\n");
        for (PullbackReview review : reviews) {
            text.append("  ").append(PullbackText.day(review.mark().markedDay())).append(' ').append(review.mark().name()).append(", ").append(review.mark().kind().label())
                    .append(" bei ").append(PullbackText.percent(review.mark().percent())).append(' ').append(review.mark().span().phrase()).append(": seitdem ")
                    .append(PullbackText.percent(review.percent())).append(" nach ").append(review.due() ? PullbackReview.AFTER : review.sessions()).append(" Handelstagen");
            if (review.market() != null) text.append(", Markt ").append(PullbackText.percent(review.market()));
            if (!review.mark().verdict().isEmpty()) text.append(". Damals eingeschätzt als „").append(review.mark().verdict()).append('“');
            text.append(".\n");
        }
        return text.toString();
    }
}
