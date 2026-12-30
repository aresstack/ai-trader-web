package com.aresstack.aitrader.analysis.pullback;

import com.aresstack.aitrader.application.pullback.PullbackText;
import com.aresstack.aitrader.domain.pullback.CauseFinding;
import com.aresstack.aitrader.domain.pullback.CauseKind;
import com.aresstack.aitrader.domain.pullback.PriceAdjustment;
import com.aresstack.aitrader.domain.pullback.PullbackCause;
import com.aresstack.aitrader.domain.pullback.PullbackDrop;
import com.aresstack.aitrader.domain.pullback.PullbackFacts;
import com.aresstack.aitrader.domain.pullback.PullbackNature;
import com.aresstack.aitrader.domain.pullback.PullbackParts;
import com.aresstack.aitrader.domain.pullback.PullbackPlan;
import com.aresstack.aitrader.domain.pullback.PullbackPoint;
import com.aresstack.aitrader.domain.pullback.PullbackSpan;
import com.aresstack.aitrader.domain.pullback.PullbackTrend;
import com.aresstack.aitrader.domain.pullback.PullbackTrend.Turn;
import com.aresstack.aitrader.domain.pullback.PullbackVerdict;
import com.aresstack.aitrader.domain.pullback.PullbackVerdict.Stance;
import com.aresstack.aitrader.domain.pullback.SimilarCases;
import com.aresstack.aitrader.domain.pullback.SimilarCases.Outcome;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Weighs what is known about a fall. Every argument names the figure it rests on, and the verdict
 * is one of three attitudes with its main reason; it is no forecast and no advice to buy.
 */
final class Judge {
    /** Days until the next quarterly figures within which they decide more than any chart. */
    private static final int REPORT_SOON = 5;
    private static final int REPORT_NEAR = 14;
    /** Distance below the 200-day average in percent from which a falling price is a falling knife. */
    private static final double FAR_BELOW = -20;
    /** Difference to the usual course in percentage points that is worth mentioning. */
    private static final double EDGE = 1;
    private static final double CLEARLY_WORSE = -2;
    private static final double SOLID = 40, INDEBTED = 20;
    /** Change of the profit within a year in percent that says something about the business. */
    private static final double GROWING = 10, SHRINKING = -15;
    private static final double RUSH = 2.5;
    private static final double WIDE_STOP = 12;

    private static final String PRICES = "Tageskurse";

    /** Everything a judgement can rest on; each part but the fall and its span may be null while it is not known. */
    record Facts(PullbackSpan span, PullbackDrop drop, String currency, PullbackParts parts, PriceAdjustment adjustment, PullbackTrend trend, PullbackPlan plan,
                 SimilarCases cases, CauseFinding finding, PullbackFacts company, LocalDate today) {
        /** The kind of reason that decides: one over which everything may be lost, otherwise the most convincing one; null without any. */
        CauseKind cause() {
            return deciding().map(PullbackCause::kind).orElse(null);
        }

        Optional<PullbackCause> deciding() {
            return finding == null ? Optional.empty() : finding.grave().or(finding::leading);
        }

        boolean grave() {
            return finding != null && finding.grave().isPresent();
        }

        /** The kind of reason that changes what the company is worth for longer; null without one. */
        CauseKind lasting() {
            CauseKind kind = cause();
            return kind != null && kind.reach() == CauseKind.Reach.LASTING ? kind : null;
        }

        /** Distance to the 200-day average in percent; null when there is none. */
        Double distance() {
            return trend == null ? null : trend.distance200(drop.price());
        }

        /** The outcome after 20 days when there are enough cases for one; null otherwise. */
        Outcome later() {
            if (cases == null || !cases.enough()) return null;
            return cases.after(20).filter(outcome -> outcome.count() >= SimilarCases.ENOUGH).orElse(null);
        }

        /** Days until the next figures; null when unknown or past. */
        Long untilReport() {
            if (company == null || company.nextReport() == null || today == null || company.nextReport().isBefore(today)) return null;
            return ChronoUnit.DAYS.between(today, company.nextReport());
        }
    }

    private Judge() {
    }

