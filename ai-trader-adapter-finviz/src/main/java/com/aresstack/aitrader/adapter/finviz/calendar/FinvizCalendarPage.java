package com.aresstack.aitrader.adapter.finviz.calendar;

import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.events.MarketSession;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads one calendar page of Finviz. The page carries its rows as JSON for its own display; that
 * block is read, never the rendered table, so a change of the layout does not shift columns.
 *
 * <p>What the provider's values mean, as observed on the public pages:
 * <ul>
 *   <li>Report dates: the time of day is a marker, not a documented time: 08:30 stands for "before
 *       the open", 16:30 for "after the close", and an estimated date carries 12:00. So only the
 *       market phase is taken over and no time is passed on.</li>
 *   <li>Market capitalisation, revenue: millions of US dollars.</li>
 *   <li>Price reaction: percent, on the first trading day that could answer the report.</li>
 *   <li>Economic figures: date and time in New York time; values as text with their unit.</li>
 * </ul>
 *
 * @param events  the rows as calendar events
 * @param listed  rows the provider counts for the day; a page never carries more than fifty of them, whatever page
 *                number was asked for (seen on 2026-12-30)
 * @param skipped rows of this page that could not be read, e.g. without a date
 */
public record FinvizCalendarPage(List<MarketEvent> events, int listed, int skipped) {
    /** The three calendars. */
    public enum View {
        EARNINGS("earnings"), DIVIDENDS("dividends"), ECONOMIC("economic");

        private final String path;

        View(String path) {
            this.path = path;
        }

        public String path() {
            return path;
        }
    }

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern PROPS = Pattern.compile("<script[^>]*data-ssr-props=\"[^\"]*\"[^>]*>(.*?)</script>", Pattern.DOTALL);
    private static final Pattern VALUE = Pattern.compile("^([^\\d+\\-.]*)([+\\-]?\\d[\\d,]*(?:\\.\\d+)?|[+\\-]?\\.\\d+)\\s*(.*)$");
    private static final BigDecimal MILLION = BigDecimal.valueOf(1_000_000);
    private static final Pattern QUARTER = Pattern.compile("Q([1-4])");
    private static final List<String> MONTHS = List.of("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec");

    /**
     * @throws IllegalStateException when the page does not carry the expected data block; the caller
     *                               keeps what it had
     */
    public static FinvizCalendarPage read(String html, View view, EventSource source) {
        JsonNode root = props(html);
        JsonNode block = root.path(view.path());
        if (block.isMissingNode() || block.isNull()) {
            throw new IllegalStateException("Die Kalenderseite enthält keine Daten für „" + view.path() + "“; der Seitenaufbau hat sich geändert.");
        }
        List<MarketEvent> events = new ArrayList<>();
        int skipped = 0;
        JsonNode entries = block.path("entries");
        JsonNode items = view == View.ECONOMIC ? entries : entries.path("items");
        if (!items.isArray()) {
            throw new IllegalStateException("Die Kalenderseite enthält keine Zeilenliste; der Seitenaufbau hat sich geändert.");
        }
        for (JsonNode item : items) {
            MarketEvent event = switch (view) {
                case EARNINGS -> earnings(item, source);
                case DIVIDENDS -> dividend(item, source);
                case ECONOMIC -> economic(item, source);
            };
            if (event == null) skipped++;
            else events.add(event);
        }
        int shown = events.size() + skipped;
        int listed = view == View.ECONOMIC ? shown : Math.max(shown, entries.path("totalItemsCount").asInt(shown));
        return new FinvizCalendarPage(List.copyOf(events), listed, skipped);
    }

    /** The page shows its day to the end. */
    public boolean whole() {
        return events.size() + skipped >= listed;
    }

    private static JsonNode props(String html) {
        Matcher matcher = PROPS.matcher(html == null ? "" : html);
        while (matcher.find()) {
            try {
                JsonNode node = JSON.readTree(matcher.group(1));
                if (node.has("view")) return node;
            } catch (java.io.IOException notJson) {
                // Another block follows or the page is not what was expected.
            }
        }
        throw new IllegalStateException("Die Seite ist keine Finviz-Kalenderseite oder ihr Aufbau hat sich geändert.");
    }

