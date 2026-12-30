package com.aresstack.aitrader.domain.replay;

import com.aresstack.aitrader.domain.replay.ReplayResult.Ending;

import java.util.List;

import static com.aresstack.aitrader.domain.replay.ReplayWords.days;
import static com.aresstack.aitrader.domain.replay.ReplayWords.number;
import static com.aresstack.aitrader.domain.replay.ReplayWords.percent;
import static com.aresstack.aitrader.domain.replay.ReplayWords.signed;

/**
 * Two sentences on a case that is over, by rules and without a language model: what could be seen
 * on the day asked about, and what became of the decision. Every figure in them is computed from
 * the course; where a sign is only what the textbook says, the sentence says "oft".
 */
final class ReplayRemarks {
    /** A move smaller than this, in percent, is not worth a sentence of its own. */
    private static final double SMALL = 1;

    private final ReplayCase given;
    private final CourseFigures figures;
    private final ReplayCosts costs;
    private final ReplayResult result;
    private final double factor;
    private final int moment;

    private ReplayRemarks(ReplayCase given, CourseFigures figures, ReplayCosts costs, ReplayResult result, double factor) {
        this.given = given;
        this.figures = figures;
        this.costs = costs;
        this.result = result;
        this.factor = factor;
        this.moment = given.moment();
    }

    /**
     * @param factor turns the course's prices into the ones shown
     * @param offers what became of the warrants to choose from; empty in all other exercises
     * @param chosen id of the user's answer
     */
    static List<String> of(ReplayCase given, CourseFigures figures, ReplayCosts costs, ReplayResult result, double factor, List<OfferCourse> offers, String chosen) {
        ReplayRemarks remarks = new ReplayRemarks(given, figures, costs, result, factor);
        return switch (given.exercise()) {
            case FALLING_KNIFE -> List.of(remarks.knife(), remarks.trade());
            case BREAKOUT -> List.of(remarks.breakout(), remarks.trade());
            case STOP -> List.of(remarks.whereTheStopLay(), remarks.whatTheStopDid());
            case SELLING -> List.of(remarks.trade(), remarks.followingStop());
            case TREND, PATTERN -> List.of(given.hint(), remarks.whatCame());
            case WARRANT -> OfferRemarks.of(given, figures, offers, chosen);
        };
    }

    /** Whether the decision was right, in the words one would say it. */
    static String verdict(ReplayCase given, CourseFigures figures, ReplayResult result, List<OfferCourse> offers, String chosen) {
        boolean right = result.right();
        return switch (given.exercise().play()) {
            case TRADE -> result.bought() ? right ? "Gut gekauft" : "Der Kauf ging schief" : right ? "Richtig ausgelassen" : "Chance verpasst";
            case STOP -> right ? "Guter Stopp" : result.ending() == Ending.STOPPED ? "Der Stopp griff zu früh" : "Der Stopp lag zu weit weg";
            case HOLD -> switch (result.ending()) {
                case SOLD -> right ? "Gut verkauft" : "Zu früh verkauft";
                case STOPPED -> right ? "Der Stopp saß richtig" : "Der Stopp griff zu früh";
                default -> right ? "Richtig gehalten" : "Zu lange gehalten";
            };
            case NAME -> given.choices().stream().filter(choice -> choice.id().equals(given.answer())).map(ReplayChoice::label).findFirst()
                    .map(label -> (right ? "Richtig: " : "Richtig wäre: ") + label).orElse(right ? "Richtig" : "Nicht richtig");
            case PICK -> OfferRemarks.verdict(given, figures, offers, chosen);
        };
    }

    // ---- what could be seen

