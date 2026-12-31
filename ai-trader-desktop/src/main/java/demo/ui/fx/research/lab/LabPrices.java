package demo.ui.fx.research.lab;

import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.analysis.pattern.PatternMatch;
import com.aresstack.aitrader.analysis.pattern.PatternQuality;
import com.aresstack.aitrader.analysis.pattern.PatternRegistry;
import com.aresstack.aitrader.analysis.pattern.PatternSeries;
import com.aresstack.aitrader.application.chart.ChartSpan;
import com.aresstack.aitrader.application.chart.HistoryReach;
import com.aresstack.aitrader.application.chart.VenueHours;
import com.aresstack.aitrader.application.python.PythonData;
import com.aresstack.aitrader.application.python.PythonFrame;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.SessionTimes;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import demo.ui.fx.workspace.DesktopContext;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/**
 * Candles for a script: daily ones from the store the whole program shares, so that hundreds of shares can be compared
 * without asking the broker for each, shorter ones from the broker.
 */
final class LabPrices {
    /** So many instruments are always brought up to date for a comparison; with more, only those that lack something. */
    private static final int FEW = 15;
    /** Stored prices whose newest day is this much older than the last trading day lack something. */
    private static final int OLD_DAYS = 4;
    /** How long a comparison may ask the broker; the script's own patience is longer. */
    private static final long BUDGET_NANOS = 30_000_000_000L;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final DateTimeFormatter MOMENT = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");
    /** The broker dates its daily candles in its own time zone, whatever the venue. */
    private static final ZoneId BROKER_ZONE = ZoneId.of("Europe/Berlin");

    private final DesktopContext context;
    private final ResearchServices services;
    private final LabNames names;
    private final Clock clock;

    LabPrices(DesktopContext context, ResearchServices services, LabNames names, Clock clock) {
        this.context = context;
        this.services = services;
        this.names = names;
        this.clock = clock;
    }

    /**
     * @param currency empty for an index, which is quoted in points
     * @param times    a {@link LocalDate} per daily candle, a {@link LocalDateTime} in the user's time zone per shorter one
     * @param finished how many of the candles no longer change
     */
    private record Series(String venue, String currency, List<Candle> candles, List<Object> times, int finished) {
        private Object last() {
            return times.get(times.size() - 1);
        }
    }

    PythonFrame prices(String name, String period, int days, LocalDate start) {
        AggregationPeriod length = period(period);
        LabNames.Found found = names.find(name);
        Series series = series(found, length, first(length, days, start));
        Map<String, List<?>> columns = new LinkedHashMap<>();
        columns.put("time", series.times());
        columns.put("open", series.candles().stream().map(candle -> number(candle.open())).toList());
        columns.put("high", series.candles().stream().map(candle -> number(candle.high())).toList());
        columns.put("low", series.candles().stream().map(candle -> number(candle.low())).toList());
        columns.put("close", series.candles().stream().map(candle -> number(candle.close())).toList());
        columns.put("volume", column(series.candles().stream().map(Candle::volume).toList()));
        Map<String, Object> about = about(found);
        about.put("venue", series.venue());
        about.put("currency", series.currency());
        about.put("index", names.market(found));
        about.put("last_finished", series.finished() == series.candles().size());
        return new PythonFrame(columns, about, found.described() + ": " + kind(length) + " " + place(series) + ", " + span(series));
    }