    private static MarketEvent earnings(JsonNode item, EventSource source) {
        String ticker = text(item, "ticker");
        LocalDateTime when = dateTime(text(item, "earningsDate"));
        if (ticker.isEmpty() || when == null) return null;
        boolean estimate = item.path("isEarningDateEstimate").asBoolean(false);
        MarketPhase phase = MarketPhase.UNKNOWN;
        String raw = "(Est.)";
        if (!estimate) {
            LocalTime time = when.toLocalTime();
            if (time.isBefore(MarketSession.US_EQUITIES.open())) {
                phase = MarketPhase.BEFORE_OPEN;
                raw = "BMO";
            } else if (!time.isBefore(MarketSession.US_EQUITIES.close())) {
                phase = MarketPhase.AFTER_CLOSE;
                raw = "AMC";
            } else {
                raw = "";
            }
        }
        EventTiming timing = EventTiming.us(when.toLocalDate(), phase).withRawText(raw);
        EventDetails.Earnings details = new EventDetails.Earnings(number(item, "epsEstimate"), number(item, "epsActual"),
                millions(item, "salesEstimate"), millions(item, "salesActual"), "USD",
                answered(when.toLocalDate(), phase, source.observedAt()) ? percent(item, "oneDayPriceReaction") : null);
        MarketEvent event = MarketEvent.earnings(company(item, ticker), timing, estimate ? EventStatus.ESTIMATED : EventStatus.CONFIRMED, source);
        boolean figures = details.epsEstimate() != null || details.epsActual() != null || details.revenueEstimate() != null
                || details.revenueActual() != null;
        return figures ? event.withDetails(details) : event;
    }

    /**
     * Whether the trading day that answers a report is over: the day itself for figures before the open, else the next
     * weekday. A move read earlier would be one that is still going on.
     */
    private static boolean answered(LocalDate report, MarketPhase phase, java.time.Instant read) {
        LocalDate day = report;
        if (phase != MarketPhase.BEFORE_OPEN) {
            do {
                day = day.plusDays(1);
            } while (day.getDayOfWeek().getValue() > 5);
        }
        return !read.isBefore(day.atTime(MarketSession.US_EQUITIES.close()).atZone(MarketSession.NEW_YORK).toInstant());
    }

    private static MarketEvent dividend(JsonNode item, EventSource source) {
        String ticker = text(item, "ticker");
        LocalDate day = date(text(item, "exdate"));
        if (ticker.isEmpty() || day == null) return null;
        BigDecimal ordinary = number(item, "ordinary");
        BigDecimal special = number(item, "special");
        BigDecimal amount = ordinary == null ? special : special == null ? ordinary : ordinary.add(special);
        String raw = special != null && special.signum() > 0 ? "davon Sonderdividende " + special.stripTrailingZeros().toPlainString() : "";
        EventTiming timing = EventTiming.us(day, MarketPhase.UNKNOWN).withRawText(raw);
        return MarketEvent.of(EventKind.EX_DIVIDEND, company(item, ticker), timing, EventStatus.CONFIRMED, source)
                .withDetails(new EventDetails.Dividend(amount, "USD"));
    }

    private static MarketEvent economic(JsonNode item, EventSource source) {
        String title = text(item, "event");
        LocalDateTime when = dateTime(text(item, "date"));
        if (title.isEmpty() || when == null) return null;
        EventTiming timing = item.path("allDay").asBoolean(false)
                ? EventTiming.on(when.toLocalDate(), MarketPhase.UNKNOWN, MarketSession.NEW_YORK)
                : EventTiming.at(when.toLocalDate(), when.toLocalTime(), MarketSession.NEW_YORK);
        String period = period(text(item, "reference"), dateTime(text(item, "referenceDate")), when);
        EventDetails.Economic details = new EventDetails.Economic(title, reading(text(item, "previous"), before(period)),
                reading(text(item, "forecast"), period), reading(text(item, "actual"), period));
        return MarketEvent.of(EventKind.ECONOMIC_RELEASE, EventSubject.country("USA"), timing, EventStatus.CONFIRMED, source)
                .withPeriod(period).withDetails(details);
    }