    private String knife() {
        int lowDay = figures.lowestDay(moment, 30);
        int since = moment - lowDay;
        double turnover = 0;
        for (int i = moment - 2; i <= moment; i++) if (figures.turnover(i) > turnover) turnover = figures.turnover(i);
        if (since == 0 && figures.closedAt(moment) < 0.35) {
            return "Der Kurs schloss am Stichtag nahe seinem Tagestief und so tief wie seit 30 Tagen nicht, die Verkäufer waren noch in der Überzahl.";
        }
        if (since <= 3 && turnover >= 2 && figures.closedAt(moment) >= 0.5) {
            return "Am Tief war der Umsatz " + number(turnover) + "-mal so hoch wie üblich und der Kurs erholte sich bis zum Schluss, "
                    + "so sieht es oft aus, wenn die letzten Verkäufer aufgeben.";
        }
        if (since >= 3 && figures.close(moment) > figures.close(lowDay)) {
            return "Seit " + since + " Tagen gab es kein neues Tief mehr, der Kurs hatte sich schon um "
                    + percent((figures.close(moment) / figures.low(lowDay) - 1) * 100) + " davon gelöst.";
        }
        double line = figures.average(moment, 200);
        if (line > 0 && figures.close(moment) > line) {
            return "Trotz des Rückgangs lag der Kurs noch über der 200-Tage-Linie, der lange Aufwärtstrend war also nicht gebrochen.";
        }
        if (line > 0 && figures.close(moment) < line * 0.9) {
            return "Der Kurs lag schon " + percent((1 - figures.close(moment) / line) * 100)
                    + " unter der 200-Tage-Linie, das war mehr als ein kurzer Rücksetzer.";
        }
        return "In 20 Tagen war der Kurs um " + percent(figures.change(moment, 20)) + " gefallen, ein klares Zeichen der Umkehr fehlte am Stichtag.";
    }

    private String breakout() {
        double turnover = figures.turnover(moment);
        String sign = turnover >= 1.5 ? "Der Ausbruch kam mit dem " + number(turnover) + "-fachen Umsatz"
                : turnover > 0 && turnover <= 1.1 ? "Der Ausbruch kam ohne besonderen Umsatz"
                : "Der Ausbruch führte den Kurs " + percent((figures.close(moment) / given.level() - 1) * 100) + " über das alte Hoch";
        int back = -1;
        double below = given.level() - 0.25 * figures.usualRange(moment);
        for (int i = moment + 1; i <= Math.min(given.end(), moment + 10) && back < 0; i++) if (figures.close(i) < below) back = i;
        if (back >= 0) return sign + ", doch nach " + days(back - moment) + " schloss der Kurs wieder darunter: Er war falsch.";
        return sign + ", und zehn Tage lang fiel der Kurs nicht wieder darunter: Er war echt.";
    }

    private String whereTheStopLay() {
        double stop = result.entry() - result.stopRange() * figures.usualRange(moment) * factor;
        double low = figures.lastLow(moment, 30) * factor;
        String usual = percent(figures.usualRange(moment) / figures.close(moment) * 100);
        if (result.stopRange() < ReplaySession.TIGHT_STOP) {
            return "Dein Stopp lag " + percent((1 - stop / result.entry()) * 100) + " unter dem Kauf, das schwankt die Aktie an einem gewöhnlichen Tag ("
                    + usual + ").";
        }
        if (result.stopRange() > ReplaySession.WIDE_STOP) {
            return "Dein Stopp lag " + number(result.stopRange()) + " übliche Tagesschwankungen entfernt, so weit weg schützt er kaum noch.";
        }
        if (stop <= low && stop >= low * 0.96) {
            return "Dein Stopp lag knapp unter dem letzten Tief bei " + ReplayWords.price(low) + ", also dort, wo der Grund für den Kauf wegfällt.";
        }
        if (stop > low) {
            return "Dein Stopp lag über dem letzten Tief bei " + ReplayWords.price(low) + ", da reicht schon ein Rücklauf dorthin.";
        }
        return "Dein Stopp lag " + number(result.stopRange()) + " übliche Tagesschwankungen unter dem Kauf, das lässt der Aktie Luft.";
    }

    // ---- what became of it

