package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.fundamentals.CompanyFigure;
import com.aresstack.aitrader.application.fundamentals.CompanyFigures;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Whether a share is expensive or cheap, answered in words: today's price against the company's own last
 * years and against similar companies, measured by profit, by revenue and by dividend. No judgement is
 * made without something to compare with; the numbers behind every word stay available.
 *
 * @param measures the measures that can be computed, most telling first
 * @param answer   all of them together
 * @param loss     true when the company makes no profit, which rules out the usual yardstick
 */
public record Valuation(List<Measure> measures, Answer answer, boolean loss) {
    /** The last years that say what is usual for this company. */
    static final int YEARS = 5;
    private static final int YEARS_MINIMUM = 3;
    private static final int PEERS_MINIMUM = 3;
    private static final double CHEAPER = 0.85;
    private static final double DEARER = 1.15;

    public enum Kind {
        EARNINGS("Gemessen am Gewinn", CompanyFigure.PE),
        SALES("Gemessen am Umsatz", CompanyFigure.PS),
        DIVIDEND("Dividende", CompanyFigure.DIVIDEND_YIELD);

        private final String label;
        private final CompanyFigure figure;

        Kind(String label, CompanyFigure figure) {
            this.label = label;
            this.figure = figure;
        }

        public String label() {
            return label;
        }

        /** The figure this measure stands on, with its explanation. */
        public CompanyFigure figure() {
            return figure;
        }
    }

    /** Today's price seen from the buyer: a high dividend is as much a good sign as a low multiple. */
    public enum Level {
        CHEAPER, USUAL, DEARER, UNKNOWN
    }

    public enum Answer {
        CHEAP("Eher günstig"), FAIR("Etwa wie üblich bewertet"), DEAR("Eher teuer"), UNKNOWN("Schwer zu beurteilen");

        private final String text;

        Answer(String text) {
            this.text = text;
        }

        public String text() {
            return text;
        }
    }

    /**
     * One measure.
     *
     * @param now       today's multiple, or for the dividend the yield in percent
     * @param basis     which profit, revenue or dividend it stands on, e.g. "letzte 12 Monate" or "Geschäftsjahr 2025";
     *                  also the exchange rate when the company reports in another currency than the price is in
     * @param usual     the median of the company's own last years; null when too few are known
     * @param years     how many years that median covers
     * @param peers     the median of similar companies; null when too few are known
     * @param peerCount how many companies that median covers
     */
    public record Measure(Kind kind, BigDecimal now, String basis, BigDecimal usual, int years, BigDecimal peers, int peerCount) {
        public Level againstPast() {
            return level(kind, now, usual);
        }

        public Level againstPeers() {
            return level(kind, now, peers);
        }

        /** The comparison with the own past in words, e.g. "günstiger als üblich". */
        public String word() {
            if (kind == Kind.DIVIDEND && now.signum() == 0) return "zahlt keine";
            return word(againstPast(), "als üblich", "wie üblich");
        }

        /** The comparison with similar companies in words; empty when too few are known. */
        public String peerWord() {
            return againstPeers() == Level.UNKNOWN ? "" : word(againstPeers(), "als ähnliche Werte", "wie ähnliche Werte");
        }

        private String word(Level level, String more, String same) {
            boolean dividend = kind == Kind.DIVIDEND;
            return switch (level) {
                case CHEAPER -> (dividend ? "höher " : "günstiger ") + more;
                case DEARER -> (dividend ? "niedriger " : "teurer ") + more;
                case USUAL -> same;
                case UNKNOWN -> number();
            };
        }

        /** Today's value with its short name, e.g. "KGV 14,2" or "3,1 %". */
        public String number() {
            return kind == Kind.DIVIDEND ? BriefingText.percent(now.doubleValue())
                    : kind.figure().label() + " " + BriefingText.number(now, now.abs().compareTo(BigDecimal.TEN) >= 0 ? 0 : 1);
        }

