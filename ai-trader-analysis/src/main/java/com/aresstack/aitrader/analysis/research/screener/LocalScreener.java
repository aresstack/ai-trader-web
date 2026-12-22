package com.aresstack.aitrader.analysis.research.screener;

import com.aresstack.aitrader.analysis.indicator.IndicatorEngine;
import com.aresstack.aitrader.analysis.indicator.Ta4jIndicatorEngine;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.screener.IndexUniverses;
import com.aresstack.aitrader.application.research.screener.ScreenerPort;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.research.screener.EarningsDate;
import com.aresstack.aitrader.domain.research.screener.ScreenerProfile;
import com.aresstack.aitrader.domain.research.screener.ScreenerRow;
import com.aresstack.aitrader.domain.research.screener.ScreenerTable;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * A screener the application computes itself: the members of a collected index, their daily
 * bars from the broker connection and the indicators of the indicator engine. No screener
 * provider is asked and no subscription is needed.
 *
 * <p>A member counts as a hit only when every condition is met by figures that are really
 * there. A member without bars, with a history too short for a condition or with the volume of
 * a foreign venue is reported as not assessable instead of being passed or dropped silently.
 * When too few members can be assessed the run fails, so an outage never looks like "no hits".
 */
public final class LocalScreener implements ScreenerPort {
    public static final String PROVIDER = "local";
    public static final String NAME = "Eigene Berechnung";
    /** The first own profile: the same five filters as the Finviz pullback profile. */
    public static final String PULLBACK_ID = "local-sp500-pullback";
    public static final String DEMO_PULLBACK_ID = "local-demo-pullback";
    public static final List<String> PULLBACK_FILTERS = List.of("idx_sp500", "ta_sma200_pa", "ta_rsi_os40", "ta_change_d2", "sh_avgvol_o2000");

    public static final String PRICE = "Kurs";
    public static final String CHANGE = "Veränderung";
    public static final String RSI = "RSI (14)";
    public static final String SMA200 = "Abstand SMA 200";
    public static final String SMA50 = "Abstand SMA 50";
    public static final String SMA20 = "Abstand SMA 20";
    public static final String SMA200_TREND = "SMA 200 (1 Monat)";
    public static final String AVERAGE_VOLUME = "Ø Volumen (3 M)";
    public static final String VOLUME = "Volumen";
    public static final String RELATIVE_VOLUME = "Rel. Volumen";
    public static final String ATR_LOSS = "Verlust in ATR";
    public static final String CURRENCY = "Währung";
    public static final String VENUE = "Handelsplatz";
    public static final String SESSION = "Kursdatum";
    public static final String ISIN = "ISIN";
    static final List<String> COLUMNS = List.of("Ticker", ISIN, PRICE, CHANGE, RSI, SMA200, SMA50, SMA20, SMA200_TREND, AVERAGE_VOLUME,
            VOLUME, RELATIVE_VOLUME, ATR_LOSS, CURRENCY, VENUE, SESSION);
    /** Columns a new own profile shows next to the standard ones. */
    public static final List<String> SHOWN = List.of(PRICE, CHANGE, RSI, SMA200, AVERAGE_VOLUME);

    /** Share of the members that must be assessable for a run to count. */
    static final double REQUIRED_COVERAGE = 0.8;
    /** A member whose newest bar is older than this many days against the others is not assessed. */
    private static final int STALE_DAYS = 4;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    /** @param label what is being read, e.g. the member's name */
    public record Progress(int done, int total, String label) { }

    private record Assessed(IndexMember member, DailySeries series, StockMetrics metrics) { }

    private final IndexUniverses universes;
    private final DailyHistory history;
    private final BooleanSupplier online;
    private final IndicatorEngine engine;
    private volatile Consumer<Progress> progress = update -> { };

    public LocalScreener(IndexUniverses universes, DailyHistory history, BooleanSupplier online) {
        this(universes, history, online, new Ta4jIndicatorEngine());
    }

    public LocalScreener(IndexUniverses universes, DailyHistory history, BooleanSupplier online, IndicatorEngine engine) {
        this.universes = universes;
        this.history = history;
        this.online = online;
        this.engine = engine;
    }

    /** Be told how far a run is; called from the thread that runs it. */
    public void onProgress(Consumer<Progress> listener) {
        progress = listener == null ? update -> { } : listener;
    }

    @Override public String provider() {
        return PROVIDER;
    }

    @Override public String providerName() {
        return NAME;
    }

