package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Turns the entries of the calendar into what a person wants to see. The rows of one economic release become one
 * item; a company that several sources or several listings name appears once; every item gets a size, so the names
 * that move the market stand out of the hundreds that do not.
 */
public final class CalendarItems {
    /** From here on a company counts as one of the big names, in dollars. */
    static final double LARGE_CAP = 100e9;
    static final double MEDIUM_CAP = 10e9;
    /** A member of a leading index without a documented value: big enough to be shown, smaller than the giants. */
    private static final double INDEX_MEMBER_CAP = 40e9;
    private static final Set<String> FUNDS = Set.of("exchange traded fund", "closed-end fund - debt", "closed-end fund - equity", "closed-end fund - foreign");

    /** Largest first inside a part of the day, the own values before all others. */
    public static final Comparator<CalendarItem> BY_IMPORTANCE = Comparator.comparing((CalendarItem item) -> !item.mine())
            .thenComparing(Comparator.comparingDouble(CalendarItem::score).reversed())
            .thenComparing(item -> item.moment().order()).thenComparing(CalendarItem::title);

    /** As a list is read: by day, inside the day by part of the day, then by importance. */
    public static final Comparator<CalendarItem> BY_TIME = Comparator.comparing(CalendarItem::day).thenComparing(item -> item.moment().slot())
            .thenComparing(BY_IMPORTANCE);

    private final EconomicTopics topics;
    private final Collection<OwnValue> own;
    private final Set<String> leading;

    /**
     * @param own     the user's own values, the strongest relation first
     * @param leading ISINs of the members of leading indexes, for companies whose size no source tells
     */
    public CalendarItems(EconomicTopics topics, Collection<OwnValue> own, Set<String> leading) {
        this.topics = topics;
        this.own = own == null ? List.of() : own.stream().sorted(Comparator.comparing(OwnValue::relation)).toList();
        this.leading = leading == null ? Set.of() : Set.copyOf(leading);
    }

    /** The items of these entries in the order of {@link #BY_TIME}; entries without a day are left out. */
    public List<CalendarItem> of(Collection<CalendarEntry> entries) {
        Map<String, List<Read>> grouped = new LinkedHashMap<>();
        for (CalendarEntry entry : entries) {
            Optional<GermanMoment> moment = GermanMoment.of(entry.timing());
            if (moment.isEmpty()) continue;
            Read read = read(entry, moment.get());
            grouped.computeIfAbsent(read.key(), any -> new ArrayList<>()).add(read);
        }
        List<CalendarItem> items = new ArrayList<>();
        for (List<Read> rows : grouped.values()) items.add(item(rows));
        items.sort(BY_TIME);
        return items;
    }

    /** One entry with what is needed to join it with others. */
    private record Read(CalendarEntry entry, GermanMoment moment, String key, EconomicTopics.Topic topic, String country, String title) {
    }

    private Read read(CalendarEntry entry, GermanMoment moment) {
        EventSubject subject = entry.subject();
        if (!entry.kind().titled()) {
            String name = CompanyNames.key(subject.name());
            String company = name.isEmpty() ? subject.display() : name;
            String kind = entry.kind().earnings() ? "REPORT" : entry.kind().name();
            return new Read(entry, moment, kind + '|' + company + '|' + moment.day(), null, "", "");
        }
        String title = entry.details() instanceof EventDetails.Economic economic ? economic.title() : "";
        String country = country(title, subject.country());
        EconomicTopics.Topic topic = topics.of(entry.kind(), title, country).orElse(null);
        // Speeches of one evening belong together, elections and laws do not.
        String what = topic == null || topic.field() == EconomicTopics.Field.POLITICS ? title.toLowerCase(Locale.ROOT) : topic.id();
        return new Read(entry, moment, what + '|' + country + '|' + moment.day(), topic, country, title);
    }

