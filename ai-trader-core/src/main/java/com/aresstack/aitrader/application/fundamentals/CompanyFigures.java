package com.aresstack.aitrader.application.fundamentals;

import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.SecurityFundamentals;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The figures of one company, asked for by meaning instead of by a provider's row label: reported
 * fiscal years, the provider's estimates and the sum of the last four quarters.
 */
public final class CompanyFigures {
    /** A figure of one fiscal year in base units. */
    public record Year(int year, BigDecimal value, String unit) {
    }

    /**
     * @param name    e.g. "Q3"
     * @param figures what the company reported for that quarter this year and last: {@link Year#year} is the year it belongs to
     */
    public record Quarter(String name, CompanyFigures figures) {
    }

    private static final List<CompanyFigure> RESULTS = List.of(CompanyFigure.REVENUE, CompanyFigure.NET_INCOME, CompanyFigure.EPS);
    /** The time of a value that belongs to no fiscal year, such as the sum of the last four quarters: later than every other one. */
    public static final int NOW = Integer.MAX_VALUE;

    private final FundamentalHistory history;
    private final List<SecurityFundamentals> snapshots;
    private final SecurityFundamentals latest;
    /** Every quarter anybody stated; gone through only when somebody asks. */
    private volatile FundamentalHistory quarters;

    private CompanyFigures(FundamentalHistory history, List<SecurityFundamentals> snapshots, SecurityFundamentals latest) {
        this.history = history;
        this.snapshots = snapshots;
        this.latest = latest;
    }

    /** @param snapshots every stored snapshot of one security, in any order */
    public static CompanyFigures of(List<SecurityFundamentals> snapshots) {
        SecurityFundamentals latest = snapshots == null ? null : snapshots.stream().filter(entry -> entry != null && entry.available())
                .max(Comparator.comparing(SecurityFundamentals::collectedAt)).orElse(null);
        return new CompanyFigures(FundamentalHistory.of(snapshots), snapshots == null ? List.of() : snapshots, latest);
    }

    public static CompanyFigures none() {
        return new CompanyFigures(FundamentalHistory.empty(), List.of(), null);
    }

    /** When somebody last reported what the company sold or earned; 0 when nobody did. */
    private static int lastResult(FundamentalHistory history) {
        return history.series().stream().filter(series -> isResult(series.label()))
                .flatMap(series -> series.points().stream()).filter(point -> !point.estimate()).mapToInt(FundamentalHistory.Point::year).max().orElse(0);
    }

    /** Whether a provider's row says what the company sold or earned: a time without such a row has not been reported. */
    public static boolean isResult(String label) {
        return RESULTS.stream().anyMatch(figure -> figure.matches(label));
    }

    public boolean isEmpty() {
        return latest == null || latest.figures().isEmpty();
    }

    public FundamentalHistory history() {
        return history;
    }

    /**
     * The quarters of a company that has not reported a whole year so far, such as one that is new at the stock exchange;
     * empty for every other one. {@link FundamentalHistory.Point#year} counts them as {@link FundamentalHistory#order} does.
     */
    public FundamentalHistory quarters() {
        return lastResult(history) > 0 ? FundamentalHistory.empty() : everyQuarter();
    }

    /** The newest of these {@link #quarters} beside the same one a year before; empty for a company with a whole year. */
    public Optional<Quarter> lastQuarter() {
        return lastResult(history) > 0 ? Optional.empty() : lately();
    }

    /**
     * The quarters of any company, also beside its whole years; empty when it reports only once a year. What it owned at the
     * end of a year counts for the fourth quarter, however long ago that is.
     */
    public FundamentalHistory everyQuarter() {
        FundamentalHistory known = quarters;
        if (known == null) {
            known = FundamentalHistory.quarters(snapshots);
            quarters = known = lastResult(known) > 0 ? known : FundamentalHistory.empty();
        }
        return known;
    }

    /** How the company did lately: its newest quarter beside the same one a year before. Empty when a whole year has been reported since. */
    public Optional<Quarter> lately() {
        int newest = lastResult(everyQuarter());
        return newest == 0 || newest < endOf(lastResult(history)) ? Optional.empty()
                : Optional.of(new Quarter(FundamentalHistory.quarter(newest).substring(0, 2), new CompanyFigures(everyQuarter().alike(newest), List.of(), latest)));
    }

    /**
     * The newest quarter as {@link FundamentalHistory#order} counts it, as long as the company has reported at least one since
     * its last whole year; 0 otherwise.
     */
    public int newestSinceTheYear() {
        int newest = lastResult(everyQuarter());
        return newest > endOf(lastResult(history)) ? newest : 0;
    }

    /** The fourth quarter of a year as {@link FundamentalHistory#order} counts it. */
    private static int endOf(int year) {
        return year == 0 ? 0 : 4 * year + 4;
    }

    public Optional<SecurityFundamentals> latest() {
        return Optional.ofNullable(latest);
    }

    public String source() {
        return latest == null ? "" : latest.source();
    }

    public Instant collectedAt() {
        return latest == null ? null : latest.collectedAt();
    }

    /** Reported fiscal years, oldest first; empty when the provider mixes units over the years. */
    public List<Year> reported(CompanyFigure figure) {
        return years(figure, false);
    }

    /** The provider's estimates for years to come, nearest first. */
    public List<Year> estimated(CompanyFigure figure) {
        return years(figure, true);
    }

    private List<Year> years(CompanyFigure figure, boolean estimates) {
        return series(figure).map(series -> series.points().stream().filter(point -> point.estimate() == estimates)
                .map(point -> new Year(point.year(), point.value(), series.unit())).toList()).orElse(List.of());
    }