    private String whatTheStopDid() {
        ReplaySession.Outcome other = ReplaySession.withStop(figures, moment, given.end(), figures.lastLow(moment, 30) * 0.99);
        double otherwise = costs.result(result.entry(), other.exit() * factor);
        if (result.ending() == Ending.STOPPED && Math.abs(result.afterwards()) <= SMALL) {
            return "Nach " + days(result.exitDay()) + " griff er, danach tat sich bis zum Ende nicht mehr viel.";
        }
        if (result.ending() == Ending.STOPPED && result.afterwards() <= 0) {
            return "Nach " + days(result.exitDay()) + " griff er, danach fiel der Kurs bis zum Ende noch um " + percent(result.afterwards())
                    + ": Er hat dir Geld gespart.";
        }
        if (result.ending() == Ending.STOPPED) {
            double low = figures.lastLow(moment, 30) * factor, stop = result.entry() - result.stopRange() * figures.usualRange(moment) * factor;
            return "Nach " + days(result.exitDay()) + " griff er, danach stieg der Kurs wieder um " + percent(result.afterwards())
                    + (stop <= low * 1.001 ? ": Das passiert auch mit guten Stopps."
                    : other.stopped() ? "; auch knapp unter dem letzten Tief hätte er nicht gehalten."
                    : "; knapp unter dem letzten Tief hätte er gehalten und am Ende " + signed(otherwise) + " gebracht.");
        }
        if (result.percent() > 0) return "Er hielt, und am Ende blieben dir nach Gebühren " + signed(result.percent()) + ".";
        if (result.right()) {
            return result.percent() > -5 ? "Er musste nicht greifen, der Verlust blieb mit " + percent(result.percent()) + " klein."
                    : "Er griff nicht, am Ende stand ein Verlust von " + percent(result.percent()) + ".";
        }
        if (other.stopped() && otherwise > result.percent() + SMALL) {
            return "Knapp unter dem letzten Tief hätte er den Verlust auf " + percent(otherwise) + " begrenzt, so wurden es " + percent(result.percent()) + ".";
        }
        return "Er griff nie, und am Ende stand ein Verlust von " + percent(result.percent()) + ".";
    }

    private String trade() {
        double after = result.afterwards();
        String size = percent(after);
        return switch (result.ending()) {
            case LEFT -> {
                double change = given.heldChange();
                if (change < -SMALL) yield "Liegen lassen war richtig: Bis zum Ende verlor der Kurs " + percent(change) + ".";
                if (result.right()) yield "Liegen lassen war richtig: Nach Gebühren wäre nichts übrig geblieben.";
                yield "Diesmal wäre der Kauf aufgegangen: Bis zum Ende stieg der Kurs um " + percent(change) + ".";
            }
            case TARGET -> "Dein Ziel war nach " + days(result.holdingDays()) + " erreicht" + (after > SMALL
                    ? ", danach lief der Kurs noch um " + size + " weiter." : after < -SMALL
                    ? ", gerade rechtzeitig: Danach gab der Kurs um " + size + " nach." : ", danach tat sich nicht mehr viel.");
            case STOPPED -> stopped(after, size);
            case SOLD -> {
                if (Math.abs(after) <= SMALL) yield "Nach deinem Verkauf tat sich bis zum Ende nicht mehr viel.";
                if (result.percent() > 0) {
                    yield after > 0 ? "Nach deinem Verkauf stieg der Kurs noch um " + size + ", da war mehr drin."
                            : "Gut ausgestiegen: Danach fiel der Kurs um " + size + ".";
                }
                yield after > 0 ? "Nach deinem Verkauf drehte der Kurs und stieg um " + size + "."
                        : "Gut, dass du den Verlust klein gehalten hast: Danach fiel der Kurs noch um " + size + ".";
            }
            case LAST_DAY -> {
                double left = (result.exit() / result.entry() - 1) * 100;
                if (result.percent() <= 0) {
                    yield result.best() > 5 ? "Zwischendurch warst du " + percent(result.best()) + " im Plus, am Ende war davon nichts mehr übrig."
                            : "Der Kurs kam in " + days(result.holdingDays()) + " nicht voran, dein Geld lag solange fest.";
                }
                yield result.best() - left > Math.max(4, left / 2)
                        ? "Von zwischendurch " + percent(result.best()) + " Gewinn blieben am Ende " + percent(left) + "."
                        : "Dranbleiben hat sich gelohnt: Am letzten Tag stand die Aktie nahe ihrem höchsten Kurs.";
            }
            case ANSWERED -> "";
        };
    }

