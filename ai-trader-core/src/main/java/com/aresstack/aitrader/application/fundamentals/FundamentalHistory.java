package com.aresstack.aitrader.application.fundamentals;

import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.SecurityFundamentals;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The fiscal-year figures of one security as series over the years, built from every stored
 * snapshot. Only what the provider stated is kept: a year without a value stays a gap, nothing
 * is interpolated and no ratio is derived from prices. The provider names fiscal years but no
 * publication dates, so each value carries the time it was first read here instead; a reader
 * can tell a reported figure from an estimate and from when on it was known to this application.
 */
public final class FundamentalHistory {
    private static final Pattern YEAR = Pattern.compile("((?:19|20)\\d{2})(?:/(\\d{2}|\\d{4}))?\\s*(e?)", Pattern.CASE_INSENSITIVE);
    private static final Pattern QUARTER = Pattern.compile("Q([1-4]) ((?:19|20)\\d{2})");

    /** Groups of the overview, in display order. */
    public enum Group {
        VALUATION("Bewertung"), EARNINGS("Ertragslage"), BALANCE("Bilanz"), CASH_FLOW("Cashflow"), DIVIDEND("Dividende"), OTHER("Weitere");

        private final String label;

        Group(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        /** Sorted by the provider's row label; an unknown label lands in {@link #OTHER}. */
        public static Group of(String label) {
            String text = label == null ? "" : label.toLowerCase(Locale.ROOT);
            if (text.startsWith("kgv") || text.startsWith("kbv") || text.startsWith("kuv") || text.startsWith("kcv")
                    || text.contains("marktkap") || text.startsWith("peg") || text.contains("kurs-")) return VALUATION;
            if (text.contains("dividend") || text.startsWith("div") || text.contains("ausschütt")) return DIVIDEND;
            if (text.contains("cashflow") || text.contains("cash flow") || text.contains("cash-flow")) return CASH_FLOW;
            if (text.contains("eigenkapital") || text.contains("bilanzsumme") || text.contains("verschuld") || text.contains("fremdkapital")
                    || text.contains("verbindlichk") || text.contains("vermögen") || text.contains("schulden") || text.contains("liquid")) return BALANCE;
            if (text.contains("umsatz") || text.contains("ergebnis") || text.contains("gewinn") || text.contains("überschuss")
                    || text.contains("ebit") || text.contains("marge") || text.contains("ertrag") || text.contains("rendite")) return EARNINGS;
            return OTHER;
        }
    }

    /**
     * One fiscal year of one figure.
     *
     * @param year        the fiscal year; for a split year such as "2023/24" the year it ends in
     * @param period      the provider's column text
     * @param value       the value in base units ("Mio." and "Mrd." multiplied out)
     * @param unit        unit of this year without scale words; differs from the one of the series after a currency change
     * @param rawText     the cell as the provider showed it
     * @param knownSince  when a value of this kind for this year was first read; never the publication date
     * @param collectedAt when the shown value was read
     */
    public record Point(int year, String period, FundamentalFigure.Kind kind, BigDecimal value, String unit, String rawText,
                        Instant knownSince, Instant collectedAt) {
        public boolean estimate() {
            return kind == FundamentalFigure.Kind.ESTIMATE;
        }
    }

    /**
     * @param unit        unit without scale words, e.g. "EUR" or "%"; empty for plain numbers
     * @param mixedUnits  true when the years disagree on the unit, e.g. after a currency change
     * @param points      oldest year first, only years with a value
     */
    public record Series(String label, Group group, String unit, boolean mixedUnits, List<Point> points) {
        public Series {
            points = List.copyOf(points);
        }

        /** A series over time needs two years in one unit; a single value belongs in the overview. */
        public boolean chartable() {
            return points.size() >= 2 && !mixedUnits;
        }

        public Optional<Point> point(int year) {
            return points.stream().filter(point -> point.year() == year).findFirst();
        }
    }

    private final List<Series> series;
    private final String source;
    private final Instant collectedAt;

    private FundamentalHistory(List<Series> series, String source, Instant collectedAt) {
        this.series = List.copyOf(series);
        this.source = source;
        this.collectedAt = collectedAt;
    }

    public static FundamentalHistory empty() {
        return new FundamentalHistory(List.of(), "", null);
    }

    /** @param snapshots every stored snapshot of one security, in any order */
    public static FundamentalHistory of(List<SecurityFundamentals> snapshots) {
        return of(snapshots, figure -> year(figure.period()), FundamentalFigure::period);
    }

    /**
     * The same by quarters: {@link Point#year} is then the number {@link #order} gives. What a company owned at the end of a
     * year counts for the fourth quarter; what it sold or earned in a whole year is left out.
     */
    static FundamentalHistory quarters(List<SecurityFundamentals> snapshots) {
        return of(snapshots, figure -> QUARTER.matcher(figure.period().strip()).matches() || figure.kind() != FundamentalFigure.Kind.ESTIMATE
                && year(figure.period()) != null && ofOneDay(figure.label()) ? order(figure.period()) : null, figure -> quarter(order(figure.period())));
    }

    /** Whether a row says what the company owned on one day, not what it earned over a time. */
    static boolean ofOneDay(String label) {
        return CompanyFigure.of(label).filter(figure -> figure.statement() == CompanyFigure.Statement.BALANCE || figure == CompanyFigure.EQUITY_RATIO).isPresent();
    }