    /** A meeting of the ECB concerns the euro area, whichever country the source files it under. */
    private static String country(String title, String country) {
        String text = ' ' + title.toUpperCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{Nd}]", " ") + ' ';
        if (text.contains(" EZB ") || text.contains(" ECB ")) return EventCountries.EURO_AREA;
        if (text.contains(" FED ") || text.contains(" FOMC ")) return EventCountries.USA;
        return EventCountries.name(country);
    }

    private CalendarItem item(List<Read> rows) {
        return rows.get(0).entry().kind().titled() ? economic(rows) : company(rows);
    }

    // --- Companies -----------------------------------------------------------------------------

    private CalendarItem company(List<Read> rows) {
        // The report before the call about it, a documented figure before a bare date, the larger listing before the smaller.
        List<Read> sorted = rows.stream().sorted(Comparator.comparing((Read row) -> row.entry().kind())
                .thenComparing(row -> row.entry().details() instanceof EventDetails.None)
                .thenComparing(row -> capital(row.entry().subject()), Comparator.reverseOrder())).toList();
        Read first = sorted.get(0);
        EventSubject subject = first.entry().subject();
        CalendarItem.Group group = switch (first.entry().kind()) {
            case EX_DIVIDEND -> CalendarItem.Group.EX_DIVIDEND;
            case DIVIDEND_PAYMENT -> CalendarItem.Group.DIVIDEND_PAYMENT;
            case GENERAL_MEETING -> CalendarItem.Group.MEETING;
            default -> CalendarItem.Group.REPORT;
        };
        double capital = sorted.stream().mapToDouble(row -> capital(row.entry().subject())).max().orElse(0);
        OwnValue mine = own.stream().filter(value -> sorted.stream().anyMatch(row -> value.is(row.entry().subject()))).findFirst().orElse(null);
        CalendarItem.Size size = capital >= LARGE_CAP ? CalendarItem.Size.LARGE : capital >= MEDIUM_CAP || mine != null ? CalendarItem.Size.MEDIUM : CalendarItem.Size.SMALL;
        // A day without the dividend moves the price by cents; a report by percent.
        double less = group == CalendarItem.Group.REPORT ? 0 : group == CalendarItem.Group.EX_DIVIDEND ? 15 : 25;
        if (group != CalendarItem.Group.REPORT && size == CalendarItem.Size.LARGE) size = CalendarItem.Size.MEDIUM;
        String name = CompanyNames.shortName(subject.name());
        return new CalendarItem(first.entry().id(), group, first.moment(), name.isEmpty() ? subject.display() : name, size,
                (capital <= 0 ? 0 : 10 * Math.log10(capital)) - less, mine, sorted.stream().map(Read::entry).toList(), null, "");
    }

    /** Market value in dollars as far as it can be told. */
    private double capital(EventSubject subject) {
        if (subject.marketCap() != null) return dollars(subject.marketCap(), subject.marketCapCurrency());
        if (!subject.isin().isEmpty() && leading.contains(subject.isin())) return INDEX_MEMBER_CAP;
        // Hundreds of funds pay out every month; nobody waits for one of them.
        return FUNDS.contains(subject.industry().toLowerCase(Locale.ROOT)) ? 0 : subject.isin().isEmpty() ? 1e8 : 1e9;
    }

    /** Close enough for a size; the sources of the calendar state dollars or euros. */
    private static double dollars(BigDecimal value, String currency) {
        return "EUR".equalsIgnoreCase(currency) ? value.doubleValue() * 1.1 : value.doubleValue();
    }

    // --- Economy, politics, exchanges ----------------------------------------------------------

    private CalendarItem economic(List<Read> rows) {
        EconomicTopics.Topic topic = rows.get(0).topic();
        List<Read> sorted = rows.stream().sorted(Comparator.comparingInt((Read row) -> topic == null ? 0 : topic.rank(row.title()))
                .thenComparing(row -> row.moment().time() == null).thenComparing(row -> row.moment().order())).toList();
        Read first = sorted.get(0);
        // One source knows the hour, another the figures: the item gets both.
        GermanMoment moment = sorted.stream().map(Read::moment).filter(GermanMoment::exact).findFirst().orElse(first.moment());
        String country = first.country();
        EventKind kind = first.entry().kind();
        CalendarItem.Group group = kind == EventKind.EXPIRY ? CalendarItem.Group.EXPIRY
                : topic != null && topic.field() == EconomicTopics.Field.HOLIDAY ? CalendarItem.Group.HOLIDAY
                : kind == EventKind.CENTRAL_BANK || topic != null && topic.field() == EconomicTopics.Field.CENTRAL_BANK ? CalendarItem.Group.CENTRAL_BANK
                : kind == EventKind.POLITICS || topic != null && topic.field() == EconomicTopics.Field.POLITICS ? CalendarItem.Group.POLITICS
                : CalendarItem.Group.ECONOMY;
        EconomicTopics.Weight weight = topic == null ? EconomicTopics.Weight.LOW
                : sorted.stream().map(row -> topic.weight(row.title(), country)).min(Comparator.naturalOrder()).orElse(EconomicTopics.Weight.LOW);
        List<CalendarEntry> entries = distinct(sorted);
        CalendarItem.Size size = weight == EconomicTopics.Weight.HIGH ? CalendarItem.Size.LARGE
                : weight == EconomicTopics.Weight.MEDIUM ? CalendarItem.Size.MEDIUM : CalendarItem.Size.SMALL;
        double score = weight == EconomicTopics.Weight.HIGH ? 119 : weight == EconomicTopics.Weight.MEDIUM ? 104 : 75;
        if (EventCountries.USA.equals(country)) score += 2;
        return new CalendarItem(first.entry().id(), group, moment, title(sorted, topic, country, entries.size()), size, score, null, entries, topic, country);
    }

    private static String title(List<Read> rows, EconomicTopics.Topic topic, String country, int count) {
        String own = rows.get(0).title();
        if (topic == null) return own;
        if (!topic.namedByRow()) return topic.name(country);
        return count == 1 ? topic.rowName(own) : topic.name(country);
    }

    /** Two sources that name the same meeting are one entry, the one with figures or a time. */
    private static List<CalendarEntry> distinct(List<Read> rows) {
        List<CalendarEntry> entries = new ArrayList<>();
        for (Read row : rows) {
            boolean bare = !(row.entry().details() instanceof EventDetails.Economic economic) || economic.actual() == null && economic.consensus() == null && economic.previous() == null;
            boolean meeting = row.entry().kind() == EventKind.CENTRAL_BANK;
            // The meeting itself is told by the row with its rate; alone it stays.
            if (meeting && bare && rows.stream().anyMatch(other -> other != row && other.entry().kind() == EventKind.ECONOMIC_RELEASE
                    && other.topic() == row.topic() && other.topic() != null && other.topic().rank(other.title()) == 0)) continue;
            entries.add(row.entry());
        }
        return entries.isEmpty() ? rows.stream().map(Read::entry).toList() : entries;
    }

    /** True when at least one source calls the date certain. */
    static boolean confirmed(CalendarItem item) {
        return item.entries().stream().anyMatch(entry -> entry.status() == EventStatus.CONFIRMED);
    }
}