    /** In the demo mode, where the demo index is collected, the same screener is also offered on that index. */
    @Override public List<ScreenerProfile> presets() {
        List<ScreenerProfile> presets = new ArrayList<>();
        presets.add(new ScreenerProfile(PULLBACK_ID, "S&P 500 · Rücksetzer (eigene Berechnung)", PROVIDER, PULLBACK_FILTERS, "", "change", SHOWN));
        if (universes.find(IndexUniverses.DEMO).isPresent()) {
            List<String> filters = new ArrayList<>(PULLBACK_FILTERS);
            filters.set(0, "idx_" + IndexUniverses.DEMO);
            presets.add(0, new ScreenerProfile(DEMO_PULLBACK_ID, "Demo-Index · Rücksetzer (eigene Berechnung)", PROVIDER, filters, "", "change", SHOWN));
        }
        return presets;
    }

    @Override public ScreenerProfile profileFromLink(String id, String name, String link) {
        throw new IllegalArgumentException("Die eigene Berechnung hat keine Links. Ein Profil entsteht aus Filtercodes oder aus einem vorhandenen Profil.");
    }

    @Override public ScreenerProfile adopt(String id, String name, ScreenerProfile other) {
        check(other.filters());
        return new ScreenerProfile(id, name, PROVIDER, other.filters(), "", other.order(), SHOWN);
    }

    @Override public boolean hasPage() {
        return false;
    }

    @Override public Description describe(ScreenerProfile profile) {
        List<String> labels = new ArrayList<>();
        String universe = "";
        for (String code : profile.filters()) {
            Optional<String> index = LocalFilter.index(code);
            if (index.isPresent()) {
                String label = universes.definition(index.get()).map(IndexUniverses.Definition::label).orElse("Index " + index.get() + " (unbekannt)");
                if (universe.isEmpty()) universe = universes.definition(index.get()).map(IndexUniverses.Definition::label).orElse("");
                labels.add(label);
                continue;
            }
            try {
                labels.add(LocalFilter.parse(code).label());
            } catch (IllegalArgumentException unknown) {
                labels.add(code + " (nicht berechenbar)");
            }
        }
        return new Description(labels, "aus Tageskursen über die Brokerverbindung berechnet", Order.of(profile.order()).label, universe);
    }

    @Override public String link(ScreenerProfile profile) {
        return "";
    }

    /** The run needs no one's help; whether prices can be read shows when it runs. */
    @Override public boolean directAccess() {
        return true;
    }

    @Override public ScreenerTable read(ScreenerProfile profile, String copiedText) {
        throw new ScreenerException("Dieses Profil wird selbst berechnet; eine eingefügte Tabelle braucht es nicht. „Aktualisieren“ startet die Berechnung.");
    }

    /** @throws IllegalArgumentException when the filters cannot be computed locally */
    private IndexUniverses.Definition check(List<String> filters) {
        LocalFilter.parse(filters);
        List<String> indexes = filters.stream().map(LocalFilter::index).flatMap(Optional::stream).distinct().toList();
        if (indexes.size() > 1) {
            throw new IllegalArgumentException("Das Profil nennt mehrere Indizes (" + String.join(", ", indexes.stream().map(index -> "idx_" + index).toList())
                    + "). Die eigene Berechnung durchsucht genau einen Index.");
        }
        String code = LocalFilter.index(filters).orElseThrow(() -> new IllegalArgumentException(
                "Die eigene Berechnung braucht einen Indexfilter, zum Beispiel idx_sp500: Ohne Index gibt es keine Liste, die durchsucht werden kann."));
        return universes.definition(code).orElseThrow(() -> new IllegalArgumentException("Der Index " + code
                + " ist für die eigene Berechnung nicht hinterlegt. Möglich sind: "
                + String.join(", ", universes.definitions().stream().map(definition -> "idx_" + definition.code()).toList()) + "."));
    }