    /** @return null when the price is not lower or when too little is known */
    static PullbackVerdict verdict(Facts facts) {
        if (!facts.drop().fell()) return null;
        if (facts.adjustment() != null && facts.adjustment().explains(facts.drop().percent())) {
            return new PullbackVerdict(Stance.NO_LOSS, facts.adjustment().kind().label());
        }
        if (facts.grave()) return grave(facts.cause());
        if (facts.trend() == null) return null;
        Turn turn = facts.trend().turn();
        Double distance = facts.distance();
        boolean below = distance != null && distance < 0;
        CauseKind lasting = facts.lasting();
        Outcome later = facts.later();
        boolean worse = later != null && later.edge() <= CLEARLY_WORSE && later.higher() < later.usualHigher();
        if (turn == Turn.FALLING && below && lasting != null) return avoid(lasting.label() + ", fällt noch und liegt unter dem 200-Tage-Schnitt");
        if (turn == Turn.FALLING && below && distance <= FAR_BELOW) return avoid("fallendes Messer, " + whole(-distance) + " % unter dem 200-Tage-Schnitt");
        if (worse && turn != Turn.TURNED) return avoid("ähnliche Fälle liefen danach schlechter als üblich");
        Long report = facts.untilReport();
        if (report != null && report <= REPORT_SOON) return wait("Quartalszahlen " + in(report));
        if (lasting != null) return wait(lasting.label() + (turn == Turn.FALLING ? ", fällt noch" : ", das wirkt länger nach"));
        // It neither got cheap nor needs a reason, however good the chart looks.
        if (facts.span().slight(facts.drop().percent())) return wait("nur ein kleiner Rückgang");
        boolean supported = facts.trend().support() != null;
        if (turn != Turn.FALLING && (!below || supported)) {
            return look((turn == Turn.TURNED ? "hat gedreht" : "fängt sich") + (below ? " an einer Unterstützung" : distance == null ? "" : ", Aufwärtstrend hält"));
        }
        if (later != null && later.edge() >= EDGE && !below) return look("im Aufwärtstrend, ähnliche Fälle holten auf");
        if (turn == Turn.FALLING) return wait(below ? "fällt noch, unter dem 200-Tage-Schnitt" : "fällt noch");
        return wait("unter dem 200-Tage-Schnitt");
    }

    /** Where shareholders may end up with nothing no chart makes a good moment to buy. */
    private static PullbackVerdict grave(CauseKind kind) {
        return avoid(kind.label() + (kind == CauseKind.INSOLVENCY ? ", für Aktionäre bleibt oft nichts übrig" : ", auf die Zahlen ist gerade kein Verlass"));
    }

    private static PullbackVerdict look(String reason) {
        return new PullbackVerdict(Stance.LOOK, reason);
    }

    private static PullbackVerdict wait(String reason) {
        return new PullbackVerdict(Stance.WAIT, reason);
    }

    private static PullbackVerdict avoid(String reason) {
        return new PullbackVerdict(Stance.AVOID, reason);
    }

    // ---- arguments

    static List<PullbackPoint> points(Facts facts) {
        List<PullbackPoint> points = new ArrayList<>();
        if (facts.adjustment() != null && facts.adjustment().explains(facts.drop().percent())) {
            points.add(PullbackPoint.pro(3, "Kein echter Verlust: " + facts.adjustment().kind().label() + (facts.adjustment().detail().isEmpty() ? "" : " " + facts.adjustment().detail()),
                    facts.adjustment().certain() ? "Ereigniskalender" : PRICES));
        }
        trend(facts, points);
        parts(facts, points);
        cases(facts, points);
        cause(facts, points);
        company(facts, points);
        // No chart and no figure of last year speaks for a company that may be lost.
        if (facts.grave()) points.removeIf(PullbackPoint::speaksFor);
        points.sort(Comparator.comparingInt(PullbackPoint::weight).reversed());
        return points;
    }

