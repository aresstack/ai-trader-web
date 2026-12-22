package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Reads calendar rows from a table the user copied in a browser or saved as a file: tab, semicolon
 * or comma separated, first line with column names in English or German. Provider independent; it
 * recognises the usual column names of earnings, dividend and economic calendars. What a row does
 * not say stays unknown; rows without a readable day and subject are reported, not guessed.
 */
public final class EventTableImport {
    /** Which calendar the table is. */
    public enum Table {
        EARNINGS("Quartalszahlen"), DIVIDENDS("Dividenden"), ECONOMIC("Wirtschaftsdaten");

        private final String label;

        Table(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /**
     * @param sourceName name shown as the source of every imported event
     * @param sourceUrl  page the table was copied from; may be empty
     * @param marketZone zone the table's days and times are meant in
     * @param day        day for tables that list one day without a date column; null when the table has its own
     */
    public record Request(Table table, String sourceName, String sourceUrl, ZoneId marketZone, LocalDate day, Instant observedAt) {
        public Request {
            java.util.Objects.requireNonNull(table, "table");
            java.util.Objects.requireNonNull(marketZone, "marketZone");
            java.util.Objects.requireNonNull(observedAt, "observedAt");
            sourceName = sourceName == null || sourceName.isBlank() ? "Tabellenimport" : sourceName.strip();
            sourceUrl = sourceUrl == null ? "" : sourceUrl.strip();
        }
    }

    /**
     * @param skipped        rows that were not imported, each with line number and reason
     * @param unknownColumns column names the import did not use
     * @param undated        number of imported events whose day could not be read unambiguously
     */
    public record Result(List<MarketEvent> events, List<EventCoverage> coverage, List<String> skipped, List<String> unknownColumns,
                         int undated, String problem) {
        public boolean ok() {
            return problem.isEmpty();
        }

        public String summary() {
            if (!ok()) return problem;
            StringBuilder text = new StringBuilder(events.size() + " Ereignisse gelesen");
            if (undated > 0) text.append(", davon ").append(undated).append(" ohne eindeutiges Datum");
            if (!skipped.isEmpty()) text.append(", ").append(skipped.size()).append(" Zeilen übersprungen");
            if (!unknownColumns.isEmpty()) text.append(", nicht verwendete Spalten: ").append(String.join(", ", unknownColumns));
            return text.append('.').toString();
        }
    }

    private enum Column {
        SYMBOL("ticker", "symbol", "kürzel", "kuerzel"),
        ISIN("isin"),
        NAME("company", "name", "unternehmen", "firma"),
        SECTOR("sector", "sektor"),
        INDUSTRY("industry", "branche"),
        MARKET_CAP("market cap", "marketcap", "market cap.", "marktkapitalisierung", "marktkap."),
        DATE("date", "datum", "earnings", "earnings date", "termin", "berichtstermin", "release date", "ex-date", "ex date",
                "ex-dividend date", "ex-dividend", "ex-tag", "ex-datum", "ex-dividende"),
        TIME("time", "zeit", "uhrzeit", "release time"),
        PHASE("when", "phase", "marktphase", "session", "call time"),
        STATUS("status", "confirmed"),
        PERIOD("period", "periode", "for", "fiscal quarter", "quartal", "fiscal quarter ending"),
        PAY_DATE("pay date", "payment date", "payable date", "zahltag", "zahlung", "zahlungsdatum"),
        AMOUNT("dividend", "amount", "dividende", "betrag", "cash amount"),
        CURRENCY("currency", "währung", "waehrung"),
        EPS_ESTIMATE("eps estimate", "eps est.", "eps est", "estimate", "consensus eps", "eps forecast", "eps schätzung", "gewinnschätzung"),
        EPS_ACTUAL("eps actual", "reported eps", "eps", "eps ist"),
        REVENUE_ESTIMATE("revenue estimate", "revenue est.", "revenue est", "sales est.", "umsatzschätzung"),
        REVENUE_ACTUAL("revenue actual", "revenue", "sales", "umsatz"),
        COUNTRY("country", "land", "region"),
        EVENT("event", "release", "ereignis", "indicator", "indikator", "kennzahl"),
        PREVIOUS("previous", "prior", "vorher", "vorheriger wert", "zuvor"),
        CONSENSUS("consensus", "expected", "forecast", "konsens", "prognose", "erwartet"),
        ACTUAL("actual", "ist", "istwert", "aktuell"),
        UNIT("unit", "einheit");

        final Set<String> names;

        Column(String... names) {
            this.names = Set.of(names);
        }
    }

    private static final List<DateTimeFormatter> DATES = List.of(DateTimeFormatter.ISO_LOCAL_DATE,
            DateTimeFormatter.ofPattern("d.M.uuuu"), DateTimeFormatter.ofPattern("M/d/uuuu"),
            DateTimeFormatter.ofPattern("MMM d, uuuu", Locale.ENGLISH), DateTimeFormatter.ofPattern("MMM d uuuu", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("d MMM uuuu", Locale.ENGLISH), DateTimeFormatter.ofPattern("MMMM d, uuuu", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("d. MMMM uuuu", Locale.GERMAN), DateTimeFormatter.ofPattern("d. MMM uuuu", Locale.GERMAN));
    private static final List<DateTimeFormatter> TIMES = List.of(DateTimeFormatter.ofPattern("H:mm"), DateTimeFormatter.ofPattern("H:mm:ss"),
            DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH), DateTimeFormatter.ofPattern("h:mma", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("h a", Locale.ENGLISH));

    private EventTableImport() {
    }

    public static Result read(String text, Request request) {
        List<String> lines = text == null ? List.of() : text.lines().filter(line -> !line.isBlank()).toList();
        if (lines.size() < 2) return problem("Die Tabelle braucht eine Kopfzeile mit Spaltennamen und mindestens eine Zeile.");
        char separator = separator(lines.get(0));
        List<String> header = split(lines.get(0), separator);
        Map<Column, Integer> columns = new HashMap<>();
        List<String> unknown = new ArrayList<>();
        for (int index = 0; index < header.size(); index++) {
            Column column = column(header.get(index), request.table(), columns.keySet());
            if (column == null) {
                if (!header.get(index).isBlank()) unknown.add(header.get(index).strip());
            } else {
                columns.put(column, index);
            }
        }
        boolean economic = request.table() == Table.ECONOMIC;
        if (economic && !columns.containsKey(Column.EVENT)) return problem("Spalte für das Ereignis fehlt (z. B. „Event“ oder „Ereignis“).");
        if (!economic && !columns.containsKey(Column.SYMBOL) && !columns.containsKey(Column.ISIN)) {
            return problem("Spalte für das Symbol oder die ISIN fehlt (z. B. „Ticker“, „Symbol“ oder „ISIN“).");
        }
        if (!columns.containsKey(Column.DATE) && request.day() == null) {
            return problem("Spalte für das Datum fehlt (z. B. „Date“ oder „Datum“). Ohne Datumsspalte bitte den Tag der Liste angeben.");
        }
        List<MarketEvent> events = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        int undated = 0;
        LocalDate first = null;
        LocalDate last = null;
        EventSource source = new EventSource(request.sourceName(), request.sourceUrl(), request.observedAt());
        for (int line = 1; line < lines.size(); line++) {
            List<String> cells = split(lines.get(line), separator);
            Row row = new Row(cells, columns);
            EventSubject subject = economic ? EventSubject.country(row.text(Column.COUNTRY))
                    : new EventSubject(row.text(Column.SYMBOL), row.text(Column.ISIN), row.text(Column.NAME), row.text(Column.SECTOR),
                    row.text(Column.INDUSTRY), magnitude(row.text(Column.MARKET_CAP)), "", "");
            if (!economic && !subject.company()) {
                skipped.add("Zeile " + (line + 1) + ": kein Symbol und keine ISIN");
                continue;
            }
            if (economic && row.text(Column.EVENT).isEmpty()) {
                skipped.add("Zeile " + (line + 1) + ": kein Ereignis genannt");
                continue;
            }
            String dateText = row.text(Column.DATE);
            EventTiming timing = timing(dateText, row.text(Column.TIME), row.text(Column.PHASE), request);
            if (timing.dated()) {
                first = first == null || timing.date().isBefore(first) ? timing.date() : first;
                last = last == null || timing.date().isAfter(last) ? timing.date() : last;
            } else if (dateText.isEmpty() || dateText.equals("-") || dateText.equals("–")) {
                skipped.add("Zeile " + (line + 1) + ": kein Datum");
                continue;
            } else {
                undated++;
            }
            EventStatus status = status(row.text(Column.STATUS));
            String period = row.text(Column.PERIOD);
            switch (request.table()) {
                case EARNINGS -> {
                    BigDecimal epsEstimate = number(row.text(Column.EPS_ESTIMATE));
                    BigDecimal epsActual = number(row.text(Column.EPS_ACTUAL));
                    BigDecimal revenueEstimate = magnitude(row.text(Column.REVENUE_ESTIMATE));
                    BigDecimal revenueActual = magnitude(row.text(Column.REVENUE_ACTUAL));
                    EventDetails details = epsEstimate == null && epsActual == null && revenueEstimate == null && revenueActual == null
                            ? EventDetails.NONE : new EventDetails.Earnings(epsEstimate, epsActual, revenueEstimate, revenueActual, row.text(Column.CURRENCY));
                    events.add(new MarketEvent(EventKind.EARNINGS_RELEASE, subject, timing, status, source, period, details));
                }
                case DIVIDENDS -> {
                    BigDecimal amount = number(row.text(Column.AMOUNT));
                    EventDetails details = new EventDetails.Dividend(amount, row.text(Column.CURRENCY));
                    events.add(new MarketEvent(EventKind.EX_DIVIDEND, subject, timing, status, source, period, details));
                    // The payment day is its own event; it never replaces or moves the ex day.
                    LocalDate payDay = date(row.text(Column.PAY_DATE));
                    if (payDay != null) {
                        events.add(new MarketEvent(EventKind.DIVIDEND_PAYMENT, subject, EventTiming.on(payDay, MarketPhase.UNKNOWN, request.marketZone())
                                .withRawText(row.text(Column.PAY_DATE)), status, source, period, details));
                    }
                }
                case ECONOMIC -> {
                    String unit = row.text(Column.UNIT);
                    EventDetails details = new EventDetails.Economic(row.text(Column.EVENT), reading(row.text(Column.PREVIOUS), unit, ""),
                            reading(row.text(Column.CONSENSUS), unit, period), reading(row.text(Column.ACTUAL), unit, period));
                    events.add(new MarketEvent(EventKind.ECONOMIC_RELEASE, subject, timing, status, source, period, details));
                }
            }
        }
        if (events.isEmpty()) return new Result(List.of(), List.of(), skipped, unknown, 0, "Keine Zeile ließ sich als Ereignis lesen.");
        List<EventCoverage> coverage = new ArrayList<>();
        if (first != null) {
            Set<EventKind> kinds = switch (request.table()) {
                case EARNINGS -> EnumSet.of(EventKind.EARNINGS_RELEASE);
                case DIVIDENDS -> EnumSet.of(EventKind.EX_DIVIDEND);
                case ECONOMIC -> EnumSet.of(EventKind.ECONOMIC_RELEASE);
            };
            coverage.add(new EventCoverage(request.sourceName(), kinds, first, last, request.observedAt()));
        }
        return new Result(List.copyOf(events), coverage, List.copyOf(skipped), List.copyOf(unknown), undated, "");
    }

    private static Result problem(String text) {
        return new Result(List.of(), List.of(), List.of(), List.of(), 0, text);
    }

    private record Row(List<String> cells, Map<Column, Integer> columns) {
        String text(Column column) {
            Integer index = columns.get(column);
            return index == null || index >= cells.size() ? "" : cells.get(index).strip();
        }
    }

    /** In an economic table "Release", "Forecast" and "Actual" mean other things than in an earnings table. */
    private static Column column(String header, Table table, Set<Column> taken) {
        String name = header.strip().toLowerCase(Locale.ROOT).replace('\u00a0', ' ');
        List<Column> order = switch (table) {
            case ECONOMIC -> List.of(Column.COUNTRY, Column.EVENT, Column.DATE, Column.TIME, Column.PREVIOUS, Column.CONSENSUS, Column.ACTUAL,
                    Column.UNIT, Column.PERIOD, Column.STATUS);
            case DIVIDENDS -> List.of(Column.SYMBOL, Column.ISIN, Column.NAME, Column.SECTOR, Column.INDUSTRY, Column.MARKET_CAP, Column.PAY_DATE,
                    Column.DATE, Column.AMOUNT, Column.CURRENCY, Column.PERIOD, Column.STATUS);
            case EARNINGS -> List.of(Column.SYMBOL, Column.ISIN, Column.NAME, Column.SECTOR, Column.INDUSTRY, Column.MARKET_CAP, Column.DATE,
                    Column.TIME, Column.PHASE, Column.STATUS, Column.PERIOD, Column.EPS_ESTIMATE, Column.EPS_ACTUAL, Column.REVENUE_ESTIMATE,
                    Column.REVENUE_ACTUAL, Column.CURRENCY);
        };
        for (Column column : order) {
            if (!taken.contains(column) && column.names.contains(name)) return column;
        }
        return null;
    }

    private static char separator(String header) {
        if (header.indexOf('\t') >= 0) return '\t';
        return header.chars().filter(c -> c == ';').count() >= header.chars().filter(c -> c == ',').count()
                && header.indexOf(';') >= 0 ? ';' : ',';
    }

    /** Splits one line; double quotes keep separators inside a cell. */
    static List<String> split(String line, char separator) {
        List<String> cells = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        for (int index = 0; index < line.length(); index++) {
            char c = line.charAt(index);
            if (c == '"') {
                if (quoted && index + 1 < line.length() && line.charAt(index + 1) == '"') {
                    cell.append('"');
                    index++;
                } else {
                    quoted = !quoted;
                }
            } else if (c == separator && !quoted) {
                cells.add(cell.toString());
                cell.setLength(0);
            } else {
                cell.append(c);
            }
        }
        cells.add(cell.toString());
        return cells;
    }

    private static EventTiming timing(String dateText, String timeText, String phaseText, Request request) {
        String raw = dateText;
        String dayText = dateText;
        MarketPhase phase = phase(phaseText);
        // "Dec 22/b" and "Jan 20/a": the suffix is the market phase.
        int slash = dayText.lastIndexOf('/');
        if (slash > 0 && slash == dayText.length() - 2) {
            char suffix = Character.toLowerCase(dayText.charAt(slash + 1));
            if (suffix == 'a' || suffix == 'b') {
                if (!phase.known()) phase = suffix == 'b' ? MarketPhase.BEFORE_OPEN : MarketPhase.AFTER_CLOSE;
                dayText = dayText.substring(0, slash).strip();
            }
        }
        LocalDate day = dayText.isEmpty() ? request.day() : date(dayText);
        if (day == null) return EventTiming.undated(raw);
        MarketPhase fromTime = phase(timeText);
        if (fromTime.known()) {
            if (!phase.known()) phase = fromTime;
            return new EventTiming(day, phase, request.marketZone(), null, raw);
        }
        LocalTime time = time(timeText);
        if (time != null) return EventTiming.at(day, time, request.marketZone()).withRawText(raw.isEmpty() ? timeText : raw + " " + timeText);
        return new EventTiming(day, phase, request.marketZone(), null, raw);
    }

    static LocalDate date(String text) {
        if (text == null || text.isBlank()) return null;
        String cleaned = text.strip().replace('\u00a0', ' ').replaceAll("\\s+", " ");
        for (DateTimeFormatter format : DATES) {
            try {
                return LocalDate.parse(cleaned, format);
            } catch (DateTimeParseException ignored) {
                // Try the next format; a day without a year matches none and stays unread.
            }
        }
        return null;
    }

    private static LocalTime time(String text) {
        if (text == null || text.isBlank()) return null;
        String cleaned = text.strip().toUpperCase(Locale.ROOT).replace("UHR", "").replace("ET", "").replace("EST", "").replace("EDT", "").strip();
        for (DateTimeFormatter format : TIMES) {
            try {
                return LocalTime.parse(cleaned, format);
            } catch (DateTimeParseException ignored) {
                // Try the next format.
            }
        }
        return null;
    }

    private static MarketPhase phase(String text) {
        if (text == null) return MarketPhase.UNKNOWN;
        String value = text.strip().toLowerCase(Locale.ROOT);
        if (value.isEmpty()) return MarketPhase.UNKNOWN;
        if (value.equals("bmo") || value.equals("b") || value.contains("before") || value.contains("pre-market") || value.contains("premarket")
                || value.startsWith("vor ") || value.contains("vorbörs")) return MarketPhase.BEFORE_OPEN;
        if (value.equals("amc") || value.equals("a") || value.contains("after") || value.contains("post-market") || value.startsWith("nach ")
                || value.contains("nachbörs")) return MarketPhase.AFTER_CLOSE;
        if (value.equals("dmh") || value.contains("during") || value.contains("während")) return MarketPhase.DURING_SESSION;
        return MarketPhase.UNKNOWN;
    }

    private static EventStatus status(String text) {
        String value = text == null ? "" : text.strip().toLowerCase(Locale.ROOT);
        if (value.isEmpty()) return EventStatus.UNKNOWN;
        if (value.startsWith("confirm") || value.startsWith("bestätig") || value.equals("yes") || value.equals("ja")) return EventStatus.CONFIRMED;
        if (value.startsWith("estimat") || value.startsWith("geschätz") || value.startsWith("projected") || value.equals("no") || value.equals("nein")) {
            return EventStatus.ESTIMATED;
        }
        if (value.startsWith("postpon") || value.startsWith("verschob")) return EventStatus.POSTPONED;
        return EventStatus.UNKNOWN;
    }

    private static EventDetails.Reading reading(String text, String unit, String period) {
        if (text == null || text.isBlank()) return null;
        String value = text.strip();
        String ownUnit = unit;
        if (value.endsWith("%")) {
            ownUnit = "%";
            value = value.substring(0, value.length() - 1).strip();
        } else if (!value.isEmpty() && Character.isLetter(value.charAt(value.length() - 1))) {
            // "210K", "1.5M": the letter is part of the unit, not a factor, so unlike units never compare.
            int cut = value.length();
            while (cut > 0 && Character.isLetter(value.charAt(cut - 1))) cut--;
            ownUnit = (value.substring(cut) + " " + unit).strip();
            value = value.substring(0, cut).strip();
        }
        BigDecimal number = number(value);
        return number == null ? null : new EventDetails.Reading(number, ownUnit, period);
    }

    /** A plain number in English or German notation; null when the cell is no number. */
    static BigDecimal number(String text) {
        if (text == null) return null;
        String value = text.strip().replace("\u2212", "-").replace("$", "").replace("€", "").replace(" ", "").replace("\u00a0", "");
        if (value.isEmpty() || value.equals("-") || value.equals("–")) return null;
        int comma = value.lastIndexOf(',');
        int dot = value.lastIndexOf('.');
        if (comma >= 0 && dot >= 0) {
            // The later one is the decimal separator.
            value = comma > dot ? value.replace(".", "").replace(',', '.') : value.replace(",", "");
        } else if (comma >= 0) {
            // "1,234" is a thousands group in English tables only when exactly three digits follow and more than one group or digit precedes.
            boolean thousands = value.length() - comma - 1 == 3 && value.indexOf(',') != comma;
            value = thousands ? value.replace(",", "") : value.replace(',', '.');
        }
        try {
            return new BigDecimal(value);
        } catch (NumberFormatException failure) {
            return null;
        }
    }

    /** A number with an optional magnitude suffix, e.g. "38.25B", "1,2 Mrd."; null when the cell is no number. */
    static BigDecimal magnitude(String text) {
        if (text == null || text.isBlank()) return null;
        String value = text.strip();
        String lower = value.toLowerCase(Locale.ROOT);
        BigDecimal factor = BigDecimal.ONE;
        String[][] suffixes = {{"mrd.", "1000000000"}, {"mrd", "1000000000"}, {"mio.", "1000000"}, {"mio", "1000000"}, {"bio.", "1000000000000"},
                {"t", "1000000000000"}, {"b", "1000000000"}, {"m", "1000000"}, {"k", "1000"}};
        for (String[] suffix : suffixes) {
            if (lower.endsWith(suffix[0])) {
                factor = new BigDecimal(suffix[1]);
                value = value.substring(0, value.length() - suffix[0].length()).strip();
                break;
            }
        }
        BigDecimal number = number(value);
        return number == null ? null : number.multiply(factor).stripTrailingZeros();
    }
}
