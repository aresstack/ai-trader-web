package com.aresstack.aitrader.adapter.sec;

import com.aresstack.aitrader.application.company.QuarterResults;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.Month;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BinaryOperator;
import java.util.stream.Stream;

/**
 * Turns the figures of a company's 10-K, 10-Q, 20-F and 40-F reports, which the SEC publishes as structured data,
 * into rows per fiscal year and quarter. A value is taken as the company last filed it, so a later correction
 * counts; a fourth quarter, which no company reports on its own, is the year less its first nine months and says so.
 * Per-share values from before a share split are brought to today's number of shares. Nothing else is adjusted.
 */
final class SecFigures {
    private static final int YEARS = 10;
    private static final int QUARTERS = 8;
    /** Eight quarters and a little more, because fiscal quarters end on different weekdays. */
    private static final int TWO_YEARS = 760;
    /** Period of the sum over the last four quarters. */
    static final String LAST_TWELVE_MONTHS = "letzte 12 Monate";
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final BigDecimal BILLION = BigDecimal.valueOf(1_000_000_000L);
    private static final BigDecimal MILLION = BigDecimal.valueOf(1_000_000L);

    /** One reported value. {@code start} is null for a balance at a day. */
    private record Fact(LocalDate start, LocalDate end, BigDecimal value, String form, LocalDate filed, String filing, int fiscalYear, boolean wholeYear) {
        long days() {
            return start == null ? 0 : ChronoUnit.DAYS.between(start, end) + 1;
        }
    }

    /** A value of our rows with where it comes from. */
    private record Value(BigDecimal amount, String origin) {
    }

    private record Period(String label, LocalDate start, LocalDate end, int quarter) {
    }

    /** One share split between two filings: values filed before {@code until} still count the old number of shares. */
    private record Split(LocalDate until, BigDecimal factor) {
    }

    // Tags in the order they are preferred; the first one that states a period wins for that period.
    private static final List<String> REVENUE = List.of("RevenuesNetOfInterestExpense", "Revenues", "RevenueFromContractWithCustomerExcludingAssessedTax",
            "SalesRevenueNet", "RegulatedAndUnregulatedOperatingRevenue", "RevenueFromContractWithCustomerIncludingAssessedTax", "SalesRevenueGoodsNet",
            "SalesRevenueServicesNet", "RealEstateRevenueNet", "HealthCareOrganizationRevenue", "ElectricUtilityRevenue", "OilAndGasRevenue",
            "ifrs:Revenue", "ifrs:RevenueFromContractsWithCustomers", "ifrs:RevenueFromSaleOfGoods");
    private static final List<String> COST_OF_REVENUE = List.of("CostOfRevenue", "CostOfGoodsAndServicesSold", "CostOfGoodsSold", "ifrs:CostOfSales");
    private static final List<String> GROSS_PROFIT = List.of("GrossProfit", "ifrs:GrossProfit");
    private static final List<String> OPERATING_INCOME = List.of("OperatingIncomeLoss", "ifrs:ProfitLossFromOperatingActivities");
    private static final List<String> NET_INCOME = List.of("NetIncomeLoss", "NetIncomeLossAvailableToCommonStockholdersBasic", "ProfitLoss",
            "ifrs:ProfitLossAttributableToOwnersOfParent", "ifrs:ProfitLoss");
    private static final List<String> EPS = List.of("EarningsPerShareDiluted", "EarningsPerShareBasicAndDiluted", "EarningsPerShareBasic",
            "IncomeLossFromContinuingOperationsPerDilutedShare", "ifrs:DilutedEarningsLossPerShare", "ifrs:BasicEarningsLossPerShare",
            "ifrs:DilutedEarningsLossPerShareFromContinuingOperations");
    private static final List<String> DIVIDEND = List.of("CommonStockDividendsPerShareDeclared", "CommonStockDividendsPerShareCashPaid",
            "ifrs:DividendsRecognisedAsDistributionsToOwnersPerShare", "ifrs:DividendsPaidOrdinarySharesPerShare");
    private static final List<String> OPERATING_CASH = List.of("NetCashProvidedByUsedInOperatingActivities",
            "NetCashProvidedByUsedInOperatingActivitiesContinuingOperations", "ifrs:CashFlowsFromUsedInOperatingActivities");
    private static final List<String> INVESTMENTS = List.of("PaymentsToAcquirePropertyPlantAndEquipment", "PaymentsToAcquireProductiveAssets",
            "PaymentsToAcquireOtherPropertyPlantAndEquipment", "ifrs:PurchaseOfPropertyPlantAndEquipmentClassifiedAsInvestingActivities",
            "ifrs:PurchaseOfPropertyPlantAndEquipmentIntangibleAssetsOtherThanGoodwillInvestmentPropertyAndOtherNoncurrentAssets");
    private static final List<String> BUYBACKS = List.of("PaymentsForRepurchaseOfCommonStock", "ifrs:PaymentsToAcquireOrRedeemEntitysShares");
    private static final List<String> RESEARCH = List.of("ResearchAndDevelopmentExpense", "ResearchAndDevelopmentExpenseExcludingAcquiredInProcessCost",
            "ifrs:ResearchAndDevelopmentExpense");
    private static final List<String> EQUITY = List.of("StockholdersEquity", "StockholdersEquityIncludingPortionAttributableToNoncontrollingInterest",
            "ifrs:EquityAttributableToOwnersOfParent", "ifrs:Equity");
    private static final List<String> ASSETS = List.of("Assets", "ifrs:Assets");
    private static final List<String> LONG_DEBT = List.of("LongTermDebtNoncurrent", "LongTermDebtAndCapitalLeaseObligations",
            "ifrs:NoncurrentPortionOfNoncurrentBorrowings");
    private static final List<String> DUE_DEBT = List.of("DebtCurrent", "LongTermDebtCurrent", "LongTermDebtAndCapitalLeaseObligationsCurrent",
            "ifrs:CurrentPortionOfNoncurrentBorrowings", "ifrs:CurrentBorrowingsAndCurrentPortionOfNoncurrentBorrowings");
    private static final List<String> SHORT_DEBT = List.of("ShortTermBorrowings", "CommercialPaper");
    private static final List<String> WHOLE_DEBT = List.of("LongTermDebt", "ifrs:Borrowings");
    private static final List<String> CASH_AND_SHORT = List.of("CashCashEquivalentsAndShortTermInvestments");
    private static final List<String> CASH = List.of("CashAndCashEquivalentsAtCarryingValue", "CashCashEquivalentsRestrictedCashAndRestrictedCashEquivalents",
            "ifrs:CashAndCashEquivalents");
    private static final List<String> SHORT_INVESTMENTS = List.of("ShortTermInvestments", "MarketableSecuritiesCurrent",
            "AvailableForSaleSecuritiesDebtSecuritiesCurrent", "DebtSecuritiesCurrent", "AvailableForSaleSecuritiesCurrent");
    private static final List<String> SHARES = List.of("dei:EntityCommonStockSharesOutstanding", "CommonStockSharesOutstanding");
    private static final List<String> AVERAGE_SHARES = List.of("WeightedAverageNumberOfDilutedSharesOutstanding", "WeightedAverageNumberOfSharesOutstandingBasic",
            "ifrs:AdjustedWeightedAverageShares", "ifrs:WeightedAverageShares");
    /** A bank's revenue is net of its interest expense; its cash flow says nothing about money left over. */
    private static final String BANK = "RevenuesNetOfInterestExpense";
    /** An insurer's largest cost is not a cost of goods, so revenue less cost of goods is no gross profit there. */
    private static final List<String> INSURER = List.of("PolicyholderBenefitsAndClaimsIncurredNet", "PolicyholderBenefitsAndClaimsIncurredHealthCare",
            "BenefitsLossesAndExpenses");
    private static final Set<String> WANTED = new HashSet<>();