    /**
     * @param place the number of the column a figure belongs to; null for one that belongs to none
     * @param named what the column is called
     */
    private static FundamentalHistory of(List<SecurityFundamentals> snapshots, Function<FundamentalFigure, Integer> place, Function<FundamentalFigure, String> named) {
        List<SecurityFundamentals> newestFirst = new ArrayList<>(snapshots == null ? List.<SecurityFundamentals>of() : snapshots);
        newestFirst.removeIf(snapshot -> snapshot == null || !snapshot.available());
        newestFirst.sort(Comparator.comparing(SecurityFundamentals::collectedAt).reversed());
        if (newestFirst.isEmpty()) return empty();
        // Labels in the order of the newest snapshot, then labels only older snapshots knew.
        Set<String> labels = new LinkedHashSet<>();
        for (SecurityFundamentals snapshot : newestFirst) labels.addAll(snapshot.labels());
        List<Series> result = new ArrayList<>();
        for (String label : labels) {
            Map<Integer, Point> years = new TreeMap<>();
            Map<Integer, String> units = new LinkedHashMap<>();
            for (SecurityFundamentals snapshot : newestFirst) {
                for (FundamentalFigure figure : snapshot.series(label)) {
                    Integer year = place.apply(figure);
                    if (year == null || !figure.present()) continue;
                    Point shown = years.get(year);
                    if (shown == null) {
                        years.put(year, new Point(year, named.apply(figure), figure.kind(), figure.baseValue(), plainUnit(figure.unit()),
                                figure.rawText(), snapshot.collectedAt(), snapshot.collectedAt()));
                        units.put(year, plainUnit(figure.unit()));
                    } else if (shown.kind() == figure.kind() && snapshot.collectedAt().isBefore(shown.knownSince())) {
                        // An older snapshot already had a value of this kind: it was known since then.
                        years.put(year, new Point(shown.year(), shown.period(), shown.kind(), shown.value(), shown.unit(),
                                shown.rawText(), snapshot.collectedAt(), shown.collectedAt()));
                    }
                }
            }
            if (years.isEmpty()) continue;
            Set<String> distinct = new LinkedHashSet<>(units.values());
            String unit = units.get(((TreeMap<Integer, Point>) years).lastKey());
            result.add(new Series(label, Group.of(label), unit, distinct.size() > 1, new ArrayList<>(years.values())));
        }
        SecurityFundamentals newest = newestFirst.get(0);
        return new FundamentalHistory(result, newest.source(), newest.collectedAt());
    }

    /** Of a history by quarters one of them and the same one a year before, now by their years. What the newer one lacks is left out. */
    FundamentalHistory alike(int quarter) {
        return new FundamentalHistory(series.stream().filter(entry -> entry.point(quarter).isPresent()).map(entry -> new Series(entry.label(), entry.group(), entry.unit(), entry.mixedUnits(),
                entry.points().stream().filter(point -> point.year() == quarter || point.year() == quarter - 4).map(point -> new Point((point.year() - 1) / 4, point.period(), point.kind(),
                        point.value(), point.unit(), point.rawText(), point.knownSince(), point.collectedAt())).toList())).toList(), source, collectedAt);
    }

    /** Every figure that has at least one fiscal-year value, in the provider's order. */
    public List<Series> series() {
        return series;
    }

    public Optional<Series> series(String label) {
        return series.stream().filter(entry -> entry.label().equals(label)).findFirst();
    }

    public List<Series> group(Group group) {
        return series.stream().filter(entry -> entry.group() == group).toList();
    }

    public boolean isEmpty() {
        return series.isEmpty();
    }

    /** Source of the newest snapshot; empty without data. */
    public String source() {
        return source;
    }

    /** When the newest snapshot was read; null without data. */
    public Instant collectedAt() {
        return collectedAt;
    }

    /** The fiscal year of a column such as "2024", "2026e" or "2023/24"; null for "aktuell" and the like. */
    public static Integer year(String period) {
        if (period == null) return null;
        Matcher matcher = YEAR.matcher(period.strip());
        if (!matcher.matches()) return null;
        int start = Integer.parseInt(matcher.group(1));
        return matcher.group(2) == null ? start : start + 1;
    }

    /**
     * A number that grows from period to period: a fiscal year ends with its fourth quarter, so "2025" counts as "Q4 2025".
     * What names neither, such as "aktuell" or "letzte 12 Monate", is the present and comes last.
     */
    public static int order(String period) {
        Matcher quarter = QUARTER.matcher(period == null ? "" : period.strip());
        if (quarter.matches()) return 4 * Integer.parseInt(quarter.group(2)) + Integer.parseInt(quarter.group(1));
        Integer year = year(period);
        return year == null ? Integer.MAX_VALUE : 4 * year + 4;
    }

    /** The quarter that {@link #order} gives this number, e.g. "Q3 2026". */
    public static String quarter(int order) {
        return "Q" + ((order - 1) % 4 + 1) + " " + (order - 1) / 4;
    }

    private static String plainUnit(String unit) {
        return unit.replace("Mrd.", "").replace("Mio.", "").replace("Tsd.", "").replace("Mrd", "").replace("Mio", "")
                .replace("Tsd", "").strip();
    }
}