    /** Closing prices side by side; who has none is named with the reason instead of ending the comparison. */
    PythonFrame closes(List<String> wanted, String period, int days, LocalDate start) {
        if (wanted.isEmpty()) throw new PythonData.Missing("Es fehlen die Namen der Werte.");
        AggregationPeriod length = period(period);
        LocalDate first = first(length, days, start);
        long until = System.nanoTime() + BUDGET_NANOS;
        Map<String, Map<Object, Double>> closes = new LinkedHashMap<>();
        Map<String, String> currencies = new LinkedHashMap<>();
        Map<String, String> missing = new LinkedHashMap<>();
        int lacking = 0;
        for (String name : wanted) {
            try {
                LabNames.Found found = names.find(name);
                boolean time = System.nanoTime() < until;
                Series series = wanted.size() > FEW && length == AggregationPeriod.ONE_DAY ? stored(found, first, true) : null;
                if (series == null && time) series = series(found, length, first);
                if (series == null) {
                    lacking++;
                    series = length == AggregationPeriod.ONE_DAY ? stored(found, first, false) : null;
                }
                if (series == null) throw new PythonData.Missing("noch nicht geladen");
                String label = label(name, found, closes.keySet());
                Map<Object, Double> column = new LinkedHashMap<>();
                for (int row = 0; row < series.times().size(); row++) column.put(series.times().get(row), number(series.candles().get(row).close()));
                closes.put(label, column);
                currencies.put(label, series.currency());
            } catch (PythonData.Missing none) {
                missing.put(name, none.getMessage());
            }
        }
        if (closes.isEmpty()) throw new PythonData.Missing(missing.values().iterator().next());
        TreeMap<Object, Object> times = new TreeMap<>(LabPrices::compare);
        closes.values().forEach(column -> column.keySet().forEach(time -> times.put(time, time)));
        Map<String, List<?>> columns = new LinkedHashMap<>();
        columns.put("time", List.copyOf(times.keySet()));
        closes.forEach((label, column) -> columns.put(label, listed(times.keySet().stream().map(column::get))));
        Map<String, Object> about = new LinkedHashMap<>();
        about.put("currency", currencies);
        about.put("missing", missing);
        if (lacking > 0) {
            about.put("note", "Für " + lacking + " von " + wanted.size() + " Werten hat die Zeit nicht gereicht, ihre Kurse vollständig zu laden. "
                    + "Derselbe Aufruf lädt beim nächsten Mal weitere.");
        }
        String which = closes.size() <= 4 ? String.join(", ", closes.keySet()) : closes.size() + " Werten";
        return new PythonFrame(columns, about, "Schlusskurse von " + which + ", " + text(times.firstKey()) + " bis " + text(times.lastKey()));
    }

    PythonFrame patterns(String name, String period, int days) {
        AggregationPeriod length = period(period);
        LabNames.Found found = names.find(name);
        Series series = series(found, length, first(length, days, null));
        Set<PatternKind> kinds = EnumSet.allOf(PatternKind.class);
        kinds.remove(PatternKind.AUTO_TREND);
        List<PatternMatch> matches = PatternRegistry.standard().detect(PatternSeries.of(series.candles(), series.finished()), kinds);
        List<Object> times = series.times();
        Map<String, List<?>> columns = new LinkedHashMap<>();
        columns.put("pattern", matches.stream().map(match -> match.kind().label()).toList());
        columns.put("direction", matches.stream().map(match -> match.direction().name().toLowerCase(Locale.ROOT)).toList());
        columns.put("status", matches.stream().map(match -> match.status().name().toLowerCase(Locale.ROOT)).toList());
        columns.put("match", listed(matches.stream().map(match -> {
            var score = PatternQuality.score(match);
            return score.isPresent() ? (Object) score.getAsInt() : null;
        })));
        columns.put("start", matches.stream().map(match -> times.get(match.startIndex())).toList());
        columns.put("end", matches.stream().map(match -> times.get(match.endIndex())).toList());
        columns.put("known", matches.stream().map(match -> times.get(match.knownIndex())).toList());
        columns.put("resolved", listed(matches.stream().map(match -> match.resolvedIndex() < 0 ? null : times.get(match.resolvedIndex()))));
        Map<String, Object> about = about(found);
        about.put("venue", series.venue());
        about.put("currency", series.currency());
        return new PythonFrame(columns, about, found.described() + ": Muster in " + kind(length) + " " + place(series) + ", " + span(series));
    }

    // ── Reading ─────────────────────────────────────────────────

