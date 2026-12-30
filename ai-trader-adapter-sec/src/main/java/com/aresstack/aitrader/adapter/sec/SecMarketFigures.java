package com.aresstack.aitrader.adapter.sec;

import com.aresstack.aitrader.application.research.screener.StockFiguresPort;
import com.aresstack.aitrader.application.research.sectors.StockSectors;
import com.aresstack.aitrader.domain.research.screener.StockFigures;
import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Shares, profit, revenue, dividend and equity of all US companies at once. The SEC hands out one reported figure of
 * one period for every company in a single answer ("frames"), so a whole market costs as many requests as a handful of
 * companies read one by one. Needs neither a key nor a contact.
 *
 * <p>The last twelve months are the last four quarters. Companies report the fourth quarter only as part of the year,
 * so it is the year minus the other three. The number of shares is the one on the cover of the newest report; where a
 * company with several share classes states none, the average of the quarter stands in.
 */
public final class SecMarketFigures implements StockFiguresPort {
    static final String FRAME = "https://data.sec.gov/api/xbrl/frames/%s/%s/%s/%s.json";
    static final String SOURCE = "SEC EDGAR";
    private static final String RESOURCE = "us-figures.tsv";

    private static final List<String> NET_INCOME = List.of("NetIncomeLoss", "NetIncomeLossAvailableToCommonStockholdersBasic", "ProfitLoss");
    /** What a bank calls its revenue; the ordinary concept would count the interest it passes on. */
    private static final String BANK_REVENUE = "RevenuesNetOfInterestExpense";
    /** A company uses one of these for the whole and may use another for a part of it. */
    private static final List<String> TOTAL_REVENUE = List.of("Revenues", "RevenueFromContractWithCustomerExcludingAssessedTax", "RegulatedAndUnregulatedOperatingRevenue");
    /** With the taxes on tobacco or fuel, so only where a company states nothing else. */
    private static final String TAXED_REVENUE = "RevenueFromContractWithCustomerIncludingAssessedTax";
    private static final List<String> DIVIDEND = List.of("CommonStockDividendsPerShareDeclared", "CommonStockDividendsPerShareCashPaid");
    private static final List<String> DIVIDENDS_PAID = List.of("PaymentsOfDividendsCommonStock", "PaymentsOfDividends", "PaymentsOfOrdinaryDividends");
    private static final String AVERAGE_SHARES = "WeightedAverageNumberOfDilutedSharesOutstanding";
    private static final List<String> SHARES = List.of("EntityCommonStockSharesOutstanding", "CommonStockSharesOutstanding");
    private static final List<String> EQUITY = List.of("StockholdersEquity", "StockholdersEquityIncludingPortionAttributableToNoncontrollingInterest");
    /** A share that is only a part of what the company counts: 1,500 Berkshire B are one A. */
    private static final Map<String, Double> PARTS = Map.of("US0846707026", 1500d);

    private final SecHttp.Transport transport;
    private final SecDirectory directory;
    private final Clock clock;
    private final JsonFactory json = new JsonFactory();

    public SecMarketFigures(SecHttp http, Clock clock) {
        this(http::get, clock);
    }

    SecMarketFigures(SecHttp.Transport transport, Clock clock) {
        this.transport = transport;
        this.directory = new SecDirectory(transport, () -> false);
        this.clock = clock;
    }