    /**
     * "Dec" alone names the same month every year, and the period decides whether two releases are
     * the same event: the year of the period reported on is added. Where the page names no date for
     * the period, it is the last one of that name that had begun when the figure was released.
     */
    static String period(String reference, LocalDateTime referenceDate, LocalDateTime released) {
        if (reference.isEmpty() || reference.matches(".*\\b(19|20)\\d{2}\\b.*")) return reference;
        if (referenceDate != null) return reference + " " + referenceDate.getYear();
        int first = firstMonth(reference);
        return reference + " " + (first > released.getMonthValue() ? released.getYear() - 1 : released.getYear());
    }

    /** The month a month or quarter begins with; 0 for anything else. */
    private static int firstMonth(String reference) {
        Matcher quarter = QUARTER.matcher(reference);
        if (quarter.matches()) return Integer.parseInt(quarter.group(1)) * 3 - 2;
        return MONTHS.indexOf(reference) + 1;
    }

    /** The month or quarter before, which the value called "previous" belongs to; empty when it cannot be told. */
    static String before(String period) {
        String[] parts = period.split(" ");
        int first = parts.length == 2 && parts[1].matches("\\d{4}") ? firstMonth(parts[0]) : 0;
        if (first == 0) return "";
        int year = Integer.parseInt(parts[1]) - (first == 1 ? 1 : 0);
        if (parts[0].startsWith("Q")) return "Q" + (first == 1 ? 4 : (first + 2) / 3 - 1) + " " + year;
        return MONTHS.get((first + 10) % 12) + " " + year;
    }

    private static EventSubject company(JsonNode item, String ticker) {
        EventSubject subject = EventSubject.company(ticker, "", text(item, "company"));
        JsonNode box = item.path("boxoverData");
        String industry = text(box, "industry");
        if (!industry.isEmpty()) subject = subject.withClassification("", industry);
        BigDecimal cap = millions(item, "marketCap");
        if (cap == null) cap = millions(box, "marketCap");
        return cap == null ? subject : subject.withMarketCap(cap, "USD");
    }

    /** "4.345%" is 4.345 with unit "%", "$4.199 billion" 4.199 with "$ billion", "-55Bcf" -55 with "Bcf". */
    static EventDetails.Reading reading(String text, String period) {
        if (text == null || text.isBlank()) return null;
        Matcher matcher = VALUE.matcher(text.strip());
        if (!matcher.matches()) return null;
        try {
            BigDecimal value = new BigDecimal(matcher.group(2).replace(",", ""));
            String unit = (matcher.group(1).strip() + " " + matcher.group(3).strip()).strip();
            return new EventDetails.Reading(value, unit, period);
        } catch (NumberFormatException notANumber) {
            return null;
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isMissingNode() || value.isNull() ? "" : value.asText("").strip();
    }

    private static BigDecimal number(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isNumber() ? value.decimalValue() : null;
    }

    private static BigDecimal percent(JsonNode node, String field) {
        BigDecimal value = number(node, field);
        return value == null ? null : value.setScale(2, java.math.RoundingMode.HALF_UP);
    }

    private static BigDecimal millions(JsonNode node, String field) {
        BigDecimal value = number(node, field);
        return value == null ? null : value.multiply(MILLION).setScale(0, java.math.RoundingMode.HALF_UP);
    }

    private static LocalDateTime dateTime(String text) {
        try {
            return text.isEmpty() ? null : LocalDateTime.parse(text);
        } catch (DateTimeParseException unreadable) {
            LocalDate day = date(text);
            return day == null ? null : day.atStartOfDay();
        }
    }

    private static LocalDate date(String text) {
        try {
            return text.isEmpty() ? null : LocalDate.parse(text.length() > 10 ? text.substring(0, 10) : text);
        } catch (DateTimeParseException unreadable) {
            return null;
        }
    }
}