    @Override public ScreenerTable fetch(ScreenerProfile profile) {
        IndexUniverses.Definition definition;
        List<LocalFilter> filters;
        try {
            definition = check(profile.filters());
            filters = LocalFilter.parse(profile.filters());
        } catch (IllegalArgumentException invalid) {
            throw new ScreenerException(invalid.getMessage());
        }
        IndexUniverses.Universe universe = universes.find(definition.code()).orElseThrow(() -> new ScreenerException(
                "Für " + definition.label() + " sind noch keine Indexmitglieder gesammelt. Die Marktübersicht lädt sie von selbst nach."));
        boolean connected = online.getAsBoolean();

        List<IndexMember> members = universe.members();
        List<Assessed> assessed = new ArrayList<>();
        List<String> withoutBars = new ArrayList<>();
        RuntimeException lastFailure = null;
        for (int i = 0; i < members.size(); i++) {
            if (Thread.currentThread().isInterrupted()) throw new ScreenerException("Die Berechnung wurde abgebrochen.");
            IndexMember member = members.get(i);
            progress.accept(new Progress(i, members.size(), member.name()));
            DailySeries series = null;
            try {
                series = history.series(member.isin(), member.name(), definition.market(), StockMetrics.SESSIONS_NEEDED).orElse(null);
            } catch (RuntimeException failure) {
                lastFailure = failure;
            }
            if (series == null || series.bars().size() < 2) withoutBars.add(member.name());
            else assessed.add(new Assessed(member, series, StockMetrics.of(series, engine)));
        }
        progress.accept(new Progress(members.size(), members.size(), ""));

        LocalDate reference = reference(assessed);
        List<Assessed> hits = new ArrayList<>();
        List<String> open = new ArrayList<>(withoutBars);
        int foreign = 0;
        int decided = 0;
        for (Assessed candidate : assessed) {
            if (candidate.metrics().session().isBefore(reference.minusDays(STALE_DAYS))) {
                open.add(candidate.member().name());
                continue;
            }
            boolean failed = false;
            boolean unknown = false;
            boolean volumeUnknown = false;
            for (LocalFilter filter : filters) {
                LocalFilter.Verdict verdict = filter.test(candidate.metrics());
                if (verdict == LocalFilter.Verdict.FAIL) failed = true;
                if (verdict == LocalFilter.Verdict.UNKNOWN) {
                    unknown = true;
                    if (filter.volume() && !candidate.metrics().homeVolume()) volumeUnknown = true;
                }
            }
            // One condition that is clearly not met settles the matter, whatever else is unknown.
            if (failed) {
                decided++;
            } else if (unknown) {
                open.add(candidate.member().name());
                if (volumeUnknown) foreign++;
            } else {
                decided++;
                hits.add(candidate);
            }
        }

        if (decided < Math.ceil(members.size() * REQUIRED_COVERAGE)) {
            String reason;
            if (assessed.isEmpty() && !connected) {
                reason = "Die Kurshistorien kommen über die Brokerverbindung. Bitte zuerst anmelden.";
            } else if (foreign > 0 && foreign >= open.size() / 2) {
                reason = "Für " + foreign + " Mitglieder liefert die Brokerverbindung keinen Handelsplatz in "
                        + definition.market().currency() + " (" + definition.market().label() + "); das Volumen deutscher Handelsplätze taugt für den Volumenfilter nicht.";
            } else {
                reason = "Für " + open.size() + " Mitglieder fehlen Kurse oder die Historie ist zu kurz"
                        + (lastFailure == null || lastFailure.getMessage() == null ? "." : " (" + lastFailure.getMessage() + ").");
            }
            throw new ScreenerException("Nur " + decided + " von " + members.size() + " Mitgliedern von " + definition.label()
                    + " ließen sich bewerten. " + reason);
        }

        hits.sort(Order.of(profile.order()).comparator);
        List<ScreenerRow> rows = new ArrayList<>();
        for (Assessed hit : hits) rows.add(row(rows.size() + 1, hit));
        List<String> notes = new ArrayList<>();
        if (!open.isEmpty()) {
            notes.add(decided + " von " + members.size() + " Mitgliedern bewertet; nicht bewertbar: " + names(open) + ".");
        }
        if (!universe.complete()) {
            notes.add("Die gesammelte Indexliste ist unvollständig (" + members.size() + " von " + universe.expected() + " Mitgliedern).");
        }
        if (!connected) notes.add("Ohne Brokerverbindung aus gespeicherten Kursen berechnet.");
        return new ScreenerTable(COLUMNS, rows, rows.size(), true, rows.isEmpty(), ScreenerTable.Access.COMPUTED,
                "Tagesschluss " + DAY.format(reference) + " (" + definition.market().label() + ")", notes);
    }

    /** The day most members' newest bar belongs to; the newest of them on a tie. */
    private static LocalDate reference(List<Assessed> assessed) {
        Map<LocalDate, Integer> counts = new HashMap<>();
        for (Assessed candidate : assessed) counts.merge(candidate.metrics().session(), 1, Integer::sum);
        return counts.entrySet().stream()
                .max(Map.Entry.<LocalDate, Integer>comparingByValue().thenComparing(Map.Entry.comparingByKey()))
                .map(Map.Entry::getKey).orElse(LocalDate.MIN.plusDays(STALE_DAYS));
    }