        /** Every number behind the words, in sentences. */
        public String details() {
            String unit = kind == Kind.DIVIDEND ? " %" : "";
            String name = kind.figure().label();
            StringBuilder text = new StringBuilder(name).append(" heute: ").append(BriefingText.number(now, 1)).append(unit);
            if (!basis.isBlank()) text.append(" (").append(basis).append(")");
            if (usual != null) text.append("\nÜblich in den letzten ").append(years).append(" Jahren: ").append(BriefingText.number(usual, 1)).append(unit);
            if (peers != null) text.append("\nÄhnliche Werte (").append(peerCount).append("): ").append(BriefingText.number(peers, 1)).append(unit);
            return text.toString();
        }
    }

    public Valuation {
        measures = measures == null ? List.of() : List.copyOf(measures);
    }

    /** What similar companies cost; a null value means that company has none. */
    public record Peer(BigDecimal pe, BigDecimal ps, BigDecimal dividendYield) {
    }

    /**
     * @param price         today's price at the home market
     * @param currency      its currency; figures per share in another currency are not set against it
     * @param yearEndPrices closing price of each past year at the same listing, for companies whose provider
     *                      states profits but no multiples
     */
    public static Valuation of(BigDecimal price, String currency, CompanyFigures figures, Map<Integer, BigDecimal> yearEndPrices,
                               List<Peer> peers) {
        Map<Integer, SharePrices.Close> closes = new HashMap<>();
        if (yearEndPrices != null) yearEndPrices.forEach((year, close) -> closes.put(year, new SharePrices.Close(null, close)));
        return of(new SharePrices(price, currency, closes, "", CurrencyRates.none()), figures, peers);
    }

    /** @param prices today's price at the home market and those of past years, which are told in the currency the company reports in */
    static Valuation of(SharePrices prices, CompanyFigures figures, List<Peer> peers) {
        List<Measure> measures = new ArrayList<>();
        boolean loss = figures.newest(CompanyFigure.EPS).or(() -> figures.newest(CompanyFigure.NET_INCOME))
                .map(value -> value.value().signum() <= 0).orElse(false);
        if (!loss) earnings(prices, figures, peers).ifPresent(measures::add);
        sales(prices, figures, peers).ifPresent(measures::add);
        dividend(prices, figures, peers).ifPresent(measures::add);
        return new Valuation(measures, answer(measures), loss);
    }

    private static Optional<Measure> earnings(SharePrices prices, CompanyFigures figures, List<Peer> peers) {
        Multiple now = figures.newest(CompanyFigure.EPS).flatMap(profit -> multiple(prices, profit, BigDecimal.ONE)).or(() -> stated(figures, CompanyFigure.PE)).orElse(null);
        if (now == null || now.value().signum() <= 0) return Optional.empty();
        List<BigDecimal> past = positive(figures.reported(CompanyFigure.PE).stream().map(CompanyFigures.Year::value).toList());
        if (past.size() < YEARS_MINIMUM) {
            past = positive(figures.reported(CompanyFigure.EPS).stream().map(year -> ratio(prices.atEndOf(year), year.value())).toList());
        }
        return Optional.of(measure(Kind.EARNINGS, now, past, positive(peers.stream().map(Peer::pe).toList())));
    }

    private static Optional<Measure> sales(SharePrices prices, CompanyFigures figures, List<Peer> peers) {
        BigDecimal pieces = shares(figures, 0);
        Multiple now = figures.newest(CompanyFigure.REVENUE).filter(revenue -> pieces != null).flatMap(revenue -> multiple(prices, revenue, pieces))
                .or(() -> stated(figures, CompanyFigure.PS)).orElse(null);
        if (now == null || now.value().signum() <= 0) return Optional.empty();
        List<BigDecimal> past = positive(figures.reported(CompanyFigure.PS).stream().map(CompanyFigures.Year::value).toList());
        if (past.size() < YEARS_MINIMUM) {
            past = positive(figures.reported(CompanyFigure.REVENUE).stream().map(year -> {
                BigDecimal shares = shares(figures, year.year());
                BigDecimal close = prices.atEndOf(year);
                return shares == null || close == null ? null : ratio(close.multiply(shares), year.value());
            }).toList());
        }
        return Optional.of(measure(Kind.SALES, now, past, positive(peers.stream().map(Peer::ps).toList())));
    }