    private static void trend(Facts facts, List<PullbackPoint> points) {
        PullbackTrend trend = facts.trend();
        if (trend == null) return;
        String since = trend.sessionsSince() == 1 ? "Seit gestern" : "Seit " + trend.sessionsSince() + " Handelstagen";
        points.add(switch (trend.turn()) {
            case TURNED -> PullbackPoint.pro(3, "Hat gedreht: Schluss über dem Hoch des Vortags, Tief am " + PullbackText.day(trend.lowDay()), PRICES);
            case STEADYING -> PullbackPoint.pro(2, trend.sessionsSince() == 0 ? "Hat sich vom Tief des Tages deutlich erholt" : since + " kein neues Tief", PRICES);
            case FALLING -> PullbackPoint.contra(3, facts.span().notable(facts.drop().percent()) ? "Fallendes Messer: macht noch neue Tiefs" : "Fällt noch: macht neue Tiefs", PRICES);
        });
        Double distance = facts.distance();
        if (distance != null) {
            points.add(distance >= 0 ? PullbackPoint.pro(2, whole(distance) + " % über dem 200-Tage-Schnitt, der Aufwärtstrend hält", PRICES)
                    : PullbackPoint.contra(distance <= FAR_BELOW ? 3 : 2, whole(-distance) + " % unter dem 200-Tage-Schnitt", PRICES));
        }
        if (trend.support() != null) {
            String price = PullbackText.price(trend.support(), facts.currency());
            points.add(PullbackPoint.pro(trend.supportDays() > 1 ? 2 : 1, trend.supportDays() > 1
                    ? "Unterstützung bei " + price + ", dort drehte der Kurs schon " + trend.supportDays() + "-mal" : "Jahrestief bei " + price + " in der Nähe", PRICES));
        }
        if (trend.volumeRatio() != null && trend.volumeRatio() >= RUSH) {
            String times = String.format(java.util.Locale.GERMANY, "%.1f", trend.volumeRatio());
            points.add(trend.turn() == Turn.FALLING ? PullbackPoint.contra(2, "Fiel mit dem " + times + "-Fachen des üblichen Umsatzes", PRICES)
                    : PullbackPoint.pro(1, "Ausverkauf mit dem " + times + "-Fachen des üblichen Umsatzes, danach kam kein neues Tief", PRICES));
        }
        if (facts.plan() != null && facts.plan().risk() >= WIDE_STOP) {
            points.add(PullbackPoint.contra(1, "Der Stopp liegt " + whole(facts.plan().risk()) + " % unter dem Einstieg", PRICES));
        }
    }

    private static void parts(Facts facts, List<PullbackPoint> points) {
        PullbackParts parts = facts.parts();
        if (parts == null || facts.drop().percent() >= 0) return;
        PullbackNature nature = parts.nature();
        if (nature == PullbackNature.WITH_MARKET || nature == PullbackNature.WITH_SECTOR) {
            points.add(PullbackPoint.pro(2, "Kaum eigene Schwäche: " + PullbackText.points(parts.total() - parts.company()) + " von " + PullbackText.points(parts.total())
                    + " Punkten kommen " + (nature == PullbackNature.WITH_SECTOR ? "von Markt und Branche" : "vom Markt"), PRICES));
        } else if (nature == PullbackNature.ALONE && parts.total() < -3) {
            points.add(PullbackPoint.contra(1, "Allein gefallen: " + PullbackText.points(Math.max(parts.company(), parts.total())) + " von " + PullbackText.points(parts.total())
                    + " Punkten kommen von der Firma", PRICES));
        }
    }

    private static void cases(Facts facts, List<PullbackPoint> points) {
        Outcome later = facts.later();
        if (later == null || Math.abs(later.edge()) < EDGE) return;
        String text = facts.cases().count() + " ähnliche Fälle: nach 20 Tagen im Mittel " + PullbackText.percent(later.mean()) + " (sonst " + PullbackText.percent(later.usualMean()) + ")";
        points.add(later.edge() > 0 ? PullbackPoint.pro(2, text, "Kursdatenbank") : PullbackPoint.contra(later.edge() <= CLEARLY_WORSE ? 3 : 2, text, "Kursdatenbank"));
    }

    private static void cause(Facts facts, List<PullbackPoint> points) {
        CauseKind lasting = facts.lasting();
        if (lasting != null) {
            points.add(PullbackPoint.contra(3, lasting.label() + switch (lasting) {
                case GUIDANCE -> ": Die Firma selbst rechnet mit weniger";
                case CAPITAL -> ": Der Gewinn verteilt sich auf mehr Aktien";
                case INSOLVENCY -> ": Für Aktionäre bleibt dabei oft nichts übrig";
                case ACCOUNTS -> ": Auf die Zahlen der Firma ist gerade kein Verlass";
                case DRUG -> ": Einnahmen, mit denen viele rechneten, kommen später oder nie";
                case ORDER_LOST -> ": Dieser Umsatz fehlt auch in den nächsten Quartalen";
                case DIVIDEND_CUT -> ": Die Firma braucht das Geld selbst";
                default -> ": Ausgang und Kosten sind offen";
            }, source(facts)));
        } else if (facts.cause() != null) {
            PullbackPoint point = passing(facts.cause(), source(facts));
            if (point != null) points.add(point);
        } else if (facts.finding() != null && facts.finding().state() == CauseFinding.State.NONE && facts.drop().percent() <= -4) {
            points.add(PullbackPoint.contra(1, "Kein Grund gefunden, der Rückgang ist nicht erklärt", ""));
        }
    }