    static {
        for (List<String> tags : List.of(REVENUE, COST_OF_REVENUE, GROSS_PROFIT, OPERATING_INCOME, NET_INCOME, EPS, DIVIDEND, OPERATING_CASH,
                INVESTMENTS, BUYBACKS, RESEARCH, EQUITY, ASSETS, LONG_DEBT, DUE_DEBT, SHORT_DEBT, WHOLE_DEBT, CASH_AND_SHORT, CASH,
                SHORT_INVESTMENTS, SHARES, AVERAGE_SHARES, INSURER)) WANTED.addAll(tags);
    }

    /** tag, then unit, then every value ever filed. */
    private final Map<String, Map<String, List<Fact>>> facts = new HashMap<>();
    private String companyName = "";
    private String currency = "";
    private List<Split> splits = List.of();
    private boolean dividendPerQuarter;
    /** Fiscal years by their last day. */
    private final NavigableMap<LocalDate, Period> years = new TreeMap<>();
    /** Quarters by their last day. */
    private final NavigableMap<LocalDate, Period> quarters = new TreeMap<>();

    /** Reads one answer of the SEC; a second one adds what the company filed under an earlier number. */
    SecFigures add(String body) {
        try (JsonParser parser = new JsonFactory().createParser(body)) {
            if (parser.nextToken() != JsonToken.START_OBJECT) throw new IllegalStateException("Geschäftszahlen der SEC haben ein unbekanntes Format.");
            while (parser.nextToken() == JsonToken.FIELD_NAME) {
                String field = parser.currentName();
                parser.nextToken();
                if (field.equals("entityName")) {
                    if (companyName.isEmpty()) companyName = parser.getValueAsString("");
                } else if (field.equals("facts")) {
                    readTaxonomies(parser);
                } else {
                    parser.skipChildren();
                }
            }
        } catch (IOException unreadable) {
            throw new IllegalStateException("Geschäftszahlen der SEC sind nicht lesbar.");
        }
        return this;
    }

    private void readTaxonomies(JsonParser parser) throws IOException {
        while (parser.nextToken() == JsonToken.FIELD_NAME) {
            String taxonomy = parser.currentName();
            parser.nextToken();
            String prefix = switch (taxonomy) {
                case "us-gaap" -> "";
                case "ifrs-full" -> "ifrs:";
                case "dei" -> "dei:";
                default -> null;
            };
            if (prefix == null) {
                parser.skipChildren();
                continue;
            }
            while (parser.nextToken() == JsonToken.FIELD_NAME) {
                String tag = prefix + parser.currentName();
                parser.nextToken();
                if (WANTED.contains(tag)) readTag(parser, facts.computeIfAbsent(tag, key -> new LinkedHashMap<>()));
                else parser.skipChildren();
            }
        }
    }

