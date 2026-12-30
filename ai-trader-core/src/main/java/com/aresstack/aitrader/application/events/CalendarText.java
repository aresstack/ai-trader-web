package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.briefing.ReportReactions;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketSession;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** What the calendar says about an item, in a few words for a tile and in sentences for the details. */
public final class CalendarText {
    private CalendarText() {
    }

    /** The expected and reported figures of a report; null when no entry has any. */
    public static EventDetails.Earnings earnings(CalendarItem item) {
        return item.entries().stream().map(CalendarEntry::details).filter(EventDetails.Earnings.class::isInstance).map(EventDetails.Earnings.class::cast)
                .findFirst().orElse(null);
    }

    /** The key figure of an economic release; null when no source states one, for exports alone say nothing about the balance of trade. */
    public static EventDetails.Economic keyFigure(CalendarItem item) {
        return item.entries().stream().map(CalendarEntry::details).filter(EventDetails.Economic.class::isInstance).map(EventDetails.Economic.class::cast)
                .filter(row -> row.actual() != null || row.consensus() != null || row.previous() != null)
                .filter(row -> item.topic() == null || item.topic().keyRow(row.title())).findFirst().orElse(null);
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
            case PRODUCT_END -> item.group().label();
            // "Außerordentliche Hauptversammlung" and "Kapitalerhöhung" say more than the kind of the date.
            case MEETING, SPLIT, CAPITAL, LISTING -> wording(item).isEmpty() ? item.group().label() : wording(item);
            case ECONOMY, CENTRAL_BANK -> economic(keyFigure(item));
            case POLITICS, EXPIRY, HOLIDAY -> item.country();
        };
    }

    /** What the source calls the date where that says more than its kind; empty otherwise. */
    public static String wording(CalendarItem item) {
        String text = item.entry().timing().rawText();
        return switch (item.group()) {
            case MEETING, SPLIT, CAPITAL, LISTING -> text.equalsIgnoreCase(item.group().label()) ? "" : text;
            // Elsewhere the source's own text is a way to write the day.
            default -> "";
        };
    }

    /**
     * What happens on a date of politics or of a central bank and why it counts, as far as whoever listed it wrote that
     * down; empty for all others.
     */
    public static String story(CalendarItem item) {
        return item.entries().stream().map(CalendarText::story).filter(text -> !text.isEmpty()).findFirst().orElse("");
    }

    /** The same for a single entry of the calendar. */
    public static String story(CalendarEntry entry) {
        String text = entry.timing().rawText();
        // Elsewhere the source's own text is a way to write the day.
        boolean sentence = text.endsWith(".") && text.split(" ").length > 4;
        return sentence && (entry.kind() == EventKind.POLITICS || entry.kind() == EventKind.CENTRAL_BANK) ? text : "";
    }

    /**
     * What the date means for a shareholder, for dates whose name says little to a beginner; empty for the others.
     *
     * @param frankfurt the trading days of the German exchanges, for the day after a German general meeting
     */
    public static String consequence(CalendarItem item, TradingCalendar frankfurt, LocalDate today) {
        return switch (item.group()) {
            case EX_DIVIDEND -> "Wer die Aktie spätestens am Handelstag davor kauft, bekommt die Dividende. Am Ex-Tag beginnt der Kurs um etwa diesen Betrag tiefer.";
            case DIVIDEND_PAYMENT -> "An diesem Tag wird die Dividende an alle gezahlt, die die Aktie vor dem Ex-Tag hatten.";
            case MEETING -> "Die Aktionäre stimmen über die Dividende und den Aufsichtsrat ab. Der Kurs bewegt sich deswegen selten." + afterMeeting(item, frankfurt, today);
            case SPLIT, CAPITAL -> CapitalStep.of(item.entry()).meaning() + " " + CapitalStep.PRODUCTS;
            case LISTING -> "Die Aktie wird zum ersten Mal an einer Börse gehandelt. In den ersten Tagen schwankt der Kurs oft stark, und es gibt keine früheren Kurse zum Vergleichen.";
            case HOLIDAY -> closed(item).isEmpty() ? "" : "Aktien von dort haben an diesem Tag keinen neuen Kurs. Scheine auf sie gibt es oft nur mit größerem Abstand zwischen Kauf- und Verkaufskurs.";
            default -> "";
        };
    }

    /** By German law the dividend belongs to whoever holds the share on the day of the ordinary meeting; the next trading day is the ex day. */
    private static String afterMeeting(CalendarItem item, TradingCalendar frankfurt, LocalDate today) {
        if (frankfurt == null || !item.entry().subject().isin().startsWith("DE") || !wording(item).isEmpty()) return "";
        LocalDate next = item.day().plusDays(1);
        while (!frankfurt.tradingDay(next)) next = next.plusDays(1);
        return " Zahlt die Firma eine Dividende, wird die Aktie am nächsten Handelstag ohne sie gehandelt, hier " + EventPhrases.on(next, today)
                + ". Der Kurs beginnt dann um etwa diesen Betrag tiefer.";
    }

    /** "London: Boxing Day" for every exchange that stays closed; empty for every other date. */
    public static List<String> closed(CalendarItem item) {
        return closings(item).map(entry -> entry.timing().rawText().isEmpty() ? city(entry) : city(entry) + ": " + entry.timing().rawText()).distinct().toList();
    }

    /** The cities of the exchanges that stay closed; empty for every other date. */
    public static List<String> closedCities(CalendarItem item) {
        return closings(item).map(CalendarText::city).distinct().toList();
    }

    private static Stream<CalendarEntry> closings(CalendarItem item) {
        return item.entries().stream().filter(entry -> entry.kind() == EventKind.EXCHANGE_HOLIDAY);
    }

    private static String city(CalendarEntry entry) {
        return ExchangeCities.of(entry.subject().country()).orElse(entry.subject().country());
    }

    private static String report(EventDetails.Earnings earnings) {
        if (earnings == null) return "";
        String verdict = PastReport.verdict(ReportReactions.surprise(earnings));
        if (!verdict.isEmpty()) return verdict;
        if (earnings.epsActual() != null) return "Gewinn " + BriefingText.price(earnings.epsActual(), earnings.currency()) + " je Aktie";
        return earnings.epsEstimate() == null ? "" : "erwartet " + BriefingText.price(earnings.epsEstimate(), earnings.currency()) + " je Aktie";
    }

    private static String economic(EventDetails.Economic figure) {
        if (figure == null) return "";
        EventDetails.Economic row = EconomicFigures.readable(figure);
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

    /** The day inside a sentence, e.g. "morgen", "am Donnerstag, 15. Januar" or for a day the program has estimated "um den 15. Januar". */
    public static String on(CalendarItem item, LocalDate today) {
        return guessed(item) ? EventPhrases.around(item.day(), today) : EventPhrases.on(item.day(), today);
    }

    /** No source names the day; the program worked it out from the company's former reports. */
    public static boolean guessed(CalendarItem item) {
        return ReportForecast.made(item.entry());
    }

    /** One line that says when it happens and how sure that is, e.g. "Donnerstag, 15. Januar, ab 22:00 Uhr". */
    public static String when(CalendarItem item, LocalDate today) {
        if (guessed(item)) return EventPhrases.around(item.day(), today);
        String text = EventPhrases.dayName(item.day(), today);
        String time = item.moment().shortText();
        if (!time.isEmpty()) text += ", " + (time.contains("–") ? time.replace("–", " bis ") : time) + " Uhr";
        return text;
    }

    /**
     * When the company usually reports, as long as no source knows the time of this report: "Uhrzeit noch offen, bisher meist
     * vor Börsenbeginn (bis 15:30 Uhr)". Whether the figures come before the evening or after it decides what a trader does.
     * Empty when the time is known or the former reports came at different times of the day.
     *
     * @param record the company's last reports; null when nothing has been read about them
     */
    public static String habit(CalendarItem item, EarningsRecord record) {
        if (record == null || item.group() != CalendarItem.Group.REPORT || item.moment().slot() != DaySlot.UNTIMED || !record.usualPhase().known()) return "";
        // Companies with a US ticker file their reports in New York; that is where the former hours come from.
        ZoneId zone = item.entry().subject().symbol().isEmpty() ? item.entry().timing().marketZone() : MarketSession.NEW_YORK;
        String phrase = GermanMoment.of(EventTiming.on(item.day(), record.usualPhase(), zone)).map(GermanMoment::phrase).orElse("");
        return phrase.isEmpty() ? "" : "Uhrzeit noch offen, bisher meist " + phrase;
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
        if (item.conflicting()) return "Die Quellen sind sich nicht einig: " + conflict(item) + ".";
        if (item.moved()) {
            LocalDate before = item.entries().stream().filter(CalendarEntry::rescheduled).findFirst().orElse(entry).previous().date();
            return "Verschoben, vorher war es " + EventPhrases.weekday(before) + ", " + BriefingText.day(before, item.day()) + ".";
        }
        if (guessed(item)) return "Der Tag ist geschätzt, weil die Zahlen vor einem Jahr am " + ReportForecast.yearBefore(entry) + " kamen. Meist stimmt das auf eine Woche genau.";
        if (item.estimated()) return item.group().security() ? "Der Tag ist geschätzt, das Unternehmen hat ihn noch nicht bestätigt." : "Der Tag steht noch nicht endgültig fest.";
        return "";
    }

    private static String conflict(CalendarItem item) {
        if (!item.differentDays()) return item.entries().stream().filter(CalendarEntry::conflicting).findFirst().orElse(item.entry()).conflict();
        return item.entries().stream().map(entry -> entry.conflicting() ? entry.conflict() : EventCalendar.said(entry.source().name(), entry.timing()))
                .distinct().collect(Collectors.joining(", "));
    }

    /** Where it comes from, e.g. "Finviz, comdirect". */
    public static String sources(CalendarItem item) {
        return item.entries().stream().flatMap(entry -> entry.sources().stream()).map(source -> source.name()).distinct().collect(Collectors.joining(", "));
    }

    /** The rows of a release with their German names, the key figure first; rows without any value only when nothing else is there. */
    public static List<Row> rows(CalendarItem item) {
        List<Row> rows = item.entries().stream().filter(entry -> entry.details() instanceof EventDetails.Economic).map(entry -> {
            EventDetails.Economic row = EconomicFigures.readable((EventDetails.Economic) entry.details());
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
}
