package com.aresstack.aitrader.application.watchlist.tools;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.briefing.PriceRange;
import com.aresstack.aitrader.application.briefing.SecurityNote;
import com.aresstack.aitrader.application.watchlist.WatchHint;
import com.aresstack.aitrader.application.watchlist.WatchSummary;
import com.aresstack.aitrader.application.watchlist.Watched;
import com.aresstack.aitrader.application.watchlist.WishWay;
import com.aresstack.aitrader.domain.WatchlistEntry;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalDouble;

/**
 * Watched values in words for an advisor: what it takes to speak about each of them, and no more. The reasons are the sentences the
 * list itself shows, so "du" in them is the user.
 */
final class WatchReport {
    /** So many reasons a line names; what is told about one value alone names all. */
    private static final int REASONS = 3;
    /** Longer notes are cut in a list. */
    private static final int NOTE = 140;

    private WatchReport() {
    }

    // ── A list ─────────────────────────────────────────────────

    /** "5 steigen, 3 fallen, im Mittel +0,4 %. Am stärksten Demo AG +2,1 %, am schwächsten Demo SE −3,1 %." */
    static String summary(List<Watched> values) {
        WatchSummary summary = WatchSummary.of(values);
        if (summary.priced() == 0) return "Kurse sind noch keine da.";
        String text = summary.text() + ".";
        if (summary.priced() < 3) return text;
        List<String> ends = new ArrayList<>();
        if (summary.strongest() != null) ends.add("am stärksten " + summary.strongest().text());
        if (summary.weakest() != null) ends.add("am schwächsten " + summary.weakest().text());
        return ends.isEmpty() ? text : text + " " + sentence(capital(String.join(", ", ends)));
    }

    /**
     * One value in one line.
     *
     * @param where the lists it stands on, when several are told together; else empty
     */
    static String line(Watched value, ReadingOrder order, String where) {
        List<String> said = new ArrayList<>();
        said.add(name(value.entry()) + ": " + price(value));
        said.addAll(reasons(value));
        String course = course(value, order);
        if (!course.isEmpty()) said.add(course);
        boolean dated = value.hints().stream().anyMatch(hint -> hint.symbol() == WatchHint.Symbol.DATE);
        value.nextDate().filter(next -> !dated || order == ReadingOrder.DATE).ifPresent(next -> said.add("Nächster Termin: " + next.text()));
        value.wish().ifPresent(way -> said.add(wish(way)));
        if (!value.own().note().isEmpty()) said.add("Notiz des Nutzers: „" + cut(value.own().note()) + "“");
        if (!where.isEmpty()) said.add("Steht auf " + where);
        return "- " + sentences(said);
    }

    /** "Demo AG (DEMO01)". */
    static String name(WatchlistEntry entry) {
        String number = entry.wkn().isBlank() ? entry.isin() : entry.wkn();
        return entry.instrumentName() + (number.isBlank() ? "" : " (" + number + ")");
    }

    /** "182,40 €, −4,2 %", with the day when it is not today's. */
    private static String price(Watched value) {
        BigDecimal last = value.last().orElse(null);
        if (last == null) return "kein Kurs";
        String text = BriefingText.price(last, value.entry().listing().currency()) + value.change().map(change -> ", " + BriefingText.signed(change.doubleValue())).orElse("");
        if (value.today() && !value.remembered()) return text;
        return text + " (" + (value.remembered() ? "letzter bekannter Kurs, " : "") + BriefingText.session(value.session(), value.now().toLocalDate()) + ")";
    }

    /** What asks for attention with its whole sentence, everything else in a few words. */
    private static List<String> reasons(Watched value) {
        List<String> reasons = new ArrayList<>();
        for (WatchHint hint : value.hints()) {
            if (reasons.size() == REASONS) break;
            reasons.add(capital(hint.attention() || reasons.isEmpty() ? hint.detail() : hint.text()));
        }
        return reasons;
    }