    private static void readTag(JsonParser parser, Map<String, List<Fact>> units) throws IOException {
        while (parser.nextToken() == JsonToken.FIELD_NAME) {
            String field = parser.currentName();
            parser.nextToken();
            if (!field.equals("units")) {
                parser.skipChildren();
                continue;
            }
            while (parser.nextToken() == JsonToken.FIELD_NAME) {
                List<Fact> values = units.computeIfAbsent(parser.currentName(), key -> new ArrayList<>());
                parser.nextToken();
                while (parser.nextToken() == JsonToken.START_OBJECT) {
                    Fact fact = readFact(parser);
                    if (fact != null) values.add(fact);
                }
            }
        }
    }

    private static Fact readFact(JsonParser parser) throws IOException {
        LocalDate start = null;
        LocalDate end = null;
        LocalDate filed = null;
        BigDecimal value = null;
        String form = "";
        String filing = "";
        int fiscalYear = 0;
        boolean wholeYear = false;
        while (parser.nextToken() == JsonToken.FIELD_NAME) {
            String field = parser.currentName();
            JsonToken token = parser.nextToken();
            switch (field) {
                case "start" -> start = day(parser.getValueAsString(""));
                case "end" -> end = day(parser.getValueAsString(""));
                case "filed" -> filed = day(parser.getValueAsString(""));
                case "val" -> value = token.isNumeric() ? parser.getDecimalValue() : null;
                case "form" -> form = parser.getValueAsString("");
                case "accn" -> filing = parser.getValueAsString("");
                case "fy" -> fiscalYear = parser.getValueAsInt(0);
                case "fp" -> wholeYear = "FY".equals(parser.getValueAsString(""));
                default -> parser.skipChildren();
            }
        }
        return end == null || value == null || filed == null ? null : new Fact(start, end, value, form, filed, filing, fiscalYear, wholeYear);
    }