    private Series series(LabNames.Found found, AggregationPeriod length, LocalDate first) {
        if (length == AggregationPeriod.ONE_DAY && !found.isin().isEmpty()) {
            Optional<DailyHistory> history = services.find(DailyHistory.class);
            if (history.isPresent()) {
                Optional<DailySeries> kept;
                try {
                    long days = ChronoUnit.DAYS.between(first, LocalDate.now(clock.withZone(found.market().zone())));
                    kept = history.get().series(found.isin(), found.name(), found.market(), (int) (days * 5 / 7) + 2);
                } catch (RuntimeException unreachable) {
                    kept = history.get().stored(found.isin(), found.market());
                }
                Series series = kept.map(daily -> daily(found, daily, first)).orElse(null);
                if (series != null) return series;
            }
        }
        return broker(found, length, first);
    }

    /**
     * The stored daily prices without asking anybody; null when there are none.
     *
     * @param complete only when they reach back as far as wanted and up to the present
     */
    private Series stored(LabNames.Found found, LocalDate first, boolean complete) {
        LocalDate last = SessionTimes.lastFinalDay(found.market(), clock.instant());
        return services.find(DailyHistory.class).flatMap(history -> history.stored(found.isin(), found.market()))
                .filter(kept -> !complete || !kept.since().isAfter(first)
                        && kept.last().filter(bar -> !bar.session().isBefore(last.minusDays(OLD_DAYS))).isPresent())
                .map(kept -> daily(found, kept, first)).orElse(null);
    }

    /** Null when nothing of the wanted time is stored. */
    private Series daily(LabNames.Found found, DailySeries kept, LocalDate first) {
        List<DailyBar> bars = kept.bars().stream().filter(bar -> !bar.session().isBefore(first) && priced(bar.close())).toList();
        if (bars.isEmpty()) return null;
        LocalDate last = SessionTimes.lastFinalDay(found.market(), clock.instant());
        ZoneId zone = found.market().zone();
        return new Series(kept.listing().venue(), currency(found, kept.listing()),
                bars.stream().map(bar -> new Candle(bar.session().atStartOfDay(zone).toInstant(), bar.open(), bar.high(), bar.low(), bar.close(), bar.volume())).toList(),
                bars.stream().map(bar -> (Object) bar.session()).toList(), (int) bars.stream().filter(bar -> !bar.session().isAfter(last)).count());
    }

    private Series broker(LabNames.Found found, AggregationPeriod length, LocalDate first) {
        boolean daily = length == AggregationPeriod.ONE_DAY;
        Listing listing;
        List<Candle> candles;
        try {
            Instrument instrument = names.instrument(found);
            List<Listing> listings = context.overview().listings(instrument);
            listing = found.market().choose(listings).or(() -> context.listingPreference().choose(instrument, listings))
                    .orElseThrow(() -> new PythonData.Missing("Zu " + found.described() + " nennt der Broker keinen Handelsplatz."));
            // Sources may begin earlier than asked; "the last three days" of a script must be three days.
            Instant from = first.atStartOfDay(daily ? BROKER_ZONE : ZoneId.systemDefault()).toInstant();
            candles = sound(context.overview().history(listing, new HistoryRequest(first, length)).candles()).stream()
                    .filter(candle -> !candle.time().isBefore(from)).toList();
            // Nobody has traded since then, e.g. at night or on a Sunday: the last trading day, as in a chart of one day.
            if (candles.isEmpty() && !daily) {
                candles = sound(ChartSpan.load(ChartRange.TODAY, length, VenueHours.of(instrument, listing), clock.instant(),
                        request -> context.overview().history(listing, request)).candles());
            }
        } catch (PythonData.Missing missing) {
            throw missing;
        } catch (RuntimeException unreachable) {
            throw new PythonData.Missing("Zu " + found.described() + " sind keine " + kind(length) + " gespeichert, und der Broker antwortet gerade nicht. "
                    + "Ist das Programm angemeldet?");
        }
        if (candles.isEmpty()) throw new PythonData.Missing("Zu " + found.described() + " gibt es für diese Zeit keine " + kind(length) + ".");
        Instant now = clock.instant();
        LocalDate last = daily ? SessionTimes.lastFinalDay(found.market(), now) : null;
        List<Object> times = candles.stream().map(candle -> daily ? (Object) LocalDate.ofInstant(candle.time(), BROKER_ZONE)
                : LocalDateTime.ofInstant(candle.time(), ZoneId.systemDefault())).toList();
        int finished = 0;
        while (finished < candles.size() && (daily ? !((LocalDate) times.get(finished)).isAfter(last)
                : !candles.get(finished).time().plus(length.length()).isAfter(now))) finished++;
        return new Series(listing.venue(), currency(found, listing), candles, times, finished);
    }