    /** "Vier Wochen −8,1 %, 18 % unter dem Jahreshoch, 4 % über dem Jahrestief". */
    private static String course(Watched value, ReadingOrder order) {
        List<String> parts = new ArrayList<>();
        OptionalDouble weeks = Course.weeks(value), fallen = Course.fallen(value);
        boolean known = value.hints().stream().limit(REASONS).anyMatch(hint -> hint.detail().contains("vier Wochen"));
        if (weeks.isPresent() && !known) parts.add("Vier Wochen " + BriefingText.signed(weeks.getAsDouble()));
        if (order == ReadingOrder.CHEAP && fallen.isPresent()) {
            Double usual = value.figures().move();
            parts.add(BriefingText.percent(fallen.getAsDouble()) + " unter dem Hoch dieser vier Wochen" + (usual == null ? "" : ", üblich sind am Tag " + BriefingText.percent(usual)));
        }
        parts.add(year(value));
        parts.removeIf(String::isEmpty);
        return String.join(", ", parts);
    }

    private static String year(Watched value) {
        PriceRange year = value.year().orElse(null);
        BigDecimal last = value.last().orElse(null);
        if (year == null || last == null) return "";
        boolean whole = year.wholeYear(value.session());
        String high = whole ? "Jahreshoch" : "Hoch seit " + BriefingText.shortDay(year.since()), low = whole ? "Jahrestief" : "Tief seit dann";
        double below = year.belowHigh(last), above = year.aboveLow(last);
        return (small(below) ? "am " + high : BriefingText.percent(below) + " unter dem " + high) + ", " + (small(above) ? "am " + low : BriefingText.percent(above) + " über dem " + low);
    }

    private static boolean small(double percent) {
        return percent < 0.05;
    }

    /** "Wunschkurs 175,00 €, 4,1 % tiefer, mit Alarm". */
    static String wish(WishWay way) {
        return "Wunschkurs " + way.wish().text() + (way.words().isEmpty() ? "" : ", " + way.words()) + (way.alarm() ? ", mit Alarm" : "");
    }

    // ── One value ──────────────────────────────────────────────

    /**
     * Everything there is to say about one value.
     *
     * @param where the lists it stands on; empty for none
     * @param notes everything that was noted down about it, the newest first
     */
    static String all(Watched value, String where, List<SecurityNote> notes) {
        WatchlistEntry entry = value.entry();
        LocalDate today = value.now().toLocalDate();
        List<String> lines = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        if (!entry.wkn().isBlank()) ids.add("WKN " + entry.wkn());
        if (!entry.isin().isBlank()) ids.add("ISIN " + entry.isin());
        lines.add(entry.instrumentName() + (ids.isEmpty() ? "" : " (" + String.join(", ", ids) + ")") + ", " + (where.isEmpty() ? "steht auf keiner Liste" : "steht auf " + where));
        lines.add("Kurs: " + price(value) + ", " + entry.listing().venue());
        String course = course(value, ReadingOrder.CHEAP);
        if (!course.isEmpty()) lines.add("Verlauf: " + course);
        entry.since().filter(day -> value.sinceAdded() != null).ifPresent(day -> lines.add("Seit Aufnahme am " + BriefingText.day(day, today) + ": "
                + BriefingText.signed(value.sinceAdded().doubleValue())));
        for (WatchHint hint : value.hints()) lines.add((hint.attention() ? "Heute wichtig: " : "Hinweis: ") + hint.detail());
        value.nextDate().ifPresent(next -> lines.add("Nächster Termin: " + next.detail()));
        value.wish().ifPresent(way -> lines.add(wish(way) + ", eingetragen am " + day(way.wish().set(), value)));
        for (SecurityNote note : notes) lines.add((note.own() ? "Notiz des Nutzers vom " : "Notiz von " + note.author() + " vom ") + day(note.changed(), value) + ": „" + note.text() + "“");
        return String.join("\n", lines);
    }

    private static String day(Instant moment, Watched value) {
        return BriefingText.day(moment.atZone(value.now().getZone()).toLocalDate(), value.now().toLocalDate());
    }

    // ── Words ──────────────────────────────────────────────────

    private static String cut(String note) {
        String line = note.replaceAll("\\s+", " ").strip();
        return line.length() <= NOTE ? line : line.substring(0, NOTE - 2).strip() + " …";
    }

    private static String capital(String text) {
        return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    private static String sentences(List<String> parts) {
        return String.join(" ", parts.stream().map(WatchReport::sentence).toList());
    }

    private static String sentence(String text) {
        return text.isEmpty() || ".!?…".indexOf(text.charAt(text.length() - 1)) >= 0 ? text : text + ".";
    }
}