    private static LocalDate day(String text) {
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException unreadable) {
            return null;
        }
    }

    String companyName() {
        return companyName;
    }

    /**
     * The day the newest report with results was filed; null without any. A report of which only the cover page became
     * data does not count.
     */
    LocalDate newestReport() {
        return Stream.of(NET_INCOME, REVENUE, ASSETS).flatMap(List::stream).map(tag -> facts.getOrDefault(tag, Map.of()))
                .flatMap(units -> units.values().stream()).flatMap(List::stream).map(Fact::filed).max(Comparator.naturalOrder()).orElse(null);
    }

    /** The rows, fiscal years first, then the last quarters, each newest first, then the last twelve months; empty when nothing usable was filed. */
    List<FundamentalFigure> figures() {
        currency = currency();
        if (currency.isEmpty()) return List.of();
        splits = splits();
        findPeriods();
        if (years.isEmpty() && quarters.isEmpty()) return List.of();
        dividendPerQuarter = dividendPerQuarter();
        List<Period> columns = new ArrayList<>();
        List<Period> allYears = new ArrayList<>(years.values());
        columns.addAll(allYears.subList(Math.max(0, allYears.size() - YEARS), allYears.size()));
        columns.addAll(lastQuarters(QUARTERS, TWO_YEARS));

        List<FundamentalFigure> rows = new ArrayList<>();
        Map<Period, Value> revenue = flow(columns, REVENUE, currency);
        Map<Period, Value> gross = flow(columns, GROSS_PROFIT, currency);
        Map<Period, Value> cost = flow(columns, COST_OF_REVENUE, currency);
        boolean insurer = INSURER.stream().anyMatch(facts::containsKey);
        for (Period column : columns) {
            if (!insurer && !gross.containsKey(column) && revenue.containsKey(column) && cost.containsKey(column)) {
                gross.put(column, new Value(revenue.get(column).amount().subtract(cost.get(column).amount()),
                        "berechnet: Umsatz minus Umsatzkosten; " + revenue.get(column).origin()));
            }
        }
        Map<Period, Value> operating = flow(columns, OPERATING_INCOME, currency);
        Map<Period, Value> net = flow(columns, NET_INCOME, currency);
        Map<Period, Value> cash = flow(columns, OPERATING_CASH, currency);
        Map<Period, Value> invested = flow(columns, INVESTMENTS, currency);
        Map<Period, Value> equity = balance(columns, EQUITY);
        Map<Period, Value> assets = balance(columns, ASSETS);
        money(rows, "Umsatz", columns, revenue, true);
        money(rows, "Bruttogewinn", columns, gross, true);
        money(rows, "Operatives Ergebnis", columns, operating, true);
        money(rows, "Jahresüberschuss", columns, net, true);
        perShare(rows, "Ergebnis je Aktie", columns, flow(columns, EPS, currency + "/shares"));
        perShare(rows, "Dividende je Aktie", columns, flow(columns, DIVIDEND, currency + "/shares"));
        percent(rows, "Operative Marge", columns, operating, revenue, "Operatives Ergebnis durch Umsatz");
        percent(rows, "Nettomarge", columns, net, revenue, "Jahresüberschuss durch Umsatz");
        money(rows, "Forschung und Entwicklung", columns, flow(columns, RESEARCH, currency), true);
        money(rows, "Operativer Cashflow", columns, cash, true);
        money(rows, "Investitionen", columns, invested, true);
        if (!facts.containsKey(BANK)) {
            money(rows, "Freier Cashflow", columns, joined(columns, cash, invested, BigDecimal::subtract,
                    "berechnet: operativer Cashflow minus Investitionen; "), true);
        }
        money(rows, "Aktienrückkäufe", columns, flow(columns, BUYBACKS, currency), true);
        money(rows, "Eigenkapital", columns, equity, false);
        money(rows, "Bilanzsumme", columns, assets, false);
        percent(rows, "Eigenkapitalquote", columns, equity, assets, "Eigenkapital durch Bilanzsumme");
        money(rows, "Finanzschulden", columns, debt(columns), false);
        money(rows, "Liquide Mittel", columns, liquid(columns), false);
        shares(rows, columns);
        return newestFirst(current(rows, columns));
    }

    /** The last quarters with what a share earned and what was sold, newest first; empty for a company that reports no quarters. */
    List<QuarterResults.Reported> results(int most) {
        currency = currency();
        if (currency.isEmpty()) return List.of();
        splits = splits();
        findPeriods();
        List<Period> columns = lastQuarters(most, most * 95);
        Map<Period, Value> earnings = flow(columns, EPS, currency + "/shares");
        Map<Period, Value> revenue = flow(columns, REVENUE, currency);
        List<QuarterResults.Reported> results = new ArrayList<>();
        for (Period column : columns) {
            Value earned = earnings.get(column);
            Value sold = revenue.get(column);
            if (earned == null && sold == null) continue;
            results.add(new QuarterResults.Reported(Integer.parseInt(column.label().substring(column.label().indexOf(' ') + 1)), column.quarter(), column.end(),
                    earned == null ? null : earned.amount(), sold == null ? null : sold.amount(), currency));
        }
        Collections.reverse(results);
        return results;
    }

    /** Oldest first. */
    private List<Period> lastQuarters(int most, int days) {
        if (quarters.isEmpty()) return List.of();
        List<Period> recent = new ArrayList<>(quarters.tailMap(quarters.lastKey().minusDays(days)).values());
        return recent.subList(Math.max(0, recent.size() - most), recent.size());
    }

    /** As every information page shows it: the newest year stands next to the row's name. */
    private static List<FundamentalFigure> newestFirst(List<FundamentalFigure> rows) {
        Map<String, List<FundamentalFigure>> labels = new LinkedHashMap<>();
        for (FundamentalFigure row : rows) labels.computeIfAbsent(row.label(), label -> new ArrayList<>()).add(row);
        List<FundamentalFigure> ordered = new ArrayList<>();
        for (List<FundamentalFigure> row : labels.values()) {
            List<FundamentalFigure> years = new ArrayList<>(row.stream().filter(figure -> Character.isDigit(figure.period().charAt(0))).toList());
            List<FundamentalFigure> quarters = new ArrayList<>(row.stream().filter(figure -> figure.period().startsWith("Q")).toList());
            Collections.reverse(years);
            Collections.reverse(quarters);
            ordered.addAll(years);
            ordered.addAll(quarters);
            row.stream().filter(figure -> figure.period().equals(LAST_TWELVE_MONTHS)).forEach(ordered::add);
        }
        return ordered;
    }

    /** Rows a company stopped stating years ago are left out: read today, they would pass for its present state. */
    private static List<FundamentalFigure> current(List<FundamentalFigure> rows, List<Period> columns) {
        List<String> years = columns.stream().filter(column -> column.quarter() == 0).map(Period::label).toList();
        Set<String> recent = new HashSet<>(years.subList(Math.max(0, years.size() - 2), years.size()));
        columns.stream().filter(column -> column.quarter() > 0).map(Period::label).forEach(recent::add);
        Set<String> stated = new HashSet<>();
        for (FundamentalFigure row : rows) if (recent.contains(row.period())) stated.add(row.label());
        return rows.stream().filter(row -> stated.contains(row.label())).toList();
    }

    // ── Periods ────────────────────────────────────────────────

    /** The currency the company keeps its books in; some add a translation of the last year into dollars. */
    private String currency() {
        Map<String, Integer> count = new HashMap<>();
        for (List<String> tags : List.of(NET_INCOME, ASSETS, REVENUE)) {
            for (String tag : tags) {
                facts.getOrDefault(tag, Map.of()).forEach((unit, values) -> {
                    if (unit.matches("[A-Z]{3}")) count.merge(unit, values.size(), Integer::sum);
                });
            }
        }
        return count.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse("");
    }

    private void findPeriods() {
        List<Fact> flows = new ArrayList<>();
        for (List<String> tags : List.of(NET_INCOME, REVENUE, OPERATING_CASH)) {
            for (String tag : tags) flows.addAll(facts.getOrDefault(tag, Map.of()).getOrDefault(currency, List.of()));
        }
        Map<LocalDate, Fact> annual = new TreeMap<>();
        Map<String, LocalDate> newestIn = new HashMap<>();
        for (Fact fact : flows) {
            if (!yearly(fact)) continue;
            annual.merge(fact.end(), fact, (one, two) -> two.filed().isAfter(one.filed()) ? two : one);
            newestIn.merge(fact.filing(), fact.end(), (one, two) -> two.isAfter(one) ? two : one);
        }
        // A report names the fiscal year it is about; that is the year of its newest whole year, in the company's own counting.
        Map<LocalDate, Integer> named = new HashMap<>();
        for (Fact fact : flows) {
            if (yearly(fact) && fact.wholeYear() && fact.end().equals(newestIn.get(fact.filing()))
                    && Math.abs(fact.fiscalYear() - fact.end().getYear()) <= 1) named.putIfAbsent(fact.end(), fact.fiscalYear());
        }
        Set<Integer> used = new HashSet<>();
        boolean consistent = named.values().stream().allMatch(used::add);
        for (Map.Entry<LocalDate, Fact> entry : annual.entrySet()) {
            LocalDate end = entry.getKey();
            // Two last days a few days apart are one fiscal year, stated differently in two reports.
            if (!years.isEmpty() && ChronoUnit.DAYS.between(years.lastKey(), end) < 200) continue;
            int year = consistent ? named.getOrDefault(end, yearOf(end)) : yearOf(end);
            years.put(end, new Period(String.valueOf(year), entry.getValue().start(), end, 0));
        }
        mendYears();
        findQuarters(flows);
    }

    /** Years follow each other; where a report's own counting is missing, it is taken from the neighbour. */
    private void mendYears() {
        List<LocalDate> ends = new ArrayList<>(years.keySet());
        for (int index = ends.size() - 2; index >= 0; index--) {
            Period next = years.get(ends.get(index + 1));
            Period period = years.get(ends.get(index));
            long between = Math.round(ChronoUnit.DAYS.between(period.end(), next.end()) / 365.25);
            int expected = Integer.parseInt(next.label()) - (int) between;
            if (Integer.parseInt(period.label()) != expected) {
                years.put(period.end(), new Period(String.valueOf(expected), period.start(), period.end(), 0));
            }
        }
    }

    private static boolean yearly(Fact fact) {
        return fact.start() != null && fact.days() >= 350 && fact.days() <= 380
                && (fact.form().startsWith("10-K") || fact.form().startsWith("20-F") || fact.form().startsWith("40-F"));
    }

    private static boolean quarterly(Fact fact) {
        return fact.start() != null && fact.days() >= 75 && fact.days() <= 125;
    }

    /** A year that ends in the first days of January is the one before, as with fifty-two-week years. */
    private static int yearOf(LocalDate end) {
        return end.getMonth() == Month.JANUARY && end.getDayOfMonth() <= 10 ? end.getYear() - 1 : end.getYear();
    }

    private void findQuarters(List<Fact> flows) {
        TreeSet<LocalDate> ends = new TreeSet<>();
        // Foreign companies report quarters now and then in other forms; only regular quarterly reports make a row.
        for (Fact fact : flows) if (fact.start() != null && fact.days() <= 380 && fact.form().startsWith("10-")) ends.add(fact.end());
        if (ends.isEmpty()) return;
        LocalDate oldest = ends.last().minusDays(TWO_YEARS);
        if (flows.stream().noneMatch(fact -> fact.form().startsWith("10-Q") && fact.end().isAfter(oldest))) return;
        for (LocalDate end : ends) {
            Period year = yearAround(end);
            if (year == null) continue;
            int number = (int) Math.max(1, Math.min(4, Math.round(ChronoUnit.DAYS.between(year.start(), end) / 91.3)));
            Period known = quarters.isEmpty() ? null : quarters.lastEntry().getValue();
            if (known != null && ChronoUnit.DAYS.between(known.end(), end) < 60) continue;
            LocalDate start = known != null && ChronoUnit.DAYS.between(known.end(), end) <= 125 ? known.end().plusDays(1) : null;
            if (start == null) {
                start = flows.stream().filter(fact -> fact.end().equals(end) && quarterly(fact)).map(Fact::start).findFirst().orElse(end.minusDays(90));
            }
            quarters.put(end, new Period("Q" + number + " " + year.label(), start, end, number));
        }
    }

    /** The fiscal year a day lies in; the one running now is the last reported one continued. */
    private Period yearAround(LocalDate day) {
        Map.Entry<LocalDate, Period> at = years.ceilingEntry(day);
        if (at != null) {
            Period year = at.getValue();
            return year.start().isAfter(day) ? null : year;
        }
        if (years.isEmpty()) return null;
        Period last = years.lastEntry().getValue();
        LocalDate start = last.end().plusDays(1);
        if (ChronoUnit.DAYS.between(start, day) > 380) return null;
        return new Period(String.valueOf(Integer.parseInt(last.label()) + 1), start, last.end().plusYears(1), 0);
    }

    // ── Values ─────────────────────────────────────────────────

    /** Every value of the first tag that states the period, as last filed. */
    private Fact stated(List<String> tags, String unit, LocalDate start, LocalDate end) {
        for (String tag : tags) {
            Fact best = null;
            for (Fact fact : facts.getOrDefault(tag, Map.of()).getOrDefault(unit, List.of())) {
                boolean fits = start == null ? fact.start() == null && fact.end().equals(end)
                        : fact.start() != null && fact.end().equals(end) && Math.abs(ChronoUnit.DAYS.between(fact.start(), start)) <= 6;
                if (fits && (best == null || fact.filed().isAfter(best.filed()))) best = fact;
            }
            if (best != null) return best;
        }
        return null;
    }

    private Map<Period, Value> flow(List<Period> columns, List<String> tags, String unit) {
        boolean shares = unit.endsWith("/shares");
        Map<Period, Value> values = new LinkedHashMap<>();
        for (Period column : columns) {
            Value value = column.quarter() == 0 ? year(tags, unit, column, shares) : quarter(tags, unit, column, shares);
            if (value != null) values.put(column, value);
        }
        return values;
    }

    private Value year(List<String> tags, String unit, Period year, boolean shares) {
        Fact fact = stated(tags, unit, year.start(), year.end());
        if (fact == null || tags == DIVIDEND && (dividendPerQuarter || onlyOneQuarter(fact, year))) return null;
        return new Value(amount(fact, shares), origin(fact, "Geschäftsjahr bis " + DAY.format(year.end())) + (shares ? perOrdinaryShare(fact) : ""));
    }

    /** Some companies state the dividend of one quarter as that of the year; their own quarters then add up to more. */
    private boolean onlyOneQuarter(Fact whole, Period year) {
        Map<LocalDate, BigDecimal> parts = new HashMap<>();
        for (String tag : DIVIDEND) {
            for (Fact fact : facts.getOrDefault(tag, Map.of()).getOrDefault(currency + "/shares", List.of())) {
                if (quarterly(fact) && !fact.start().isBefore(year.start().minusDays(6)) && !fact.end().isAfter(year.end().plusDays(6))) {
                    parts.merge(fact.end(), amount(fact, true), BigDecimal::max);
                }
            }
        }
        double sum = parts.values().stream().mapToDouble(BigDecimal::doubleValue).sum();
        // One or two cents a quarter are rounded too coarsely to add up to anything.
        double largest = parts.values().stream().mapToDouble(BigDecimal::doubleValue).max().orElse(0);
        return parts.size() >= 2 && largest > 0.02 && sum > 1.5 * amount(whole, true).doubleValue();
    }

    /** As reported, else as the difference of two year-to-date values, which is how cash flows and fourth quarters are filed. */
    private Value quarter(List<String> tags, String unit, Period quarter, boolean shares) {
        String until = "Quartal bis " + DAY.format(quarter.end());
        Fact direct = stated(tags, unit, quarter.start(), quarter.end());
        if (direct != null) return new Value(amount(direct, shares), origin(direct, until));
        Period year = yearAround(quarter.end());
        if (year == null) return null;
        Fact now = stated(tags, unit, year.start(), quarter.end());
        if (now == null || tags == DIVIDEND && (dividendPerQuarter || onlyOneQuarter(now, year))) return null;
        if (quarter.quarter() == 1) return new Value(amount(now, shares), origin(now, until));
        Map.Entry<LocalDate, Period> before = quarters.lowerEntry(quarter.end());
        if (before == null || before.getValue().quarter() != quarter.quarter() - 1) return null;
        Fact earlier = stated(tags, unit, year.start(), before.getKey());
        if (earlier != null) {
            return new Value(amount(now, shares).subtract(amount(earlier, shares)), "berechnet aus zwei Zeiträumen; " + origin(now, until));
        }
        if (quarter.quarter() != 4) return null;
        // The year less its three reported quarters.
        BigDecimal rest = amount(now, shares);
        Map.Entry<LocalDate, Period> cursor = before;
        for (int count = 3; count >= 1; count--) {
            if (cursor == null || cursor.getValue().quarter() != count) return null;
            Fact part = stated(tags, unit, cursor.getValue().start(), cursor.getKey());
            if (part == null) return null;
            rest = rest.subtract(amount(part, shares));
            cursor = quarters.lowerEntry(cursor.getKey());
        }
        return new Value(rest, "berechnet: Jahr minus drei Quartale; " + origin(now, until));
    }

    /** Whether the company does so as a rule; then its years without quarters to compare with are no better. */
    private boolean dividendPerQuarter() {
        return years.values().stream().filter(year -> {
            Fact fact = stated(DIVIDEND, currency + "/shares", year.start(), year.end());
            return fact != null && onlyOneQuarter(fact, year);
        }).limit(2).count() == 2;
    }

    private Map<Period, Value> balance(List<Period> columns, List<String> tags) {
        Map<Period, Value> values = new LinkedHashMap<>();
        for (Period column : columns) {
            Fact fact = stated(tags, currency, null, column.end());
            if (fact != null) values.put(column, new Value(fact.value(), origin(fact, "Stand " + DAY.format(column.end()))));
        }
        return values;
    }

    /** Long-term debt with the part due soon; without the long-term part there is no statement. */
    private Map<Period, Value> debt(List<Period> columns) {
        Map<Period, Value> values = new LinkedHashMap<>();
        for (Period column : columns) {
            Fact longer = stated(LONG_DEBT, currency, null, column.end());
            Fact due = stated(DUE_DEBT, currency, null, column.end());
            Fact shorter = stated(SHORT_DEBT, currency, null, column.end());
            Fact whole = stated(WHOLE_DEBT, currency, null, column.end());
            String at = "Stand " + DAY.format(column.end());
            boolean dueHoldsAll = due != null && facts.getOrDefault("DebtCurrent", Map.of()).getOrDefault(currency, List.of()).contains(due);
            if (longer != null && (due != null || shorter != null)) {
                BigDecimal sum = longer.value().add(due == null ? BigDecimal.ZERO : due.value())
                        .add(shorter == null || dueHoldsAll ? BigDecimal.ZERO : shorter.value());
                values.put(column, new Value(sum, "Summe aus lang- und kurzfristigen Schulden; " + origin(longer, at)));
            } else if (whole != null) {
                BigDecimal sum = whole.value().add(shorter == null ? BigDecimal.ZERO : shorter.value());
                values.put(column, new Value(sum, origin(whole, at)));
            } else if (longer != null) {
                values.put(column, new Value(longer.value(), "nur der langfristige Teil; " + origin(longer, at)));
            }
        }
        return values;
    }

    private Map<Period, Value> liquid(List<Period> columns) {
        Map<Period, Value> values = new LinkedHashMap<>();
        for (Period column : columns) {
            String at = "Stand " + DAY.format(column.end());
            Fact both = stated(CASH_AND_SHORT, currency, null, column.end());
            Fact cash = stated(CASH, currency, null, column.end());
            Fact invested = stated(SHORT_INVESTMENTS, currency, null, column.end());
            if (both != null) values.put(column, new Value(both.value(), origin(both, at)));
            else if (cash != null && invested != null) {
                values.put(column, new Value(cash.value().add(invested.value()), "Kasse und kurzfristige Anlagen; " + origin(cash, at)));
            } else if (cash != null) values.put(column, new Value(cash.value(), "nur Kasse und Bankguthaben; " + origin(cash, at)));
        }
        return values;
    }

    private static Map<Period, Value> joined(List<Period> columns, Map<Period, Value> one, Map<Period, Value> two,
                                             BinaryOperator<BigDecimal> operation, String how) {
        Map<Period, Value> values = new LinkedHashMap<>();
        for (Period column : columns) {
            if (one.containsKey(column) && two.containsKey(column)) {
                values.put(column, new Value(operation.apply(one.get(column).amount(), two.get(column).amount()), how + one.get(column).origin()));
            }
        }
        return values;
    }

    // ── Share splits ───────────────────────────────────────────

    /**
     * A split shows when a later report restates the average number of shares of the same period by a whole factor.
     * The factor applies to everything filed before that later report.
     */
    private List<Split> splits() {
        List<Split> found = new ArrayList<>();
        for (String tag : AVERAGE_SHARES) {
            Map<String, List<Fact>> perPeriod = new HashMap<>();
            for (Fact fact : facts.getOrDefault(tag, Map.of()).getOrDefault("shares", List.of())) {
                if (fact.start() != null) perPeriod.computeIfAbsent(fact.start() + "/" + fact.end(), key -> new ArrayList<>()).add(fact);
            }
            for (List<Fact> stated : perPeriod.values()) {
                stated.sort(Comparator.comparing(Fact::filed));
                for (int index = 1; index < stated.size(); index++) {
                    BigDecimal before = stated.get(index - 1).value();
                    if (before.signum() <= 0) continue;
                    BigDecimal factor = splitFactor(stated.get(index).value().doubleValue() / before.doubleValue());
                    if (factor == null) continue;
                    LocalDate after = stated.get(index - 1).filed();
                    LocalDate until = stated.get(index).filed();
                    // The same split seen through another period: the earliest report that restates it marks it best.
                    int same = -1;
                    for (int known = 0; known < found.size(); known++) {
                        if (found.get(known).factor().compareTo(factor) == 0 && Math.abs(ChronoUnit.DAYS.between(found.get(known).until(), until)) < 400
                                && after.isBefore(found.get(known).until())) same = known;
                    }
                    if (same < 0) found.add(new Split(until, factor));
                    else if (until.isBefore(found.get(same).until())) found.set(same, new Split(until, factor));
                }
            }
            if (!found.isEmpty()) break;
        }
        return found;
    }

    /** 10 for ten new shares per old one, 0.1 the other way round; null for an ordinary correction. */
    private static BigDecimal splitFactor(double ratio) {
        double[] parts = {1.5, 2, 3, 4, 5, 6, 7, 8, 10, 12, 15, 16, 20, 25, 30, 40, 50, 100};
        for (double part : parts) {
            if (Math.abs(ratio / part - 1) < 0.015) return BigDecimal.valueOf(part);
            if (Math.abs(ratio * part - 1) < 0.015) return BigDecimal.ONE.divide(BigDecimal.valueOf(part), MathContext.DECIMAL64);
        }
        return null;
    }

    private BigDecimal splitSince(LocalDate filed) {
        BigDecimal factor = BigDecimal.ONE;
        for (Split split : splits) if (filed.isBefore(split.until())) factor = factor.multiply(split.factor());
        return factor;
    }

    private BigDecimal amount(Fact fact, boolean perShare) {
        BigDecimal factor = perShare ? splitSince(fact.filed()) : BigDecimal.ONE;
        return factor.compareTo(BigDecimal.ONE) == 0 ? fact.value() : fact.value().divide(factor, 4, RoundingMode.HALF_UP);
    }

    // ── Rows ───────────────────────────────────────────────────

    private static String origin(Fact fact, String period) {
        return "SEC EDGAR, " + fact.form() + " vom " + DAY.format(fact.filed()) + ", " + period;
    }

    /** Foreign companies count per ordinary share, while an ADR traded in the US can stand for several or for a part of one. */
    private static String perOrdinaryShare(Fact fact) {
        return fact.form().startsWith("20-F") || fact.form().startsWith("40-F") ? ", je Stammaktie, nicht je ADR" : "";
    }

    private void money(List<FundamentalFigure> rows, String label, List<Period> columns, Map<Period, Value> values, boolean sum) {
        for (Period column : columns) {
            Value value = values.get(column);
            if (value != null) rows.add(scaled(label, column.label(), value, currency, FundamentalFigure.Kind.HISTORICAL));
        }
        if (sum) lastYear(columns, values).ifPresent(value -> rows.add(scaled(label, LAST_TWELVE_MONTHS, value, currency, FundamentalFigure.Kind.CURRENT)));
    }

    private void perShare(List<FundamentalFigure> rows, String label, List<Period> columns, Map<Period, Value> values) {
        for (Period column : columns) {
            Value value = values.get(column);
            if (value != null) rows.add(plain(label, column.label(), value, currency, cents(value), FundamentalFigure.Kind.HISTORICAL));
        }
        lastYear(columns, values).ifPresent(value -> rows.add(plain(label, LAST_TWELVE_MONTHS, value, currency, cents(value), FundamentalFigure.Kind.CURRENT)));
    }

    private void percent(List<FundamentalFigure> rows, String label, List<Period> columns, Map<Period, Value> part, Map<Period, Value> whole, String how) {
        for (Period column : columns) {
            Value value = share(part.get(column), whole.get(column), how);
            if (value != null) rows.add(plain(label, column.label(), value, "%", 1, FundamentalFigure.Kind.HISTORICAL));
        }
        if (label.equals("Eigenkapitalquote")) return;
        Value recent = share(lastYear(columns, part).orElse(null), lastYear(columns, whole).orElse(null), how);
        if (recent != null) rows.add(plain(label, LAST_TWELVE_MONTHS, recent, "%", 1, FundamentalFigure.Kind.CURRENT));
    }

    private static Value share(Value part, Value whole, String how) {
        if (part == null || whole == null || whole.amount().signum() <= 0) return null;
        return new Value(part.amount().multiply(BigDecimal.valueOf(100)).divide(whole.amount(), 2, RoundingMode.HALF_UP), "berechnet: " + how);
    }

    /** The sum of the last four quarters, when all four are known and follow each other. */
    private static Optional<Value> lastYear(List<Period> columns, Map<Period, Value> values) {
        List<Period> quarters = columns.stream().filter(column -> column.quarter() > 0).toList();
        if (quarters.size() < 4) return Optional.empty();
        List<Period> last = quarters.subList(quarters.size() - 4, quarters.size());
        // Right after the annual report the last twelve months are that year, without the rounding of four quarters.
        for (Period column : columns) {
            if (column.quarter() == 0 && column.end().equals(last.get(3).end())) return Optional.ofNullable(values.get(column));
        }
        BigDecimal sum = BigDecimal.ZERO;
        for (int index = 0; index < 4; index++) {
            Value value = values.get(last.get(index));
            if (value == null || index > 0 && ChronoUnit.DAYS.between(last.get(index - 1).end(), last.get(index).end()) > 125) return Optional.empty();
            sum = sum.add(value.amount());
        }
        return Optional.of(new Value(sum, "SEC EDGAR, Summe der vier Quartale bis " + DAY.format(last.get(3).end())));
    }

    private void shares(List<FundamentalFigure> rows, List<Period> columns) {
        for (Period column : columns) {
            Fact average = stated(AVERAGE_SHARES, "shares", column.start(), column.end());
            // The cover page names the number of a day after the period; the balance names it at the period's end.
            Fact fact = shareCount(column.end(), average);
            String how = "";
            if (fact == null) {
                fact = average;
                how = "gewichteter Durchschnitt; ";
            }
            if (fact == null) continue;
            BigDecimal count = fact.value().multiply(splitSince(fact.filed()));
            rows.add(scaled("Aktien im Umlauf", column.label(), new Value(count, how + origin(fact, "Stand " + DAY.format(fact.end())) + perOrdinaryShare(fact)),
                    "Stück", FundamentalFigure.Kind.HISTORICAL));
        }
    }

    /** Cover pages are typed by hand; a number far off the average of the same period lost or gained a digit and is passed over. */
    private Fact shareCount(LocalDate end, Fact average) {
        for (String tag : SHARES) {
            Fact best = null;
            for (Fact fact : facts.getOrDefault(tag, Map.of()).getOrDefault("shares", List.of())) {
                long after = ChronoUnit.DAYS.between(end, fact.end());
                if (after < 0 || after > 80 || fact.value().signum() <= 0) continue;
                if (average != null && average.value().signum() > 0) {
                    double ratio = fact.value().multiply(splitSince(fact.filed())).doubleValue()
                            / average.value().multiply(splitSince(average.filed())).doubleValue();
                    if (ratio < 0.3 || ratio > 3.5) continue;
                }
                if (best == null || fact.end().isBefore(best.end()) || fact.end().equals(best.end()) && fact.filed().isAfter(best.filed())) best = fact;
            }
            if (best != null) return best;
        }
        return null;
    }

    /** "60,92 Mrd." with the exact value to the million behind it. */
    private static FundamentalFigure scaled(String label, String period, Value value, String unit, FundamentalFigure.Kind kind) {
        BigDecimal size = value.amount().abs();
        if (size.compareTo(BILLION) >= 0) return number(label, period, value.amount().divide(BILLION, 3, RoundingMode.HALF_UP), "Mrd.", 2, unit, kind, value.origin());
        if (size.compareTo(MILLION) >= 0) return number(label, period, value.amount().divide(MILLION, 3, RoundingMode.HALF_UP), "Mio.", 1, unit, kind, value.origin());
        return number(label, period, value.amount(), "", 0, unit, kind, value.origin());
    }

    private static FundamentalFigure plain(String label, String period, Value value, String unit, int digits, FundamentalFigure.Kind kind) {
        return number(label, period, value.amount().setScale(Math.max(digits, 4), RoundingMode.HALF_UP).stripTrailingZeros(), "", digits, unit, kind, value.origin());
    }

    /** After a large split the amounts per share of earlier years are fractions of a cent. */
    private static int cents(Value value) {
        return value.amount().signum() != 0 && value.amount().abs().doubleValue() < 0.1 ? 3 : 2;
    }

    private static FundamentalFigure number(String label, String period, BigDecimal value, String scale, int digits, String unit,
                                            FundamentalFigure.Kind kind, String origin) {
        String text = String.format(Locale.GERMANY, "%,." + digits + "f", value) + (scale.isEmpty() ? "" : " " + scale);
        return new FundamentalFigure(label, period, value, scale.isEmpty() ? unit : scale + " " + unit, kind, text, origin);
    }
}