    /** What to keep in mind about a reason that goes by; null when the headline says it all. */
    private static PullbackPoint passing(CauseKind kind, String source) {
        return switch (kind) {
            case SHORT_SELLER -> PullbackPoint.contra(2, "Leerverkäufer verdienen an fallenden Kursen, ob ihre Vorwürfe stimmen, ist offen", source);
            case INCIDENT -> PullbackPoint.contra(1, kind.label() + ": Was das kostet, steht noch nicht fest", source);
            case DELAY -> PullbackPoint.contra(1, kind.label() + ": Einnahmen kommen später als gedacht", source);
            case PURCHASE -> PullbackPoint.contra(1, kind.label() + ": Er kostet erst einmal Geld, ob er sich lohnt, zeigt sich später", source);
            case WRITE_DOWN -> PullbackPoint.pro(1, kind.label() + ": Sie senkt den Gewinn einmal, Geld fließt dabei nicht ab", source);
            case INDEX_EXIT -> PullbackPoint.pro(1, kind.label() + ": Fonds müssen verkaufen, am Geschäft ändert sich nichts", source);
            case SPIN_OFF -> PullbackPoint.pro(2, kind.label() + ": Steht der neue Teil schon als eigene Aktie im Handel, ist der Abschlag dafür kein Verlust", source);
            default -> null;
        };
    }

    private static String source(Facts facts) {
        return facts.deciding().flatMap(PullbackCause::report).map(report -> report.source()).orElse("");
    }

    private static void company(Facts facts, List<PullbackPoint> points) {
        PullbackFacts company = facts.company();
        if (company == null) return;
        Long report = facts.untilReport();
        if (report != null && report <= REPORT_NEAR) {
            points.add(PullbackPoint.contra(report <= REPORT_SOON ? 3 : 2, "Quartalszahlen am " + PullbackText.day(company.nextReport())
                    + (company.reportConfirmed() ? "" : " (erwartet)") + ": Der Kurs kann über jeden Stopp springen", "Ereigniskalender"));
        }
        if (company.equityRatio() != null) {
            String basis = "Bilanz" + (company.equityPeriod().isBlank() ? "" : " " + company.equityPeriod());
            if (company.equityRatio() >= SOLID) points.add(PullbackPoint.pro(1, "Eigenkapitalquote " + whole(company.equityRatio()) + " %, solide finanziert", basis));
            else if (company.equityRatio() < INDEBTED) points.add(PullbackPoint.contra(2, "Eigenkapitalquote nur " + whole(company.equityRatio()) + " %, hoch verschuldet", basis));
        }
        business(company.business(), points);
        PullbackFacts.Insiders insiders = company.insiders();
        if (insiders == null) return;
        String since = " seit " + PullbackText.day(insiders.since());
        if (insiders.buyers() > 0 && insiders.bought() >= insiders.sold()) {
            points.add(PullbackPoint.pro(insiders.buyers() > 1 ? 3 : 2, people(insiders.buyers()) + " aus der Führung" + (insiders.buyers() == 1 ? " kaufte" : " kauften") + since
                    + (insiders.bought() > 0 ? " für " + PullbackText.amount(insiders.bought(), insiders.currency()) : ""), "Insidermeldungen"));
        } else if (insiders.sellers() > 1 && insiders.sold() > insiders.bought()) {
            points.add(PullbackPoint.contra(1, people(insiders.sellers()) + " aus der Führung verkauften" + since
                    + (insiders.sold() > 0 ? " für " + PullbackText.amount(insiders.sold(), insiders.currency()) : ""), "Insidermeldungen"));
        }
    }

    private static void business(PullbackFacts.Business business, List<PullbackPoint> points) {
        if (business == null) return;
        String basis = business.source() + (business.until() == null ? "" : ", bis " + PullbackText.date(business.until()));
        if (business.profit() < 0) {
            points.add(PullbackPoint.contra(2, "Macht Verlust: " + PullbackText.amount(-business.profit(), business.currency()) + " in zwölf Monaten", basis));
        } else if (business.growth() != null && business.growth() >= GROWING) {
            // After a year with hardly any profit a percentage says nothing any more.
            points.add(PullbackPoint.pro(1, "Gewinn zuletzt " + (business.growth() >= 200 ? "mehr als dreimal so hoch wie" : whole(business.growth()) + " % höher als") + " ein Jahr davor", basis));
        } else if (business.growth() != null && business.growth() <= SHRINKING) {
            points.add(PullbackPoint.contra(1, "Gewinn zuletzt " + whole(-business.growth()) + " % niedriger als ein Jahr davor", basis));
        }
    }

    private static String people(int count) {
        return count == 1 ? "Eine Person" : count + " Personen";
    }

    private static String in(long days) {
        return days == 0 ? "heute" : days == 1 ? "morgen" : "in " + days + " Tagen";
    }

    private static String whole(double value) {
        return Long.toString(Math.round(value));
    }
}
