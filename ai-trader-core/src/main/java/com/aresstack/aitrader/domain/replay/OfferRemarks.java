package com.aresstack.aitrader.domain.replay;

import com.aresstack.aitrader.domain.finder.ProductRules;
import com.aresstack.aitrader.domain.finder.ProductRules.Rule;

import java.util.List;

import static com.aresstack.aitrader.domain.replay.ReplayWords.forWeeks;
import static com.aresstack.aitrader.domain.replay.ReplayWords.number;
import static com.aresstack.aitrader.domain.replay.ReplayWords.percent;
import static com.aresstack.aitrader.domain.replay.ReplayWords.signed;

/**
 * Two sentences on a choice between warrants, by rules like {@link ReplayRemarks}: what spoke for or against the chosen
 * one on the day of the purchase, and what the share made of it.
 */
final class OfferRemarks {
    /** A move of the share smaller than this, in percent, is none. */
    private static final double SMALL = 1;

    private final int planned;
    private final List<SeenWarrant> offered;
    private final List<OfferCourse> courses;
    private final OfferCourse own, fitting;
    private final double change;

    private OfferRemarks(ReplayCase given, CourseFigures figures, List<OfferCourse> courses, String chosen) {
        this.planned = given.end() - given.moment();
        this.offered = given.offers().stream().map(offer -> offer.seen(figures, given.moment())).toList();
        this.courses = courses;
        this.own = course(chosen);
        this.fitting = course(given.answer());
        this.change = given.heldChange();
    }

    static List<String> of(ReplayCase given, CourseFigures figures, List<OfferCourse> courses, String chosen) {
        OfferRemarks remarks = new OfferRemarks(given, figures, courses, chosen);
        return List.of(remarks.onTheDay(), remarks.own == remarks.fitting ? remarks.whatTheRightOneMade() : remarks.whatTheWrongOneMade());
    }

    /** The one that fits is right even when another one happened to make more. */
    static String verdict(ReplayCase given, CourseFigures figures, List<OfferCourse> courses, String chosen) {
        OfferRemarks remarks = new OfferRemarks(given, figures, courses, chosen);
        if (remarks.own == remarks.fitting) return "Gut gewählt";
        String better = remarks.seen(remarks.fitting).name();
        return remarks.own.percent() > Math.max(0, remarks.fitting.percent()) ? "Glück gehabt, " + better + " passte besser" : better + " hätte besser gepasst";
    }

    private OfferCourse course(String id) {
        return courses.stream().filter(course -> course.id().equals(id)).findFirst().orElseThrow();
    }

    private SeenWarrant seen(OfferCourse course) {
        return offered.stream().filter(offer -> offer.id().equals(course.id())).findFirst().orElseThrow();
    }

    // ---- what could be seen

    private String onTheDay() {
        SeenWarrant warrant = seen(own);
        String name = warrant.name();
        if (own.broken().isEmpty()) {
            return name + " passte: " + warrant.weeks() + " Wochen Laufzeit für einen Plan von " + forWeeks(planned) + ", Basispreis nah am Kurs und nur "
                    + percent(warrant.spread()) + " Spanne.";
        }
        return switch (own.broken().get(0)) {
            case TERM -> "Für etwa " + forWeeks(planned) + " braucht ein Schein mindestens " + ReplayWords.weeks(ProductRules.TERM_PER_HOLDING_TIME * planned)
                    + " Wochen, " + name + " hatte nur noch " + warrant.weeks() + ": Gegen Ende schmilzt der Zeitwert am schnellsten.";
            case DELTA -> warrant.strike() > 100
                    ? "Der Basispreis von " + name + " lag " + percent(warrant.strike() - 100) + " über dem Kurs: Kommt die Aktie nicht dorthin, ist der Schein am Ende wertlos."
                    : "Der Basispreis von " + name + " lag " + percent(100 - warrant.strike()) + " unter dem Kurs: Das ist fast wie die Aktie selbst, vom Hebel bleibt wenig.";
            case VOLATILITY -> name + " rechnete mit " + number(warrant.fluctuation()) + " % Schwankung, " + seen(fitting).name() + " mit "
                    + number(seen(fitting).fluctuation()) + " %: Für dasselbe Recht hast du viel mehr bezahlt.";
            case SPREAD -> "Zwischen Kauf- und Verkaufskurs lagen bei " + name + " " + percent(warrant.spread())
                    + ", die waren in dem Moment weg, in dem du gekauft hast.";
            case PRICE, BARRIER -> name + " kostete nur " + ReplayWords.piece(warrant.ask()) + ": Da ist schon ein Cent Spanne viel Geld.";
        };
    }

    // ---- what became of it

    private String share() {
        return Math.abs(change) <= SMALL ? "Die Aktie kam nicht vom Fleck (" + signed(change) + ")" : "Die Aktie " + (change > 0 ? "stieg" : "fiel") + " um " + percent(change);
    }

    private String whatTheRightOneMade() {
        OfferCourse best = courses.stream().filter(course -> course != own).max(java.util.Comparator.comparingDouble(OfferCourse::percent)).orElseThrow();
        double percent = own.percent();
        if (best.percent() > percent && percent > 0) {
            return share() + ", da lief " + seen(best).name() + " mit " + signed(best.percent()) + " noch besser. Nach den Regeln war er trotzdem die "
                    + (dear(best) ? "teurere" : "riskantere") + " Wahl.";
        }
        if (percent > 0) return share() + ", dein Schein machte daraus " + signed(percent) + " und schlug beide anderen.";
        String others = best.percent() < percent ? "; die beiden anderen verloren noch mehr." : ".";
        if (change > SMALL) return share() + ", das reichte nicht für Zeitwert und Kosten" + others;
        if (change >= -SMALL) return share() + ", dabei verliert jeder Schein Zeitwert" + others;
        return share() + ", da hilft auch der beste Schein nicht" + others;
    }

    private String whatTheWrongOneMade() {
        double percent = own.percent();
        String name = seen(fitting).name(), otherwise = "mit " + name + " wären es " + signed(fitting.percent()) + " geworden";
        if (percent > fitting.percent()) {
            if (percent > 0) return share() + ", diesmal reichte das für " + signed(percent) + "; " + otherwise + ". Oft geht so eine Wette verloren.";
            return share() + ", da verlor dein Schein mit " + percent(percent) + " sogar etwas weniger als " + name + " (" + signed(fitting.percent()) + ").";
        }
        if (percent > 0) return share() + ", dein Schein machte daraus " + signed(percent) + "; " + otherwise + ".";
        return share() + ", dein Schein verlor " + (change > SMALL ? "trotzdem " : "") + percent(percent) + "; " + otherwise + ".";
    }

    /** Whether it only costs too much, instead of being a bet on a fast rise. */
    private static boolean dear(OfferCourse course) {
        return !course.broken().isEmpty() && (course.broken().get(0) == Rule.SPREAD || course.broken().get(0) == Rule.VOLATILITY);
    }
}
