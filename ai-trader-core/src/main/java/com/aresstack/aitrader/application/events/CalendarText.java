package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.briefing.ReportReactions;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;

/** What the calendar says about an item, in a few words for a tile and in sentences for the details. */
public final class CalendarText {
    private CalendarText() {
    }

    /** The expected and reported figures of a report; null when no entry has any. */
    public static EventDetails.Earnings earnings(CalendarItem item) {
        return item.entries().stream().map(CalendarEntry::details).filter(EventDetails.Earnings.class::isInstance).map(EventDetails.Earnings.class::cast)
                .findFirst().orElse(null);
    }

    /** The key figure of an economic release; null when the item has none. */
    public static EventDetails.Economic keyFigure(CalendarItem item) {
        return item.entries().stream().map(CalendarEntry::details).filter(EventDetails.Economic.class::isInstance).map(EventDetails.Economic.class::cast)
                .filter(row -> row.actual() != null || row.consensus() != null || row.previous() != null).findFirst().orElse(null);
    }

    /** True once the result is known. */
    public static boolean published(CalendarItem item) {
        EventDetails.Earnings earnings = earnings(item);
        if (earnings != null) return earnings.epsActual() != null || earnings.revenueActual() != null;
        return item.entries().stream().anyMatch(entry -> entry.details() instanceof EventDetails.Economic row && row.actual() != null);
    }

    /** The second line of a tile: what is expected, or what came out. Empty when no source says anything. */
    public static String note(CalendarItem item) {
        return switch (item.group()) {
            case REPORT -> report(earnings(item));
            case EX_DIVIDEND -> {
                String amount = EventPhrases.dividend(item.entry().details());
                yield amount.isEmpty() ? "Ex-Tag" : "Ex-Tag, " + amount;
            }
            case DIVIDEND_PAYMENT -> {
                String amount = EventPhrases.dividend(item.entry().details());
                yield amount.isEmpty() ? "Zahltag" : "Zahltag, " + amount;
            }
            case MEETING, PRODUCT_END -> item.group().label();
            case ECONOMY, CENTRAL_BANK -> economic(keyFigure(item));
            case POLITICS, EXPIRY, HOLIDAY -> item.country();
        };
    }

    private static String report(EventDetails.Earnings earnings) {
        if (earnings == null) return "";
        String verdict = PastReport.verdict(ReportReactions.surprise(earnings));
        if (!verdict.isEmpty()) return verdict;
        if (earnings.epsActual() != null) return "Gewinn " + BriefingText.price(earnings.epsActual(), earnings.currency()) + " je Aktie";
        return earnings.epsEstimate() == null ? "" : "erwartet " + BriefingText.price(earnings.epsEstimate(), earnings.currency()) + " je Aktie";
    }

    private static String economic(EventDetails.Economic row) {
        if (row == null) return "";
        if (row.actual() != null) {
            return EconomicFigures.value(row.actual()) + (row.consensus() == null ? "" : ", erwartet " + EconomicFigures.value(row.consensus()));
        }
        if (row.consensus() != null) return "erwartet " + EconomicFigures.value(row.consensus());
        return row.previous() == null ? "" : "zuletzt " + EconomicFigures.value(row.previous());
    }

    /**
     * How the published key figure compares with the expectation and what that means, e.g. "Die Preise steigen
     * schneller als erwartet. ..."; empty before the release, without an expectation and when both are equal.
     */
    public static String meaning(CalendarItem item) {
        EventDetails.Economic row = keyFigure(item);
        if (row == null || item.topic() == null || row.actual() == null || row.consensus() == null) return "";
        int difference = compare(row);
        if (difference == 0) return "Das Ergebnis liegt genau auf der Erwartung. Die Börse hat dann meist wenig Grund zu reagieren.";
        return difference > 0 ? item.topic().higher() : item.topic().lower();
    }

    /** Published against expected, whatever period the source writes next to them; 0 when equal. */
    static int compare(EventDetails.Economic row) {
        if (row.actual() == null || row.consensus() == null || !row.actual().unit().equalsIgnoreCase(row.consensus().unit())) return 0;
        return row.actual().value().compareTo(row.consensus().value());
    }