    private static List<Candle> sound(List<Candle> candles) {
        return candles.stream().filter(candle -> candle.time() != null && priced(candle.close())).sorted(Comparator.comparing(Candle::time)).toList();
    }

    /**
     * No percentage and no logarithm goes over a price of nothing: a source has it where nobody traded, and oil stood below
     * zero for one day in April 2020.
     */
    private static boolean priced(BigDecimal close) {
        return close != null && close.signum() > 0;
    }

    /** The first day wanted, never earlier than the source has candles of this length. */
    private LocalDate first(AggregationPeriod length, int days, LocalDate start) {
        LocalDate today = LocalDate.now(clock.withZone(ZoneId.systemDefault()));
        LocalDate earliest = today.minusDays(HistoryReach.days(length));
        LocalDate wanted = start != null ? start : today.minusDays(Math.max(1, days));
        return wanted.isBefore(earliest) ? earliest : wanted.isAfter(today) ? today : wanted;
    }

    private static AggregationPeriod period(String text) {
        return Arrays.stream(AggregationPeriod.values()).filter(one -> one != AggregationPeriod.ONE_SECOND && one.wireValue().equalsIgnoreCase(text.strip()))
                .findFirst().orElseThrow(() -> new PythonData.Missing("period „" + text + "“ gibt es nicht, nur 1m, 5m, 15m, 30m, 1h und 1d."));
    }

    // ── Words ───────────────────────────────────────────────────

    static Map<String, Object> about(LabNames.Found found) {
        Map<String, Object> about = new LinkedHashMap<>();
        about.put("name", found.name());
        about.put("isin", found.isin());
        return about;
    }

    /** Empty for points; the sources have codes for them, and for prices in percent. */
    private static String currency(LabNames.Found found, Listing listing) {
        String written = listing.currency().strip();
        return found.index() ? "" : switch (written.toUpperCase(Locale.ROOT)) {
            case "PKT", "PKT.", "PTS", "XXP", "XXX" -> "";
            case "PCT", "PRZ" -> "%";
            default -> written;
        };
    }

    /** The word the script used; for an ISIN or WKN, which nobody recognises in a table, the name. */
    private static String label(String asked, LabNames.Found found, Set<String> taken) {
        String label = asked.equalsIgnoreCase(found.isin()) || !found.wkn().isEmpty() && asked.equalsIgnoreCase(found.wkn()) ? found.name() : asked;
        return taken.contains(label) ? label + " (" + asked + ")" : label;
    }

    private static String kind(AggregationPeriod length) {
        return length == AggregationPeriod.ONE_DAY ? "Tageskurse" : "Kurse im Takt " + length.wireValue();
    }

    private static String place(Series series) {
        return series.venue() + (series.currency().isBlank() ? "" : " in " + series.currency());
    }

    private static String span(Series series) {
        return text(series.times().get(0)) + " bis " + text(series.last());
    }

    private static String text(Object time) {
        return time instanceof LocalDateTime moment ? MOMENT.format(moment) : DAY.format((LocalDate) time);
    }

    /** Days and moments do not mix in one table: all its series have candles of one length. */
    private static int compare(Object one, Object other) {
        return one instanceof LocalDateTime moment ? moment.compareTo((LocalDateTime) other) : ((LocalDate) one).compareTo((LocalDate) other);
    }

    private static Double number(BigDecimal value) {
        return value == null ? null : value.doubleValue();
    }

    private static List<Double> column(List<BigDecimal> values) {
        return listed(values.stream().map(LabPrices::number));
    }

    /** Like {@code toList()}, for columns with empty entries. */
    static <T> List<T> listed(java.util.stream.Stream<T> values) {
        List<T> list = new ArrayList<>();
        values.forEach(list::add);
        return list;
    }
}