    @Override public Map<String, StockFigures> shipped() {
        Map<String, StockFigures> result = new LinkedHashMap<>();
        try (InputStream stream = SecMarketFigures.class.getResourceAsStream(RESOURCE)) {
            if (stream == null) return Map.of();
            BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                if (!line.isBlank() && !line.startsWith("#")) {
                    StockFigures figures = SecFigureRows.read(line, SOURCE);
                    result.put(figures.isin(), figures);
                }
            }
        } catch (IOException unreadable) {
            throw new IllegalStateException(RESOURCE + " ist nicht lesbar.", unreadable);
        }
        return result;
    }

    @Override public Map<String, StockFigures> load(Collection<String> isins) {
        Map<String, Reported> companies = new HashMap<>();
        Map<String, Reported> byIsin = new LinkedHashMap<>();
        for (String isin : isins) {
            SecDirectory.Company company = company(isin).orElse(null);
            if (company == null) continue;
            Reported reported = companies.computeIfAbsent(company.cik(), any -> new Reported());
            // Before a reorganisation the same company reported under another number.
            if (!company.earlierCik().isEmpty()) companies.putIfAbsent(company.earlierCik(), reported);
            byIsin.put(isin, reported);
        }
        if (byIsin.isEmpty()) return Map.of();

        LocalDate today = LocalDate.now(clock);
        List<String> years = List.of("CY" + (today.getYear() - 2), "CY" + (today.getYear() - 1), "CY" + today.getYear());
        List<String> spans = new ArrayList<>(quarters(today, 9));
        spans.addAll(years);
        List<String> days = quarters(today, 5).stream().map(quarter -> quarter + "I").toList();
        for (String concept : NET_INCOME) read("us-gaap", concept, "USD", spans, companies);
        read("us-gaap", BANK_REVENUE, "USD", spans, companies);
        for (String concept : TOTAL_REVENUE) read("us-gaap", concept, "USD", spans, companies);
        read("us-gaap", TAXED_REVENUE, "USD", spans, companies);
        for (String concept : DIVIDEND) read("us-gaap", concept, "USD-per-shares", spans, companies);
        for (String concept : DIVIDENDS_PAID) read("us-gaap", concept, "USD", years, companies);
        read("us-gaap", AVERAGE_SHARES, "shares", spans, companies);
        read("dei", SHARES.get(0), "shares", days, companies);
        read("us-gaap", SHARES.get(1), "shares", days, companies);
        for (String concept : EQUITY) read("us-gaap", concept, "USD", days, companies);

        Map<String, StockFigures> result = new LinkedHashMap<>();
        byIsin.forEach((isin, reported) -> reported.figures(isin, PARTS.getOrDefault(isin, 1d)).ifPresent(figures -> result.put(isin, figures)));
        if (result.isEmpty()) throw new IllegalStateException("Die SEC lieferte keine Geschäftszahlen.");
        return result;
    }

    private Optional<SecDirectory.Company> company(String isin) {
        Optional<SecDirectory.Company> share = directory.byIsin(isin);
        // Companies with their seat abroad have no US ISIN; the classification names their ticker symbol.
        return share.isPresent() ? share : SECTORS.find(isin).map(StockSectors.Classified::symbol).filter(symbol -> !symbol.isEmpty()).flatMap(directory::byTicker);
    }

    private static final StockSectors SECTORS = new StockSectors();

    /** The newest calendar quarters up to today, oldest first, e.g. "CY2026Q3". */
    private static List<String> quarters(LocalDate today, int count) {
        List<String> result = new ArrayList<>();
        for (int back = count - 1; back >= 0; back--) {
            LocalDate day = today.minusMonths(3L * back);
            result.add("CY" + day.getYear() + "Q" + ((day.getMonthValue() - 1) / 3 + 1));
        }
        return result;
    }

    private void read(String taxonomy, String concept, String unit, List<String> periods, Map<String, Reported> companies) {
        for (String period : periods) {
            String body = frame(URI.create(String.format(FRAME, taxonomy, concept, unit, period)));
            if (body.isEmpty()) continue;
            try (JsonParser parser = json.createParser(body)) {
                while (parser.nextToken() != null) {
                    if (parser.currentToken() == JsonToken.FIELD_NAME && parser.currentName().equals("data")) {
                        parser.nextToken();
                        while (parser.nextToken() == JsonToken.START_OBJECT) fact(parser, concept, companies);
                    }
                }
            } catch (IOException unreadable) {
                throw new IllegalStateException("Die Geschäftszahlen der SEC sind nicht lesbar.");
            }
        }
    }

    private static void fact(JsonParser parser, String concept, Map<String, Reported> companies) throws IOException {
        String cik = "";
        LocalDate start = null;
        LocalDate end = null;
        double value = Double.NaN;
        while (parser.nextToken() == JsonToken.FIELD_NAME) {
            String field = parser.currentName();
            parser.nextToken();
            switch (field) {
                case "cik" -> cik = parser.getText();
                case "start" -> start = LocalDate.parse(parser.getText());
                case "end" -> end = LocalDate.parse(parser.getText());
                case "val" -> value = parser.getDoubleValue();
                default -> parser.skipChildren();
            }
        }
        Reported reported = companies.get(cik);
        if (reported != null && end != null && !Double.isNaN(value)) reported.add(concept, start, end, value);
    }

    /** Empty for a period nobody has reported yet. */
    private String frame(URI address) {
        SecHttp.Response response;
        try {
            response = transport.get(address);
        } catch (IOException unreachable) {
            throw new IllegalStateException("Die SEC ist nicht erreichbar.", unreachable);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Der Abruf wurde abgebrochen.");
        }
        if (response.status() == 404) return "";
        if (response.status() != 200) throw new IllegalStateException("Die SEC antwortete mit Status " + response.status() + ".");
        return response.body();
    }

    /** What one company has reported, by concept and period. */
    static final class Reported {
        record Span(LocalDate start, LocalDate end) {
            long days() {
                return ChronoUnit.DAYS.between(start, end);
            }
        }

        /** A figure of the newest period and of the one a year earlier. */
        record Year(double value, LocalDate end, double newest, double yearAgo) {
        }

        record Count(double value, LocalDate day) {
        }

        private final Map<String, Map<Span, Double>> spans = new HashMap<>();
        private final Map<String, TreeMap<LocalDate, Double>> days = new HashMap<>();

        void add(String concept, LocalDate start, LocalDate end, double value) {
            if (start == null) days.computeIfAbsent(concept, any -> new TreeMap<>()).put(end, value);
            else spans.computeIfAbsent(concept, any -> new HashMap<>()).put(new Span(start, end), value);
        }

        Optional<StockFigures> figures(String isin, double parts) {
            Year income = newest(NET_INCOME);
            Year revenue = revenue();
            // Less revenue than profit: only a part of the revenue was reported under these names.
            if (revenue != null && income != null && revenue.value() < income.value()) revenue = null;
            Count shares = shares();
            Count equity = count(EQUITY);
            if (income == null && revenue == null && shares == null) return Optional.empty();
            LocalDate asOf = income != null ? income.end() : revenue != null ? revenue.end() : shares.day();
            double outstanding = shares == null ? Double.NaN : shares.value() * parts;
            return Optional.of(new StockFigures(isin, "USD", asOf, outstanding, Double.NaN, value(income), value(revenue), growth(income), growth(revenue),
                    dividend(outstanding) / parts, equity == null ? Double.NaN : equity.value(), SOURCE));
        }

        private static double value(Year year) {
            return year == null ? Double.NaN : year.value();
        }

        private static double growth(Year year) {
            return year == null || !(year.yearAgo() > 0) ? Double.NaN : (year.newest() / year.yearAgo() - 1) * 100;
        }

        /** Per share as declared; where a company only states what it paid in total, that divided by its shares. */
        private double dividend(double shares) {
            Year declared = newest(DIVIDEND);
            Year paid = newest(DIVIDENDS_PAID);
            boolean gone = declared != null && paid != null && ChronoUnit.DAYS.between(declared.end(), paid.end()) > 300;
            if (declared != null && !gone) return declared.value();
            if (paid != null) return paid.value() / shares;
            // Who reports profits but never a dividend pays none.
            return newest(NET_INCOME) != null ? 0 : Double.NaN;
        }

        private Year revenue() {
            List<Year> stated = new ArrayList<>();
            stated.add(newest(List.of(BANK_REVENUE)));
            stated.add(TOTAL_REVENUE.stream().map(concept -> newest(List.of(concept))).filter(Objects::nonNull)
                    .max(Comparator.comparing(Year::end).thenComparingDouble(Year::value)).orElse(null));
            stated.add(newest(List.of(TAXED_REVENUE)));
            stated.removeIf(Objects::isNull);
            LocalDate newest = stated.stream().map(Year::end).max(Comparator.naturalOrder()).orElse(null);
            return stated.stream().filter(year -> !year.end().isBefore(newest.minusDays(20))).findFirst().orElse(null);
        }

        private Count shares() {
            Count count = countedShares();
            // A few companies state millions and call them shares; none in these markets has only some hundreds.
            return count == null || count.value() >= 100_000 ? count : new Count(count.value() * 1e6, count.day());
        }

        private Count countedShares() {
            Count average = averageShares();
            for (String concept : SHARES) {
                Count count = count(List.of(concept));
                // A cover that counts only one of several share classes is far off the average.
                if (count != null && (average == null || count.value() > 0.7 * average.value() && count.value() < 1.5 * average.value())) return count;
            }
            if (average != null) return average;
            Year paid = newest(DIVIDENDS_PAID);
            Year declared = newest(DIVIDEND);
            return paid == null || declared == null || !(declared.value() > 0) ? null : new Count(paid.value() / declared.value(), paid.end());
        }

        private Count averageShares() {
            return spans.getOrDefault(AVERAGE_SHARES, Map.of()).entrySet().stream().max(Map.Entry.comparingByKey(Comparator.comparing(Span::end)))
                    .map(entry -> new Count(entry.getValue(), entry.getKey().end())).orElse(null);
        }

        private Count count(List<String> concepts) {
            for (String concept : concepts) {
                TreeMap<LocalDate, Double> known = days.get(concept);
                if (known != null) return new Count(known.lastEntry().getValue(), known.lastKey());
            }
            return null;
        }

        /** The concept whose newest period is the newest; the first one where several are equally new. */
        private Year newest(List<String> concepts) {
            Year best = null;
            for (String concept : concepts) {
                Year year = year(spans.getOrDefault(concept, Map.of()));
                if (year != null && (best == null || year.end().isAfter(best.end()))) best = year;
            }
            return best;
        }

        static Year year(Map<Span, Double> facts) {
            TreeMap<LocalDate, Map.Entry<Span, Double>> quarters = new TreeMap<>();
            TreeMap<LocalDate, Map.Entry<Span, Double>> years = new TreeMap<>();
            for (Map.Entry<Span, Double> fact : facts.entrySet()) {
                long length = fact.getKey().days();
                if (length >= 75 && length <= 105) quarters.put(fact.getKey().end(), fact);
                else if (length >= 340 && length <= 380) years.put(fact.getKey().end(), fact);
            }
            for (Map.Entry<Span, Double> year : years.values()) {
                List<Map.Entry<Span, Double>> inside = quarters.values().stream()
                        .filter(quarter -> !quarter.getKey().start().isBefore(year.getKey().start().minusDays(5))
                                && !quarter.getKey().end().isAfter(year.getKey().end().plusDays(5))).toList();
                if (inside.size() != 3) continue;
                LocalDate reported = inside.getLast().getKey().end();
                if (ChronoUnit.DAYS.between(reported, year.getKey().end()) <= 60) continue;
                double rest = year.getValue() - inside.stream().mapToDouble(Map.Entry::getValue).sum();
                Span span = new Span(reported.plusDays(1), year.getKey().end());
                quarters.put(span.end(), Map.entry(span, rest));
            }
            List<Map.Entry<Span, Double>> all = new ArrayList<>(quarters.values());
            List<Map.Entry<Span, Double>> four = all.size() < 4 ? List.of() : all.subList(all.size() - 4, all.size());
            boolean whole = !four.isEmpty() && ChronoUnit.DAYS.between(four.getFirst().getKey().start(), four.getLast().getKey().end()) <= 385;
            Map.Entry<Span, Double> lastYear = years.isEmpty() ? null : years.lastEntry().getValue();
            if (whole && (lastYear == null || !lastYear.getKey().end().isAfter(four.getLast().getKey().end()))) {
                Map.Entry<Span, Double> newest = four.getLast();
                return new Year(four.stream().mapToDouble(Map.Entry::getValue).sum(), newest.getKey().end(), newest.getValue(), before(all, newest.getKey().end()));
            }
            if (lastYear == null) return null;
            return new Year(lastYear.getValue(), lastYear.getKey().end(), lastYear.getValue(), before(new ArrayList<>(years.values()), lastYear.getKey().end()));
        }

        /** The value of the period that ended a year before this day; NaN when none did. */
        private static double before(List<Map.Entry<Span, Double>> periods, LocalDate end) {
            List<Map.Entry<Span, Double>> newestFirst = new ArrayList<>(periods);
            Collections.reverse(newestFirst);
            return newestFirst.stream().filter(period -> Math.abs(ChronoUnit.DAYS.between(period.getKey().end(), end) - 365) <= 20)
                    .findFirst().map(Map.Entry::getValue).orElse(Double.NaN);
        }
    }
}