    private static String names(List<String> names) {
        int shown = Math.min(names.size(), 8);
        return String.join(", ", names.subList(0, shown)) + (names.size() > shown ? " und " + (names.size() - shown) + " weitere" : "");
    }

    /** The broker's symbol when it has one, otherwise the ISIN, which also finds the instrument. */
    private static ScreenerRow row(int rank, Assessed hit) {
        DailySeries series = hit.series();
        StockMetrics metrics = hit.metrics();
        String symbol = series.symbol().isEmpty() ? series.isin() : series.symbol();
        Map<String, String> cells = new LinkedHashMap<>();
        cells.put("Ticker", symbol);
        cells.put(ISIN, series.isin());
        cells.put(PRICE, number(metrics.close(), "#,##0.00"));
        cells.put(CHANGE, percent(metrics.change()));
        cells.put(RSI, number(metrics.rsi(), "0.00"));
        cells.put(SMA200, percent(metrics.distance(metrics.sma200())));
        cells.put(SMA50, percent(metrics.distance(metrics.sma50())));
        cells.put(SMA20, percent(metrics.distance(metrics.sma20())));
        cells.put(SMA200_TREND, percent(metrics.sma200Trend()));
        cells.put(AVERAGE_VOLUME, metrics.homeVolume() ? volume(metrics.averageVolume()) : "");
        cells.put(VOLUME, metrics.homeVolume() ? volume(metrics.volume()) : "");
        cells.put(RELATIVE_VOLUME, metrics.homeVolume() ? number(metrics.relativeVolume(), "0.00") : "");
        cells.put(ATR_LOSS, number(metrics.lossInAtr(), "0.0"));
        cells.put(CURRENCY, series.listing().currency());
        cells.put(VENUE, series.listing().venue());
        cells.put(SESSION, DAY.format(metrics.session()));
        return new ScreenerRow(rank, symbol, series.listing().venue(), hit.member().name(), EarningsDate.unknown(), cells);
    }

    private static String number(double value, String pattern) {
        if (Double.isNaN(value)) return "";
        return new DecimalFormat(pattern, DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(value);
    }

    private static String percent(double value) {
        if (Double.isNaN(value)) return "";
        return new DecimalFormat("+0.00;−0.00", DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(value) + " %";
    }

    private static String volume(double value) {
        if (Double.isNaN(value)) return "";
        if (value >= 1_000_000) return number(value / 1_000_000, "0.00") + " Mio.";
        if (value >= 1_000) return number(value / 1_000, "0.0") + " Tsd.";
        return number(value, "0");
    }

    /** Sort orders a computed run can honour; report dates are not part of the bars. */
    private enum Order {
        LOSS("Tagesveränderung aufsteigend (größter Verlust zuerst)", Comparator.comparingDouble(hit -> nanLast(hit.metrics().change()))),
        GAIN("Tagesveränderung absteigend", Comparator.comparingDouble(hit -> nanLast(-hit.metrics().change()))),
        RSI_UP("RSI (14) aufsteigend", Comparator.comparingDouble(hit -> nanLast(hit.metrics().rsi()))),
        RSI_DOWN("RSI (14) absteigend", Comparator.comparingDouble(hit -> nanLast(-hit.metrics().rsi()))),
        VOLUME_DOWN("Volumen absteigend", Comparator.comparingDouble(hit -> nanLast(-hit.metrics().volume()))),
        NAME("Unternehmen aufsteigend", Comparator.comparing(hit -> hit.member().name().toLowerCase(Locale.ROOT)));

        private final String label;
        private final Comparator<Assessed> comparator;

        Order(String label, Comparator<Assessed> comparator) {
            this.label = label;
            // Equal figures keep a stable order by name, so two runs on the same bars rank alike.
            this.comparator = comparator.thenComparing(hit -> hit.member().name());
        }

        static Order of(String code) {
            return switch (code == null ? "" : code.toLowerCase(Locale.ROOT)) {
                case "-change" -> GAIN;
                case "rsi" -> RSI_UP;
                case "-rsi" -> RSI_DOWN;
                case "-volume" -> VOLUME_DOWN;
                case "ticker", "company" -> NAME;
                default -> LOSS;
            };
        }

        private static double nanLast(double value) {
            return Double.isNaN(value) ? Double.MAX_VALUE : value;
        }
    }
}