    /** One line that says when it happens and how sure that is, e.g. "Donnerstag, 15. Januar, ab 22:00 Uhr". */
    public static String when(CalendarItem item, LocalDate today) {
        String text = EventPhrases.dayName(item.day(), today);
        String time = item.moment().shortText();
        if (!time.isEmpty()) text += ", " + (time.contains("–") ? time.replace("–", " bis ") : time) + " Uhr";
        return text;
    }

    /**
     * The whole item in one line for a reader without the window, e.g. "morgen, Mittwoch, 30. Dezember, ab 22:00 Uhr:
     * Quartalszahlen NVIDIA (Basiswert von ...), erwartet 0,85 $ je Aktie".
     */
    public static String line(CalendarItem item, LocalDate today) {
        StringBuilder text = new StringBuilder(when(item, today)).append(": ");
        if (item.group().security() && item.group() != CalendarItem.Group.EX_DIVIDEND) {
            text.append(item.group().label()).append(item.group() == CalendarItem.Group.PRODUCT_END ? " von " : " ");
        }
        text.append(item.title());
        if (item.mine()) text.append(" (").append(item.own().text()).append(')');
        String note = note(item);
        boolean said = note.isEmpty() || note.equals(item.group().label()) || note.equals(item.country());
        if (!said) text.append(", ").append(note);
        String certainty = certainty(item);
        return certainty.isEmpty() ? text.toString() : text.append(". ").append(certainty).toString();
    }

    /** How sure the day is, in words for the user; empty when it is announced and nothing contradicts it. */
    public static String certainty(CalendarItem item) {
        CalendarEntry entry = item.entry();
        if (item.conflicting()) return "Die Quellen nennen verschiedene Tage: " + item.entries().stream().filter(CalendarEntry::conflicting).findFirst().orElse(entry).conflict();
        if (item.moved()) return "Verschoben, vorher war es " + EventPhrases.weekday(entry.firstKnown().date()) + ", " + BriefingText.day(entry.firstKnown().date(), item.day()) + ".";
        if (entry.status() == EventStatus.ESTIMATED) return "Der Tag ist geschätzt, das Unternehmen hat ihn noch nicht bestätigt.";
        return "";
    }

    /** Where it comes from, e.g. "Finviz, comdirect". */
    public static String sources(CalendarItem item) {
        return item.entries().stream().flatMap(entry -> entry.sources().stream()).map(source -> source.name()).distinct().collect(Collectors.joining(", "));
    }

    /** The rows of a release with their German names, the key figure first; rows without any value only when nothing else is there. */
    public static List<Row> rows(CalendarItem item) {
        List<Row> rows = item.entries().stream().filter(entry -> entry.details() instanceof EventDetails.Economic).map(entry -> {
            EventDetails.Economic row = (EventDetails.Economic) entry.details();
            String name = item.topic() == null ? row.title() : item.topic().rowName(row.title());
            GermanMoment moment = GermanMoment.of(entry.timing()).orElse(item.moment());
            String time = moment.exact() && !moment.time().equals(item.moment().time()) ? moment.shortText() : "";
            return new Row(name, time, EconomicFigures.value(row.previous()), EconomicFigures.value(row.consensus()), EconomicFigures.value(row.actual()), compare(row));
        }).toList();
        List<Row> telling = rows.stream().filter(row -> !row.previous().isEmpty() || !row.consensus().isEmpty() || !row.actual().isEmpty() || !row.time().isEmpty()).toList();
        return telling.isEmpty() ? rows : telling;
    }

    /**
     * One figure of a release, every value ready to be shown and empty when unknown.
     *
     * @param time       time of this row when it differs from the item's
     * @param difference above (1), on (0) or below (−1) the expectation
     */
    public record Row(String name, String time, String previous, String consensus, String actual, int difference) {
    }

    /** Amount with its sign and unit for the difference to the expectation; empty when it cannot be told. */
    public static String difference(EventDetails.Economic row) {
        if (row == null || row.actual() == null || row.consensus() == null || !row.actual().unit().equalsIgnoreCase(row.consensus().unit())) return "";
        BigDecimal value = row.actual().value().subtract(row.consensus().value());
        if (value.signum() == 0) return "wie erwartet";
        return (value.signum() > 0 ? "+" : "") + EconomicFigures.value(new EventDetails.Reading(value, row.actual().unit(), ""));
    }
}