    private String stopped(double after, String size) {
        if (given.exercise() == ReplayExercise.SELLING && result.percent() > 0) {
            return after > SMALL ? "Dein mitgezogener Stopp hat den Gewinn gesichert, danach stieg der Kurs allerdings noch um " + size + "."
                    : "Dein mitgezogener Stopp hat den Gewinn gesichert" + (after < -SMALL ? ", danach fiel der Kurs um " + size + "." : ".");
        }
        if (after < -SMALL) return "Der Stopp hat geholfen: Danach fiel der Kurs noch um " + size + ".";
        if (figures.close(given.end()) * factor > result.entry()) {
            return result.stopRange() < 1.8 ? "Die Richtung stimmte, aber der Stopp lag nur " + number(result.stopRange())
                    + " übliche Tagesschwankungen entfernt und griff zu früh."
                    : "Die Richtung stimmte, nur ging es vorher noch einmal unter deinen Stopp. Das passiert auch bei guten Stopps.";
        }
        return "Nach dem Stopp erholte sich der Kurs etwas, über deinen Kaufkurs kam er bis zum Ende nicht mehr.";
    }

    /** What a stop pulled up below the lowest price of ten days would have made of the same share. */
    private String followingStop() {
        double exit = figures.close(given.end());
        int day = given.end();
        for (int i = moment + 1; i <= given.end(); i++) {
            double stop = figures.lowest(i - 1, 10);
            if (figures.low(i) > stop) continue;
            exit = Math.min(figures.open(i), stop);
            day = i;
            break;
        }
        double other = costs.result(result.entry(), exit * factor);
        if (other > result.percent() + SMALL) {
            boolean sooner = day - moment < result.exitDay();
            return "Ein Stopp, den du immer unter das Tief der letzten zehn Tage ziehst, hätte " + (sooner ? "schon an Tag " + (day - moment) + " verkauft"
                    : "dich bis " + (day == given.end() ? "zum Schluss" : "Tag " + (day - moment)) + " dabeigelassen") + ": " + signed(other) + ".";
        }
        if (result.percent() > other + SMALL) {
            return "Mit einem Stopp, der immer unter dem Tief der letzten zehn Tage liegt, "
                    + (Math.abs(other) < 0.05 ? "wäre nichts übrig geblieben." : "wären es nur " + signed(other) + " geworden.");
        }
        return "Ein mitgezogener Stopp unter dem Tief der letzten zehn Tage hätte fast dasselbe gebracht (" + signed(other) + ").";
    }

    private String whatCame() {
        double change = given.heldChange();
        String size = signed(change) + " in " + days(given.end() - moment);
        if (given.expected() == 0) {
            int from = moment - Math.max(1, given.span()) + 1;
            double high = figures.highest(moment, moment - from + 1), low = figures.lowest(moment, moment - from + 1), last = figures.close(given.end());
            if (last > high) return "Danach brach der Kurs nach oben aus: " + size + ".";
            if (last < low) return "Danach brach der Kurs nach unten aus: " + size + ".";
            return "Danach blieb der Kurs in derselben Spanne (" + size + ").";
        }
        if (Math.abs(change) <= 2) return "Danach trat der Kurs auf der Stelle (" + size + ").";
        boolean asExpected = change > 0 == given.expected() > 0;
        if (given.exercise() == ReplayExercise.TREND) {
            return asExpected ? "Danach lief der Trend weiter: " + size + "." : "Danach war der Trend erst einmal vorbei: " + size + ".";
        }
        return asExpected ? "Danach ging es so weiter, wie das Lehrbuch es erwartet: " + size + "."
                : "Danach kam es anders, als das Lehrbuch erwartet: " + size + ".";
    }
}