    /** Shares of a year, or the newest count for year 0: stated, else profit divided by profit per share. */
    private static BigDecimal shares(CompanyFigures figures, int year) {
        List<CompanyFigures.Year> stated = figures.reported(CompanyFigure.SHARES);
        if (year == 0) {
            Optional<CompanyFigures.Year> newest = figures.newest(CompanyFigure.SHARES);
            if (newest.isPresent()) return newest.get().value();
        } else {
            for (CompanyFigures.Year entry : stated) if (entry.year() == year) return entry.value();
        }
        List<CompanyFigures.Year> profits = figures.reported(CompanyFigure.NET_INCOME);
        for (int i = profits.size() - 1; i >= 0; i--) {
            CompanyFigures.Year profit = profits.get(i);
            if (year != 0 && profit.year() != year) continue;
            for (CompanyFigures.Year eps : figures.reported(CompanyFigure.EPS)) {
                if (eps.year() == profit.year() && eps.value().signum() != 0 && eps.value().signum() == profit.value().signum()
                        && sameCurrency(eps.unit(), CompanyFigures.currency(profit.unit()))) {
                    return profit.value().divide(eps.value(), MathContext.DECIMAL64);
                }
            }
        }
        return null;
    }

    private static Optional<Measure> dividend(SharePrices prices, CompanyFigures figures, List<Peer> peers) {
        CompanyFigures.Year paid = figures.newest(CompanyFigure.DIVIDEND).orElse(null);
        Multiple now = null;
        if (paid != null && paid.value().signum() == 0) now = new Multiple(BigDecimal.ZERO, basis(paid));
        else if (paid != null) {
            now = prices.today(paid.unit()).filter(price -> price.value().signum() > 0).map(price -> new Multiple(percent(paid, price.value()), basis(paid) + price.how())).orElse(null);
        }
        if (now == null) now = stated(figures, CompanyFigure.DIVIDEND_YIELD).orElse(null);
        if (now == null) return Optional.empty();
        List<BigDecimal> past = positive(figures.reported(CompanyFigure.DIVIDEND_YIELD).stream().map(CompanyFigures.Year::value).toList());
        if (past.size() < YEARS_MINIMUM) {
            past = positive(figures.reported(CompanyFigure.DIVIDEND).stream().map(year -> {
                BigDecimal close = prices.atEndOf(year);
                return close == null || close.signum() <= 0 ? null : percent(year, close);
            }).toList());
        }
        return Optional.of(measure(Kind.DIVIDEND, now, past, positive(peers.stream().map(Peer::dividendYield).toList())));
    }

    private record Multiple(BigDecimal value, String basis) {
    }

    /** Today's price of a number of shares against a figure. */
    private static Optional<Multiple> multiple(SharePrices prices, CompanyFigures.Year figure, BigDecimal shares) {
        return prices.today(figure.unit()).map(price -> {
            BigDecimal ratio = ratio(price.value().multiply(shares), figure.value());
            return ratio == null ? null : new Multiple(ratio, basis(figure) + price.how());
        });
    }

    /** What a dividend is of a price, in percent. */
    private static BigDecimal percent(CompanyFigures.Year dividend, BigDecimal price) {
        return dividend.value().movePointRight(2).divide(price, MathContext.DECIMAL32);
    }

    /** What the provider itself states: the running value, else the one of its newest reported year. */
    private static Optional<Multiple> stated(CompanyFigures figures, CompanyFigure figure) {
        return figures.newest(figure).map(value -> new Multiple(value.value(), basis(value)));
    }