    public Optional<Year> lastReported(CompanyFigure figure) {
        List<Year> years = reported(figure);
        return years.isEmpty() ? Optional.empty() : Optional.of(years.getLast());
    }

    /**
     * The value over the last four quarters, or for a balance figure the newest one: what the provider
     * states without a fiscal year. Empty when it only knows whole years.
     */
    public Optional<Year> running(CompanyFigure figure) {
        if (latest == null) return Optional.empty();
        FundamentalFigure found = null;
        for (FundamentalFigure entry : latest.figures()) {
            if (!entry.present() || entry.kind() == FundamentalFigure.Kind.ESTIMATE || !figure.matches(entry.label())) continue;
            if (FundamentalHistory.year(entry.period()) != null) continue;
            String period = entry.period().toLowerCase(Locale.ROOT);
            boolean now = period.isBlank() || period.contains("aktuell") || period.contains("letzt");
            if (trailing(period)) return Optional.of(year(entry));
            if (now && found == null) found = entry;
        }
        return Optional.ofNullable(found).map(CompanyFigures::year).or(() -> figure.statement() == CompanyFigure.Statement.BALANCE ? lastBalance(figure) : Optional.empty());
    }

    /**
     * What stands in a provider's row for today: the sum of the last four quarters, or what the company owned at the end of
     * the newest one. Empty when nothing has been reported since the last whole year, or not for this row.
     */
    public Optional<FundamentalHistory.Point> running(String label) {
        int newest = newestSinceTheYear();
        if (latest == null || newest == 0) return Optional.empty();
        return latest.figures().stream().filter(entry -> entry.present() && entry.label().equals(label) && entry.kind() != FundamentalFigure.Kind.ESTIMATE && trailing(entry.period()))
                .findFirst().map(entry -> new FundamentalHistory.Point(NOW, entry.period(), entry.kind(), entry.baseValue(), plainUnit(entry.unit()), entry.rawText(), latest.collectedAt(), latest.collectedAt()))
                .or(() -> !FundamentalHistory.ofOneDay(label) ? Optional.empty() : everyQuarter().series(label).flatMap(series -> series.point(newest)).map(point -> new FundamentalHistory.Point(NOW, point.period(),
                        point.kind(), point.value(), point.unit(), point.rawText(), point.knownSince(), point.collectedAt())));
    }

    private static boolean trailing(String period) {
        String text = period.toLowerCase(Locale.ROOT);
        return text.contains("12 monate") || text.contains("ttm") || text.contains("zwölf monate");
    }

    /** What the company owned when its last quarter ended; empty when the last whole year is newer. */
    private Optional<Year> lastBalance(CompanyFigure figure) {
        int wholeYear = lastReported(figure).map(year -> endOf(year.year())).orElse(0);
        return latest.figures().stream().filter(entry -> entry.present() && entry.period().startsWith("Q") && figure.matches(entry.label())
                        && FundamentalHistory.order(entry.period()) >= wholeYear)
                .max(Comparator.comparingInt(entry -> FundamentalHistory.order(entry.period()))).map(CompanyFigures::year);
    }

    private static Year year(FundamentalFigure entry) {
        return new Year(0, entry.baseValue(), plainUnit(entry.unit()));
    }

    /**
     * The newest reported value, preferring the last four quarters over the last whole year. Empty when the company has
     * reported two years or more since: that value says nothing about today.
     */
    public Optional<Year> newest(CompanyFigure figure) {
        return running(figure).or(() -> lastReported(figure).filter(year -> year.year() > lastResult(history) - 2));
    }

    private Optional<FundamentalHistory.Series> series(CompanyFigure figure) {
        return history.series().stream().filter(entry -> !entry.mixedUnits() && figure.matches(entry.label()))
                .max(Comparator.comparingInt(entry -> entry.points().size()));
    }

    /** Interest-bearing debt per year; when the provider has no such row, everything that is not the company's own. */
    public List<Year> debt() {
        List<Year> stated = reported(CompanyFigure.DEBT);
        if (!stated.isEmpty()) return stated;
        List<Year> equity = reported(CompanyFigure.EQUITY);
        return reported(CompanyFigure.TOTAL_ASSETS).stream().flatMap(total -> equity.stream()
                .filter(own -> own.year() == total.year() && own.unit().equals(total.unit()))
                .map(own -> new Year(total.year(), total.value().subtract(own.value()), total.unit()))).toList();
    }

    /** Share of the company's own money per year in percent, stated or computed from the balance sheet. */
    public List<Year> equityRatio() {
        List<Year> stated = reported(CompanyFigure.EQUITY_RATIO);
        if (!stated.isEmpty()) return stated;
        List<Year> equity = reported(CompanyFigure.EQUITY);
        return reported(CompanyFigure.TOTAL_ASSETS).stream().filter(total -> total.value().signum() > 0).flatMap(total -> equity.stream()
                .filter(own -> own.year() == total.year() && own.unit().equals(total.unit()))
                .map(own -> new Year(total.year(), own.value().movePointRight(2).divide(total.value(), MathContext.DECIMAL32), "%"))).toList();
    }

    /** The currency in a unit text such as "Mio. EUR", "USD" or "$"; empty for a plain number or percent. */
    public static String currency(String unit) {
        if (unit == null) return "";
        String text = plainUnit(unit).toUpperCase(Locale.ROOT);
        if (text.contains("€")) return "EUR";
        if (text.contains("$")) return "USD";
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("\\b([A-Z]{3})\\b").matcher(text);
        return matcher.find() ? matcher.group(1) : "";
    }

    static String plainUnit(String unit) {
        return unit == null ? "" : unit.replaceAll("(?i)\\b(mrd|mio|tsd)\\b\\.?", "").strip();
    }
}
