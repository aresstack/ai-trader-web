package com.aresstack.aitrader.application.insight;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.domain.insight.Hypothesis;
import com.aresstack.aitrader.domain.insight.Hypothesis.Direction;
import com.aresstack.aitrader.domain.insight.Threshold;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** What there is to say about a hypothesis in the user's words, the same in the window, in a copied text and for an advisor. */
public final class HypothesisWords {
    private HypothesisWords() {
    }

    public static LocalDate today(Instant now) {
        return LocalDate.ofInstant(now, HypothesisPage.ZONE);
    }

    /** What it expects, e.g. "Erwartet werden fallende Kurse". */
    public static String expected(Hypothesis hypothesis) {
        return hypothesis.direction() == Direction.OPEN ? "Eine Richtung ist nicht festgelegt" : "Erwartet werden " + hypothesis.direction().label();
    }

    /** How long it runs, e.g. "bis 2. Juni"; empty when no time was given. */
    public static String time(HypothesisPage page, LocalDate today) {
        if (page.hypothesis().horizon().isBlank()) return "";
        return page.until().map(end -> (end.isBefore(today) ? "Zeitraum endete am " : "bis ") + BriefingText.day(end, today)).orElse("Zeitraum: " + page.hypothesis().horizon());
    }

    /** A close with its day, e.g. "83,70 € am 24. Dezember". */
    public static String price(PriceCourse course, PriceCourse.Point point, LocalDate today) {
        return BriefingText.price(point.close(), course.currency()) + " am " + BriefingText.day(point.day(), today);
    }

    /** Whether the price went as expected; empty when nothing was expected. */
    public static String verdict(PriceCourse course, Direction direction) {
        if (direction == Direction.OPEN) return "";
        return course.asExpected(direction).map(expected -> expected ? "wie erwartet" : "anders als erwartet").orElse("unverändert");
    }

    /** How far the price ran against the expectation in between; empty when it never did, or nothing was expected. */
    public static String against(PriceCourse course, Direction direction) {
        double most = course.against(direction);
        return most <= 0 ? "" : "Zwischendurch bis zu " + BriefingText.percent(most) + (direction == Direction.RISING ? " unter" : " über") + " dem Kurs vom Anfang";
    }

    /** What would refute it; one that is measured as a sentence instead of the fixed form it is entered in. */
    public static String wording(Criterion criterion) {
        return criterion.measure() == null ? criterion.wording().replaceFirst("[.\\s]+$", "") : wording(criterion.measure(), criterion.currency());
    }

    /**
     * A threshold as a sentence, e.g. "Demo Chip AG steigt um mehr als 10 %".
     *
     * @param currency of the prices of the security; empty while it is not known
     */
    public static String wording(Threshold measure, String currency) {
        String name = measure.security().name();
        if (measure.measure() == Threshold.Measure.PRICE) {
            return name + " schließt " + (measure.above() ? "über " : "unter ") + (currency.isEmpty() ? BriefingText.number(measure.value(), 3) : BriefingText.price(measure.value(), currency));
        }
        BigDecimal value = measure.value();
        if (value.signum() == 0) return name + " steht im " + (measure.above() ? "Plus" : "Minus");
        String size = BriefingText.number(value.abs(), 2) + " %";
        if (measure.above() == value.signum() > 0) return name + (measure.above() ? " steigt" : " fällt") + " um mehr als " + size;
        return name + " steht weniger als " + size + " im " + (value.signum() > 0 ? "Plus" : "Minus");
    }

    /** What is known about a criterion by now, e.g. "eingetreten am 16. Dezember bei 82,30 €". */
    public static String state(Criterion criterion, LocalDate today) {
        return switch (criterion.state()) {
            case MET -> "eingetreten am " + BriefingText.day(criterion.met().day(), today) + " bei " + BriefingText.price(criterion.met().close(), criterion.course().currency());
            case NOT_MET -> "nicht eingetreten, zuletzt " + (criterion.measure().measure() == Threshold.Measure.PRICE
                    ? BriefingText.price(criterion.course().end().close(), criterion.course().currency()) : BriefingText.signed(criterion.now()));
            case UNMEASURED -> "noch nicht prüfbar, seitdem liegt kein Schlusskurs vor";
            case YOURS -> "selbst zu prüfen";
        };
    }
}