    private static String basis(CompanyFigures.Year value) {
        return value.year() == 0 ? "letzte 12 Monate" : "Geschäftsjahr " + value.year();
    }

    private static boolean sameCurrency(String unit, String currency) {
        String stated = CompanyFigures.currency(unit);
        // A provider that names no currency states figures in the one the share is quoted in.
        return stated.isEmpty() || currency == null || currency.isBlank() || stated.equalsIgnoreCase(currency.strip());
    }

    private static BigDecimal ratio(BigDecimal price, BigDecimal value) {
        return price == null || value == null || value.signum() == 0 ? null : price.divide(value, MathContext.DECIMAL32);
    }

    private static List<BigDecimal> positive(List<BigDecimal> values) {
        return values.stream().filter(value -> value != null && value.signum() > 0).toList();
    }

    private static Measure measure(Kind kind, Multiple now, List<BigDecimal> past, List<BigDecimal> peers) {
        List<BigDecimal> recent = past.size() > YEARS ? past.subList(past.size() - YEARS, past.size()) : past;
        return new Measure(kind, now.value(), now.basis(), recent.size() >= YEARS_MINIMUM ? median(recent) : null, recent.size(),
                peers.size() >= PEERS_MINIMUM ? median(peers) : null, peers.size());
    }

    static BigDecimal median(List<BigDecimal> values) {
        List<BigDecimal> sorted = new ArrayList<>(values);
        sorted.sort(null);
        int middle = sorted.size() / 2;
        return sorted.size() % 2 == 1 ? sorted.get(middle)
                : sorted.get(middle - 1).add(sorted.get(middle)).divide(BigDecimal.valueOf(2), MathContext.DECIMAL64);
    }

    private static Level level(Kind kind, BigDecimal now, BigDecimal yardstick) {
        if (now == null || yardstick == null || yardstick.signum() <= 0) return Level.UNKNOWN;
        double ratio = now.doubleValue() / yardstick.doubleValue();
        if (kind == Kind.DIVIDEND) return ratio <= CHEAPER ? Level.DEARER : ratio >= DEARER ? Level.CHEAPER : Level.USUAL;
        return ratio <= CHEAPER ? Level.CHEAPER : ratio >= DEARER ? Level.DEARER : Level.USUAL;
    }

    /** Profit counts double: it is what a buyer pays for; the own past counts more than the neighbours. */
    private static Answer answer(List<Measure> measures) {
        double sum = 0;
        double weight = 0;
        for (Measure measure : measures) {
            double base = measure.kind() == Kind.EARNINGS ? 2 : measure.kind() == Kind.SALES ? 1 : 0.5;
            for (int i = 0; i < 2; i++) {
                Level level = i == 0 ? measure.againstPast() : measure.againstPeers();
                if (level == Level.UNKNOWN) continue;
                double share = i == 0 ? base : base * 0.5;
                weight += share;
                sum += level == Level.CHEAPER ? -share : level == Level.DEARER ? share : 0;
            }
        }
        if (weight == 0) return Answer.UNKNOWN;
        double mean = sum / weight;
        return mean <= -0.4 ? Answer.CHEAP : mean >= 0.4 ? Answer.DEAR : Answer.FAIR;
    }

    public Optional<Measure> measure(Kind kind) {
        return measures.stream().filter(entry -> entry.kind() == kind).findFirst();
    }

    /** The answer in one line; a company without a profit gets that said first. */
    public String text() {
        if (!loss) return answer.text();
        return answer == Answer.UNKNOWN ? "Macht Verlust, deshalb schwer zu beurteilen" : "Macht Verlust, gemessen am Umsatz " + switch (answer) {
            case CHEAP -> "eher günstig";
            case DEAR -> "eher teuer";
            default -> "wie üblich bewertet";
        };
    }
}
