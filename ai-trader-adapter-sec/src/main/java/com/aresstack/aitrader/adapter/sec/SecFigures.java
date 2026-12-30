package com.aresstack.aitrader.adapter.sec;

import com.aresstack.aitrader.adapter.sec.SecFacts.Fact;
import com.aresstack.aitrader.application.company.QuarterResults;
import com.aresstack.aitrader.domain.FundamentalFigure;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.Month;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BinaryOperator;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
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
    /** Stands for the number of a quarter in the column of the last twelve months. */
    private static final int TWELVE_MONTHS = -1;
    /** Period of the sum over the last four quarters. */
    static final String LAST_TWELVE_MONTHS = "letzte 12 Monate";
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final BigDecimal BILLION = BigDecimal.valueOf(1_000_000_000L);
    private static final BigDecimal MILLION = BigDecimal.valueOf(1_000_000L);
    /** More shares than any company has that reports quarters to the SEC. */
    private static final BigDecimal MOST_SHARES = BigDecimal.valueOf(30 * 1_000_000_000L);

    /** A value of our rows with where it comes from. */
    private record Value(BigDecimal amount, String origin) {
    }

    /** A column of our rows. */
    private record Period(String label, LocalDate start, LocalDate end, int quarter) {
        boolean year() {
            return quarter == 0;
        }

        boolean twelveMonths() {
            return quarter == TWELVE_MONTHS;
        }
    }

    /**
     * Up to which day reports count when a fourth quarter is taken as the year less its first nine months. A company
     * that has parted with a business restates the one before the other, and the two must stand on the same basis.
     */
    private record Basis(LocalDate year, LocalDate before) {
    }

    // Tags in the order they are preferred; the first one that states a period wins for that period.
    /** Names under which one company states its whole revenue and another only a part of it. */
    private static final List<String> WHOLE_OR_PART = List.of("Revenues", "RegulatedAndUnregulatedOperatingRevenue", "RegulatedOperatingRevenue",
            "RevenueFromContractWithCustomerExcludingAssessedTax", "SalesRevenueNet", "RevenueFromContractWithCustomerIncludingAssessedTax",
            "SalesRevenueGoodsNet", "SalesRevenueServicesNet", "RealEstateRevenueNet", "HealthCareOrganizationRevenue", "ElectricUtilityRevenue",
            "OilAndGasRevenue", "OperatingLeaseLeaseIncome");
    /** A bank's revenue is net of its interest expense; its cash flow says nothing about money left over. */
    private static final String BANK = "RevenuesNetOfInterestExpense";
    private static final List<String> REVENUE = Stream.of(List.of(BANK), WHOLE_OR_PART, List.of("ifrs:Revenue", "ifrs:RevenueFromContractsWithCustomers",
            "ifrs:RevenueFromSaleOfGoods")).flatMap(List::stream).toList();
    private static final String BEFORE_TAXES = "IncomeLossFromContinuingOperationsBeforeIncomeTaxesExtraordinaryItemsNoncontrollingInterest";
    /** What adds up to the whole revenue in one income statement or another; a minus stands before what is taken off again. */
    private static final List<List<String>> REVENUE_SUMS = Stream.of("CostsAndExpenses OperatingIncomeLoss", "OperatingExpenses OperatingIncomeLoss",
            "CostOfRevenue OperatingExpenses OperatingIncomeLoss", "CostOfRevenue GrossProfit", "CostOfGoodsAndServicesSold GrossProfit",
            "CostsAndExpenses " + BEFORE_TAXES, "BenefitsLossesAndExpenses " + BEFORE_TAXES, "OperatingExpenses " + BEFORE_TAXES + " -NonoperatingIncomeExpense",
            "CostOfRevenue SellingGeneralAndAdministrativeExpense OperatingIncomeLoss",
            "CostOfGoodsAndServicesSold SellingGeneralAndAdministrativeExpense DepreciationDepletionAndAmortization AssetRetirementObligationAccretionExpense "
                    + "OperatingIncomeLoss")
            .map(sum -> List.of(sum.split(" "))).toList();
    /** What a bank earns when it states no sum of both. */
    private static final List<String> NET_INTEREST = List.of("InterestIncomeExpenseNet");
    private static final List<String> OTHER_INCOME = List.of("NoninterestIncome");
    private static final List<String> COST_OF_REVENUE = List.of("CostOfRevenue", "CostOfGoodsAndServicesSold", "CostOfGoodsSold", "ifrs:CostOfSales");
    private static final List<String> OPERATING_COSTS = List.of("OperatingExpenses");
    private static final List<String> GROSS_PROFIT = List.of("GrossProfit", "ifrs:GrossProfit");
    private static final List<String> OPERATING_INCOME = List.of("OperatingIncomeLoss", "ifrs:ProfitLossFromOperatingActivities");
    private static final List<String> NET_INCOME = List.of("NetIncomeLoss", "NetIncomeLossAvailableToCommonStockholdersBasic", "ProfitLoss",
            "ifrs:ProfitLossAttributableToOwnersOfParent", "ifrs:ProfitLoss");
    /** With what belongs to partners in parts of the company. */
    private static final List<String> WHOLE_PROFIT = List.of("ProfitLoss");
    private static final List<String> OWN_PROFIT = List.of("NetIncomeLoss");
    private static final List<String> EPS = List.of("EarningsPerShareDiluted", "EarningsPerShareBasicAndDiluted", "EarningsPerShareBasic",
            "IncomeLossFromContinuingOperationsPerDilutedShare", "ifrs:DilutedEarningsLossPerShare", "ifrs:BasicEarningsLossPerShare",
            "ifrs:DilutedEarningsLossPerShareFromContinuingOperations");
    private static final List<String> DIVIDEND = List.of("CommonStockDividendsPerShareDeclared", "CommonStockDividendsPerShareCashPaid",
            "ifrs:DividendsRecognisedAsDistributionsToOwnersPerShare", "ifrs:DividendsPaidOrdinarySharesPerShare");
    /** What all ordinary shares together were paid. */
    private static final List<String> DIVIDENDS_IN_ALL = List.of("DividendsCommonStockCash", "DividendsCommonStock", "PaymentsOfDividendsCommonStock",
            "ifrs:DividendsPaidToEquityHoldersOfParentClassifiedAsFinancingActivities", "ifrs:DividendsRecognisedAsDistributionsToOwnersOfParent",
            "ifrs:DividendsPaidOrdinaryShares");
    /** The same with what holders of preferred shares were paid. */
    private static final List<String> DIVIDENDS_OF_ALL = List.of("PaymentsOfDividends", "PaymentsOfOrdinaryDividends");
    private static final List<String> PREFERRED_DIVIDENDS = List.of("PreferredStockDividendsIncomeStatementImpact", "DividendsPreferredStockCash",
            "DividendsPreferredStock", "DividendsPreferredStockStock", "PaymentsOfDividendsPreferredStockAndPreferenceStock");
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
    /** The shares there are, without those that options may add. */
    private static final List<String> PAID_SHARES = List.of("WeightedAverageNumberOfSharesOutstandingBasic", "ifrs:WeightedAverageShares",
            "WeightedAverageNumberOfDilutedSharesOutstanding");
    /** An insurer's largest cost is not a cost of goods, so revenue less cost of goods is no gross profit there. */
    private static final List<String> INSURER = List.of("PolicyholderBenefitsAndClaimsIncurredNet", "PolicyholderBenefitsAndClaimsIncurredHealthCare",
            "BenefitsLossesAndExpenses");
    private static final Set<String> WANTED = new HashSet<>();

    static {
        for (List<String> tags : List.of(REVENUE, NET_INTEREST, OTHER_INCOME, OPERATING_COSTS, COST_OF_REVENUE, GROSS_PROFIT, OPERATING_INCOME, NET_INCOME, EPS, DIVIDEND,
                DIVIDENDS_IN_ALL, DIVIDENDS_OF_ALL, PREFERRED_DIVIDENDS, OPERATING_CASH, INVESTMENTS, BUYBACKS, RESEARCH, EQUITY, ASSETS, LONG_DEBT, DUE_DEBT, SHORT_DEBT, WHOLE_DEBT, CASH_AND_SHORT, CASH,
                SHORT_INVESTMENTS, SHARES, AVERAGE_SHARES, INSURER)) WANTED.addAll(tags);
        REVENUE_SUMS.forEach(sum -> sum.forEach(part -> WANTED.add(part.replace("-", ""))));
    }

    private static final Basis LATEST = new Basis(LocalDate.MAX, LocalDate.MAX);

    private final SecFacts facts = new SecFacts(WANTED);
    private final ShareSplits splits = new ShareSplits();
    private final Map<Period, Basis> bases = new HashMap<>();
    private String currency = "";
    private boolean dividendPerQuarter;
    /** Fiscal years by their last day. */
    private final NavigableMap<LocalDate, Period> years = new TreeMap<>();
    /** Quarters by their last day. */
    private final NavigableMap<LocalDate, Period> quarters = new TreeMap<>();

    /** Reads one answer of the SEC; a second one adds what the company filed under an earlier number. */
    SecFigures add(String body) {
        return add(body, filing -> true);
    }

    /** As {@link #add(String)}, but only what stands in these reports. */
    SecFigures add(String body, Predicate<String> filings) {
        facts.add(body, filings);
        return this;
    }

    String companyName() {
        return facts.companyName();
    }

    /**
     * The day the newest report with results was filed; null without any. A report of which only the cover page became
     * data does not count.
     */
    LocalDate newestReport() {
        return stated().map(Fact::filed).max(Comparator.naturalOrder()).orElse(null);
    }

    /** The reports read so far, by their accession numbers. */
    Set<String> reports() {
        return stated().map(Fact::filing).collect(Collectors.toSet());
    }

    private Stream<Fact> stated() {
        return Stream.of(NET_INCOME, REVENUE, ASSETS).flatMap(facts::units).flatMap(unit -> unit.getValue().stream());
    }

    /** The rows, fiscal years first, then the last quarters, each newest first, then the last twelve months; empty when nothing usable was filed. */
    List<FundamentalFigure> figures() {
        if (!prepare()) return List.of();
        dividendPerQuarter = dividendPerQuarter();
        List<Period> allYears = new ArrayList<>(years.values());
        List<Period> dated = new ArrayList<>(allYears.subList(Math.max(0, allYears.size() - YEARS), allYears.size()));
        dated.addAll(lastQuarters(QUARTERS, TWO_YEARS));
        List<Period> columns = new ArrayList<>(dated);
        twelveMonths().ifPresent(columns::add);

        List<FundamentalFigure> rows = new ArrayList<>();
        Map<Period, Value> revenue = revenue(columns);
        Map<Period, Value> gross = flow(columns, GROSS_PROFIT, currency);
        Map<Period, Value> cost = flow(columns, COST_OF_REVENUE, currency);
        if (INSURER.stream().noneMatch(facts::has)) {
            joined(columns, revenue, cost, BigDecimal::subtract, "berechnet: Umsatz minus Umsatzkosten; ").forEach(gross::putIfAbsent);
        }
        Map<Period, Value> operating = flow(columns, OPERATING_INCOME, currency);
        Map<Period, Value> net = flow(columns, NET_INCOME, currency);
        Map<Period, Value> cash = flow(columns, OPERATING_CASH, currency);
        Map<Period, Value> invested = flow(columns, INVESTMENTS, currency);
        Map<Period, Value> equity = balance(dated, EQUITY);
        Map<Period, Value> assets = balance(dated, ASSETS);
        money(rows, "Umsatz", columns, revenue);
        money(rows, "Bruttogewinn", columns, gross);
        money(rows, "Operatives Ergebnis", columns, operating);
        money(rows, "Jahresüberschuss", columns, net);
        perShare(rows, "Ergebnis je Aktie", columns, flow(columns, EPS, currency + "/shares"));
        perShare(rows, "Dividende je Aktie", columns, dividends(columns));
        // By quarter some name what they paid and some what they decided to pay.
        money(rows, "Ausschüttungssumme", dated, dividendsInAll(dated.stream().filter(Period::year).toList()));
        percent(rows, "Operative Marge", columns, operating, revenue, "Operatives Ergebnis durch Umsatz");
        percent(rows, "Nettomarge", columns, net, revenue, "Jahresüberschuss durch Umsatz");
        money(rows, "Forschung und Entwicklung", columns, flow(columns, RESEARCH, currency));
        money(rows, "Operativer Cashflow", columns, cash);
        money(rows, "Investitionen", columns, invested);
        if (!facts.has(BANK)) {
            money(rows, "Freier Cashflow", columns, joined(columns, cash, invested, BigDecimal::subtract,
                    "berechnet: operativer Cashflow minus Investitionen; "));
        }
        money(rows, "Aktienrückkäufe", columns, flow(columns, BUYBACKS, currency));
        money(rows, "Eigenkapital", dated, equity);
        money(rows, "Bilanzsumme", dated, assets);
        percent(rows, "Eigenkapitalquote", dated, equity, assets, "Eigenkapital durch Bilanzsumme");
        money(rows, "Finanzschulden", dated, debt(dated));
        money(rows, "Liquide Mittel", dated, liquid(dated));
        shares(rows, dated);
        return newestFirst(current(rows, columns));
    }

    /**
     * Whether the figures of a report's period are known, from this report or from a later one. Profit alone may stand in
     * a later statement of equity, total assets alone in any later balance.
     */
    boolean covers(LocalDate end, boolean wholeYear) {
        // The last day of a fiscal period, which the SEC's lists sometimes give as the end of the month.
        List<Period> period = List.copyOf((wholeYear ? years : quarters).subMap(end.minusDays(10), true, end.plusDays(10), true).values());
        return !flow(period, NET_INCOME, currency).isEmpty() && !balance(period, ASSETS).isEmpty();
    }

    /** The last quarters with what a share earned and what was sold, newest first; empty for a company that reports no quarters. */
    List<QuarterResults.Reported> results(int most) {
        if (!prepare()) return List.of();
        List<Period> columns = lastQuarters(most, most * 95);
        Map<Period, Value> earnings = flow(columns, EPS, currency + "/shares");
        Map<Period, Value> revenue = revenue(columns);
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

    /** False when the company filed nothing that could be shown. */
    private boolean prepare() {
        currency = currency();
        if (currency.isEmpty()) return false;
        mendPerShare();
        for (String tag : AVERAGE_SHARES) if (splits.read(facts.of(tag, "shares"))) break;
        dropYearlyDividends();
        findPeriods();
        mendLastQuarters();
        return !years.isEmpty() || !quarters.isEmpty();
    }

    /** Empty for a company that reports no quarters. */
    private Optional<Period> twelveMonths() {
        if (quarters.isEmpty()) return Optional.empty();
        LocalDate end = quarters.lastKey();
        return Optional.of(new Period(LAST_TWELVE_MONTHS, end.minusYears(1).plusDays(1), end, TWELVE_MONTHS));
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
        List<String> years = columns.stream().filter(Period::year).map(Period::label).toList();
        Set<String> recent = new HashSet<>(years.subList(Math.max(0, years.size() - 2), years.size()));
        columns.stream().filter(column -> !column.year()).map(Period::label).forEach(recent::add);
        Set<String> stated = new HashSet<>();
        for (FundamentalFigure row : rows) if (recent.contains(row.period())) stated.add(row.label());
        return rows.stream().filter(row -> stated.contains(row.label())).toList();
    }

    // ── Periods ────────────────────────────────────────────────

    /**
     * The currency of the company's newest reports. Some add a translation of the last year into dollars, and some
     * have changed their currency since.
     */
    private String currency() {
        LocalDate newest = newestReport();
        if (newest == null) return "";
        Map<String, List<Fact>> recent = new TreeMap<>();
        Stream.of(NET_INCOME, ASSETS, REVENUE).flatMap(facts::units).filter(unit -> unit.getKey().matches("[A-Z]{3}")).forEach(unit ->
                recent.computeIfAbsent(unit.getKey(), any -> new ArrayList<>()).addAll(unit.getValue().stream().filter(fact -> fact.filed().isAfter(newest.minusYears(1))).toList()));
        return recent.entrySet().stream().filter(unit -> !unit.getValue().isEmpty()).max(Comparator.comparing((Map.Entry<String, List<Fact>> unit) -> unit.getValue().size())
                .thenComparing(unit -> unit.getValue().stream().map(Fact::filed).max(Comparator.naturalOrder()).orElseThrow())).map(Map.Entry::getKey).orElse("");
    }

    /** Some reports state a profit per share a thousand or a million times too large; profit and number of shares of the same report tell. */
    private void mendPerShare() {
        for (String tag : EPS) {
            facts.change(tag, currency + "/shares", fact -> {
                Fact profit = inReport(NET_INCOME, currency, fact);
                Fact average = inReport(AVERAGE_SHARES, "shares", fact);
                if (fact.value().abs().compareTo(BigDecimal.TEN) < 0 || profit == null || average == null || average.value().signum() <= 0) return fact;
                int thousands = SecFacts.thousands(profit.value().doubleValue() / average.value().doubleValue() / fact.value().doubleValue());
                return thousands < 0 && average.value().compareTo(MOST_SHARES) < 0 ? fact.thousandfold(thousands) : fact;
            });
        }
    }

    /** Some reports name the dividend of a whole year as that of one quarter too; it is several times what the quarters around it bring. */
    private void dropYearlyDividends() {
        String unit = currency + "/shares";
        List<Fact> all = DIVIDEND.stream().flatMap(tag -> facts.of(tag, unit).stream()).filter(fact -> fact.start() != null && fact.value().signum() > 0).toList();
        Set<Fact> wrong = all.stream().filter(SecFigures::quarterly).filter(fact -> {
            double amount = amount(fact, unit).doubleValue();
            double[] around = all.stream().filter(other -> quarterly(other) && !other.end().equals(fact.end())
                    && Math.abs(ChronoUnit.DAYS.between(other.end(), fact.end())) < 400).mapToDouble(other -> amount(other, unit).doubleValue()).sorted().toArray();
            if (around.length == 0 || amount < 3 * around[around.length / 2]) return false;
            return all.stream().anyMatch(other -> {
                double stated = amount(other, unit).doubleValue();
                boolean same = !quarterly(other) && !other.start().isAfter(fact.start()) && !other.end().isBefore(fact.end()) && Math.abs(stated / amount - 1) < 0.02;
                return same || other.covers(fact.start(), fact.end()) && stated < amount / 3;
            });
        }).collect(Collectors.toSet());
        DIVIDEND.forEach(tag -> facts.drop(tag, unit, wrong::contains));
    }

    private Fact inReport(List<String> tags, String unit, Fact like) {
        return tags.stream().flatMap(tag -> facts.of(tag, unit).stream()).filter(fact -> fact.filing().equals(like.filing())
                && like.start() != null && fact.covers(like.start(), like.end())).findFirst().orElse(null);
    }

    /** A few annual reports name the sales and costs of the whole year as those of its last quarter; they are more than those of the nine months before. */
    private void mendLastQuarters() {
        for (Period last : quarters.values()) {
            Period year = years.get(last.end());
            Map.Entry<LocalDate, Period> third = quarters.lowerEntry(last.end());
            if (last.quarter() != 4 || year == null || third == null) continue;
            for (String tag : Stream.of(REVENUE, COST_OF_REVENUE, GROSS_PROFIT, RESEARCH).flatMap(List::stream).toList()) {
                Fact named = facts.stated(List.of(tag), currency, last.start(), last.end());
                Fact before = facts.stated(List.of(tag), currency, year.start(), third.getKey());
                if (named == null || before == null || named.quarterlyReport() || before.value().signum() <= 0 || named.value().compareTo(before.value()) <= 0
                        || facts.stated(List.of(tag), currency, year.start(), year.end()) != null) continue;
                facts.change(tag, currency, fact -> fact.covers(last.start(), last.end()) ? fact.since(year.start()) : fact);
            }
        }
    }

    private void findPeriods() {
        List<Fact> flows = new ArrayList<>();
        for (List<String> tags : List.of(NET_INCOME, REVENUE, OPERATING_CASH)) {
            for (String tag : tags) flows.addAll(facts.of(tag, currency));
        }
        Map<LocalDate, Fact> annual = new TreeMap<>();
        Map<String, LocalDate> newestIn = new HashMap<>();
        for (Fact fact : flows) {
            if (!yearly(fact)) continue;
            annual.merge(fact.end(), fact, (one, two) -> two.filed().isAfter(one.filed()) ? two : one);
            newestIn.merge(fact.filing(), fact.end(), (one, two) -> two.isAfter(one) ? two : one);
        }
        // A report names the fiscal year it is about; that is its newest whole year, in the company's own counting.
        Map<LocalDate, Integer> named = new HashMap<>();
        for (Fact fact : flows) {
            // After a takeover its first year is in two parts, and the newest whole year in the report is the one before.
            if (yearly(fact) && fact.wholeYear() && fact.end().equals(newestIn.get(fact.filing())) && fact.filed().isBefore(fact.end().plusDays(330))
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
        if (years.isEmpty()) findYearBefore(flows);
        findQuarters(flows);
    }

    /** A new company has filed no annual report yet. Its quarterly reports tell when its year began, and so when the one before ended. */
    private void findYearBefore(List<Fact> flows) {
        flows.stream().filter(fact -> fact.start() != null && fact.quarterlyReport() && fact.days() <= 290)
                .max(Comparator.comparing(Fact::end).thenComparing(Fact::days)).ifPresent(running -> {
                    LocalDate end = running.start().minusDays(1);
                    years.put(end, new Period(String.valueOf(yearOf(end)), running.start().minusYears(1), end, 0));
                });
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
        return fact.days() >= 350 && fact.days() <= 380
                && (fact.form().startsWith("10-K") || fact.form().startsWith("20-F") || fact.form().startsWith("40-F"));
    }

    private static boolean quarterly(Fact fact) {
        return fact.days() >= 75 && fact.days() <= 125;
    }

    /** A year that ends in the first days of January is the one before, as with fifty-two-week years. */
    private static int yearOf(LocalDate end) {
        return end.getMonth() == Month.JANUARY && end.getDayOfMonth() <= 10 ? end.getYear() - 1 : end.getYear();
    }

    private void findQuarters(List<Fact> flows) {
        if (years.isEmpty()) return;
        // Few companies from abroad report every quarter as data; the reports of the others about a half-year now and then make no row.
        boolean abroad = flows.stream().anyMatch(fact -> quarterly(fact) && fact.form().startsWith("6-K") && fact.end().isAfter(years.lastKey().minusDays(100)));
        TreeSet<LocalDate> ends = new TreeSet<>();
        for (Fact fact : flows) if (fact.start() != null && fact.days() <= 380 && (abroad || fact.form().startsWith("10-"))) ends.add(fact.end());
        if (ends.isEmpty()) return;
        LocalDate oldest = ends.last().minusDays(TWO_YEARS);
        if (!abroad && flows.stream().noneMatch(fact -> fact.quarterlyReport() && fact.end().isAfter(oldest))) return;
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
        int since = 1;
        while (ChronoUnit.DAYS.between(last.end().plusYears(since), day) > 15) since++;
        return new Period(String.valueOf(Integer.parseInt(last.label()) + since), last.end().plusYears(since - 1).plusDays(1), last.end().plusYears(since), 0);
    }

    // ── Values ─────────────────────────────────────────────────

    private Map<Period, Value> flow(List<Period> columns, List<String> tags, String unit) {
        return flow(columns, column -> tags, unit);
    }

    private Map<Period, Value> flow(List<Period> columns, Function<Period, List<String>> tagsOf, String unit) {
        Map<Period, Value> values = new LinkedHashMap<>();
        for (Period column : columns) {
            List<String> tags = tagsOf.apply(column);
            Value value = column.twelveMonths() ? lastYear(columns, values, tags, unit) : column.year() ? year(tags, unit, column) : quarter(tags, unit, column);
            if (value != null) values.put(column, value);
        }
        return values;
    }

    private Value year(List<String> tags, String unit, Period year) {
        Fact fact = facts.stated(tags, unit, year.start(), year.end());
        if (fact == null || dividend(tags) && (dividendPerQuarter || onlyOneQuarter(fact, year) || fact.quarterlyReport() && Math.abs(timesPaid(fact, year) - 1) > 0.25)) return null;
        return new Value(amount(fact, unit), origin(fact, "Geschäftsjahr bis " + DAY.format(year.end())) + (perShare(unit) ? perOrdinaryShare(fact) : ""));
    }

    // ── Dividends ──────────────────────────────────────────────

    /** As stated per share, else estimated from what all shares were paid, else the sum of the quarters. */
    private Map<Period, Value> dividends(List<Period> columns) {
        Map<Period, Value> stated = flow(columns, DIVIDEND, currency + "/shares");
        // Declared in one quarter and paid in the next: both together would count a dividend twice.
        boolean byQuarter = stated.keySet().stream().anyMatch(column -> column.quarter() > 0);
        Map<Period, Value> dividends = new LinkedHashMap<>(stated);
        estimatedDividends(columns).forEach((column, value) -> {
            if (!byQuarter || column.quarter() <= 0) dividends.putIfAbsent(column, value);
        });
        quarterDividends(columns.stream().filter(column -> column.quarter() > 0).toList()).forEach(dividends::putIfAbsent);
        for (Period column : columns) {
            if (column.quarter() > 0 || dividends.containsKey(column)) continue;
            List<Period> four = List.copyOf(quarters.subMap(column.start(), false, column.end(), true).values());
            Map<Period, Value> parts = quarterDividends(four);
            if (four.size() == 4 && parts.size() == 4) {
                dividends.put(column, new Value(parts.values().stream().map(Value::amount).reduce(BigDecimal.ZERO, BigDecimal::add),
                        "SEC EDGAR, Summe der vier Quartale bis " + DAY.format(column.end())));
            }
        }
        Period now = columns.getLast();
        if (!dividends.containsKey(now) && namesNone(now)) dividends.put(now, none(now));
        return dividends;
    }

    /**
     * What a share was paid in each of these quarters, as far as the reports tell: the amount of the quarter, or those of
     * the days of payment. A quarter of which they name no dividend had none if the one before it had none either.
     */
    private Map<Period, Value> quarterDividends(List<Period> columns) {
        Map<Period, Value> dividends = flow(columns, DIVIDEND, currency + "/shares");
        for (Period quarter : columns) {
            if (dividends.containsKey(quarter)) continue;
            Value paid = paidOnDays(quarter);
            Map.Entry<LocalDate, Period> before = quarters.lowerEntry(quarter.end());
            boolean none = namesNone(quarter) && (paidNobody(quarter) || before != null && paidNobody(before.getValue()) && !flow(List.of(quarter), NET_INCOME, currency).isEmpty());
            if (paid != null || none) dividends.put(quarter, paid != null ? paid : none(quarter));
        }
        return dividends;
    }

    private boolean paidNobody(Period quarter) {
        Value paid = dividendsInAll(List.of(quarter)).get(quarter);
        return paid != null && paid.amount().signum() == 0;
    }

    private static Value none(Period time) {
        return new Value(BigDecimal.ZERO, "SEC EDGAR, keine Dividende in den Berichten bis " + DAY.format(time.end()));
    }

    /** Some companies name every payment by its day instead of the quarter it belongs to. */
    private Value paidOnDays(Period quarter) {
        String unit = currency + "/shares";
        for (String tag : DIVIDEND) {
            Map<LocalDate, Fact> days = new TreeMap<>();
            for (Fact fact : facts.of(tag, unit)) {
                if (fact.start() == null && !fact.end().isBefore(quarter.start()) && !fact.end().isAfter(quarter.end())) {
                    days.merge(fact.end(), fact, (one, two) -> two.filed().isAfter(one.filed()) ? two : one);
                }
            }
            if (!days.isEmpty()) {
                return new Value(days.values().stream().map(fact -> amount(fact, unit)).reduce(BigDecimal.ZERO, BigDecimal::add),
                        origin(((TreeMap<LocalDate, Fact>) days).lastEntry().getValue(), "Quartal bis " + DAY.format(quarter.end())));
            }
        }
        return null;
    }

    /**
     * Where a company only states what it paid in all, that divided by its shares. It differs from the dividend by a few
     * percent, since the number of shares changes within the period. Where this is always more than the company itself
     * states, or always less, partners in parts of it were paid too, and there is no estimate.
     */
    private Map<Period, Value> estimatedDividends(List<Period> columns) {
        Map<Period, Value> stated = flow(List.copyOf(years.values()), DIVIDEND, currency + "/shares");
        Map<Period, Double> each = paidEach(dividendsInAll(List.copyOf(stated.keySet())));
        double[] times = each.keySet().stream().filter(year -> stated.get(year).amount().signum() > 0)
                .mapToDouble(year -> each.get(year) / stated.get(year).amount().doubleValue()).toArray();
        boolean useless = 2 * Arrays.stream(times).filter(more -> more > 1.25).count() > times.length || 2 * Arrays.stream(times).filter(less -> less < 0.8).count() > times.length;
        // What was paid in years that brought a share nothing went to holders of options. And nobody pays less than a cent.
        double others = each.keySet().stream().filter(year -> stated.get(year).amount().signum() == 0).mapToDouble(each::get).max().orElse(0);
        double least = stated.values().stream().mapToDouble(value -> value.amount().doubleValue()).filter(amount -> amount > 0).min().orElse(Double.MAX_VALUE);
        double nothing = Math.max(others < least / 5 ? others : 0, 0.0095);
        // Before its first report a new company paid the one it came from.
        boolean separated = years.isEmpty() || stated().allMatch(fact -> fact.form().startsWith("10-") && fact.filed().isAfter(years.lastKey()));
        Map<Period, Value> inAll = dividendsInAll(columns), estimates = new LinkedHashMap<>();
        paidEach(inAll).forEach((column, amount) -> {
            BigDecimal dividend = amount <= nothing ? BigDecimal.ZERO : BigDecimal.valueOf(amount).setScale(2, RoundingMode.HALF_UP);
            if (dividend.signum() > 0 && (useless || separated && column.year())) return;
            estimates.put(column, new Value(dividend, "geschätzt: alle Dividenden durch die Zahl der Aktien; " + inAll.get(column).origin()));
        });
        return estimates;
    }

    private Map<Period, Double> paidEach(Map<Period, Value> inAll) {
        Map<Period, Double> each = new LinkedHashMap<>();
        inAll.forEach((column, paid) -> {
            BigDecimal count = averageShares(column);
            if (count != null) each.put(column, paid.amount().doubleValue() / count.doubleValue());
        });
        return each;
    }

    /** Who pays nothing rarely says so: the reports of that time name no dividend, neither per share nor in all. */
    private boolean namesNone(Period time) {
        Stream<Fact> perShare = DIVIDEND.stream().flatMap(tag -> facts.of(tag, currency + "/shares").stream());
        Stream<Fact> inAll = Stream.of(DIVIDENDS_IN_ALL, DIVIDENDS_OF_ALL).flatMap(List::stream).flatMap(tag -> facts.of(tag, currency).stream());
        return Stream.concat(perShare, inAll).noneMatch(fact -> fact.value().signum() > 0 && fact.end().isAfter(time.start())
                && !(fact.start() == null ? fact.end() : fact.start()).isAfter(time.end()));
    }

    /** Where a report states the average by classes only, the profit and the profit per share tell, or the number at the end; null when nothing does. */
    private BigDecimal averageShares(Period column) {
        if (column.twelveMonths()) {
            LocalDate last = quarters.lastKey();
            return Stream.of(years.get(last), quarters.get(last), quarters.lowerEntry(last) == null ? null : quarters.lowerEntry(last).getValue())
                    .filter(Objects::nonNull).map(this::averageShares).filter(Objects::nonNull).findFirst().orElse(null);
        }
        Fact average = inShares(facts.stated(PAID_SHARES, "shares", column.start(), column.end()), column);
        if (average != null && average.value().signum() > 0) return average.value().multiply(splits.since(average.filed()));
        Fact profit = facts.stated(NET_INCOME, currency, column.start(), column.end());
        Fact each = facts.stated(EPS, currency + "/shares", column.start(), column.end());
        // Less than half a dollar is rounded too coarsely to divide by.
        if (profit != null && each != null && profit.value().signum() * each.value().signum() > 0 && each.value().abs().doubleValue() >= 0.5) {
            return profit.value().divide(each.value(), 0, RoundingMode.HALF_UP).multiply(splits.since(each.filed()));
        }
        Fact count = shareCount(column.end(), null);
        return count == null ? null : count.value().multiply(splits.since(count.filed()));
    }

    private Map<Period, Value> dividendsInAll(List<Period> columns) {
        Map<Period, Value> ordinary = flow(columns, DIVIDENDS_IN_ALL, currency);
        Map<Period, Value> preferred = flow(columns, PREFERRED_DIVIDENDS, currency);
        Map<Period, Value> whole = flow(columns, WHOLE_PROFIT, currency), own = flow(columns, OWN_PROFIT, currency);
        flow(columns, DIVIDENDS_OF_ALL, currency).forEach((column, all) -> {
            // Partners with a large part of the profit are paid dividends as well.
            if (whole.containsKey(column) && own.containsKey(column) && whole.get(column).amount().subtract(own.get(column).amount()).abs().doubleValue()
                    > 0.1 * own.get(column).amount().abs().doubleValue()) return;
            Value rest = preferred.containsKey(column) ? new Value(all.amount().subtract(preferred.get(column).amount()), all.origin()) : all;
            // Some name only what holders of options were paid as the dividend of the ordinary shares.
            ordinary.merge(column, rest, (one, two) -> two.amount().doubleValue() > 3 * one.amount().doubleValue() ? two : one);
        });
        ordinary.values().removeIf(paid -> paid.amount().signum() < 0);
        return ordinary;
    }

    // ── Revenue ────────────────────────────────────────────────

    /** Without a statement of the whole there is no revenue: fees of a bank or a landlord would pass for all it takes in. */
    private Map<Period, Value> revenue(List<Period> columns) {
        List<String> names = revenueNames(columns);
        columns.stream().filter(column -> column.quarter() == 4).forEach(fourth -> bases.put(fourth, basis(fourth, names)));
        Map<Period, Value> revenue = flow(columns, column -> restated(names, column), currency);
        joined(columns, flow(columns, NET_INTEREST, currency), flow(columns, OTHER_INCOME, currency), BigDecimal::add, "Zinsüberschuss und übrige Erträge; ")
                .forEach((column, bank) -> revenue.merge(column, bank, (stated, both) -> stated.amount().compareTo(both.amount()) < 0 ? both : stated));
        if (revenue.isEmpty()) {
            revenue.putAll(joined(columns, flow(columns, OPERATING_COSTS, currency), flow(columns, OPERATING_INCOME, currency), BigDecimal::add,
                    "berechnet: Betriebskosten plus operatives Ergebnis; "));
        }
        Map<Period, Value> net = flow(columns, NET_INCOME, currency);
        List<Period> both = columns.stream().filter(column -> revenue.containsKey(column) && net.containsKey(column)).toList();
        long less = both.stream().filter(column -> revenue.get(column).amount().compareTo(net.get(column).amount()) < 0).count();
        return less * 2 > both.size() ? new LinkedHashMap<>() : revenue;
    }

    /**
     * The names of the revenue, the one under which this company states the whole first. That is "Revenues" with most.
     * Where two names state two amounts, its costs and its income tell the whole, and a far smaller amount is a part.
     */
    private List<String> revenueNames(List<Period> columns) {
        Map<String, Integer> proven = new HashMap<>();
        Map<String, Integer> parts = new HashMap<>();
        for (Period column : columns) {
            Map<String, Double> amounts = new LinkedHashMap<>();
            for (String name : WHOLE_OR_PART) {
                Fact fact = facts.stated(List.of(name), currency, column.start(), column.end());
                if (fact != null) amounts.put(name, fact.value().doubleValue());
            }
            if (amounts.values().stream().distinct().count() < 2) continue;
            double largest = Collections.max(amounts.values());
            amounts.forEach((name, amount) -> {
                if (amount < 0.4 * largest) parts.merge(name, 1, Integer::sum);
            });
            for (List<String> sum : REVENUE_SUMS) {
                Double whole = sum(sum, column);
                if (whole != null) amounts.forEach((name, amount) -> {
                    if (Math.abs(amount - whole) <= 0.003 * Math.abs(whole)) proven.merge(name, 1, Integer::sum);
                });
            }
        }
        return REVENUE.stream().sorted(Comparator.comparing((String name) -> WHOLE_OR_PART.contains(name) ? 1 : name.equals(BANK) ? 0 : 2)
                .thenComparing(name -> -proven.getOrDefault(name, 0)).thenComparing(name -> parts.getOrDefault(name, 0))).toList();
    }

    private Double sum(List<String> parts, Period column) {
        double sum = 0;
        for (String part : parts) {
            boolean less = part.startsWith("-");
            Fact fact = facts.stated(List.of(less ? part.substring(1) : part), currency, column.start(), column.end());
            if (fact == null) return null;
            sum += less ? -fact.value().doubleValue() : fact.value().doubleValue();
        }
        return sum;
    }

    /** Without the names under which only older reports state the period: a company that has sold a part of itself restates its years. */
    private List<String> restated(List<String> names, Period column) {
        Map<String, LocalDate> filed = new HashMap<>();
        for (String name : names) {
            Fact fact = facts.stated(List.of(name), currency, column.start(), column.end());
            if (fact != null) filed.put(name, fact.filed());
        }
        if (filed.size() < 2) return names;
        LocalDate newest = Collections.max(filed.values());
        return names.stream().filter(name -> !filed.getOrDefault(name, newest).isBefore(newest.minusDays(300))).toList();
    }

    /**
     * The two reports whose difference is closest to what was sold in the quarters around. Where the revenue leaves it
     * open, the nine months count as they were known when the year was last stated.
     */
    private Basis basis(Period fourth, List<String> names) {
        Period year = years.get(fourth.end());
        Map.Entry<LocalDate, Period> third = quarters.lowerEntry(fourth.end());
        if (year == null || third == null) return LATEST;
        Fact profit = facts.stated(NET_INCOME, currency, year.start(), year.end());
        Basis together = profit == null ? LATEST : new Basis(LocalDate.MAX, profit.filed());
        for (String name : names) {
            List<String> tag = List.of(name);
            double usual = quarters.values().stream().filter(other -> other != fourth && Math.abs(ChronoUnit.DAYS.between(other.end(), fourth.end())) < 290)
                    .map(other -> facts.stated(tag, currency, other.start(), other.end())).filter(Objects::nonNull)
                    .mapToDouble(fact -> fact.value().doubleValue()).average().orElse(0);
            LocalDate first = facts.of(name, currency).stream().filter(fact -> fact.covers(year.start(), year.end())).map(Fact::filed)
                    .min(Comparator.naturalOrder()).orElse(null);
            if (first == null || usual <= 0) continue;
            return Stream.of(together, LATEST, new Basis(first, first), new Basis(first, LocalDate.MAX), new Basis(LocalDate.MAX, first)).min(Comparator.comparing(basis -> {
                Fact whole = facts.stated(tag, currency, year.start(), year.end(), basis.year());
                Fact before = facts.stated(tag, currency, year.start(), third.getKey(), basis.before());
                return whole == null || before == null ? Long.MAX_VALUE
                        : Math.round(10 * Math.abs(whole.value().subtract(before.value()).doubleValue() / usual - 1));
            })).orElse(together);
        }
        return together;
    }

    private static boolean dividend(List<String> tags) {
        return DIVIDEND.containsAll(tags);
    }

    /** Some companies state the dividend of one quarter as that of the year. */
    private boolean onlyOneQuarter(Fact whole, Period year) {
        return dividendsByQuarter(year).size() < 2 ? paidEveryQuarter(whole, year) : quartersAreMore(whole, year);
    }

    /** Whether the quarters a company states itself add up to more than it states for all of them. */
    private boolean quartersAreMore(Fact whole, Period year) {
        double[] quarters = dividendsByQuarter(year).stream().mapToDouble(BigDecimal::doubleValue).sorted().toArray();
        // One or two cents a quarter are rounded too coarsely to add up to anything.
        return quarters.length >= 2 && quarters[quarters.length - 1] > 0.02
                && Arrays.stream(quarters).sum() > 1.5 * amount(whole, currency + "/shares").doubleValue();
    }

    private Collection<BigDecimal> dividendsByQuarter(Period year) {
        Map<LocalDate, BigDecimal> quarters = new HashMap<>();
        for (String tag : DIVIDEND) {
            for (Fact fact : facts.of(tag, currency + "/shares")) {
                if (quarterly(fact) && !fact.start().isBefore(year.start().minusDays(6)) && !fact.end().isAfter(year.end().plusDays(6))) {
                    quarters.merge(fact.end(), amount(fact, currency + "/shares"), BigDecimal::max);
                }
            }
        }
        return quarters.values();
    }

    /** Whether a dividend stated for several quarters is that of each of them: all shares together were paid that many times as much. */
    private boolean paidEveryQuarter(Fact stated, Period time) {
        long quarters = Math.round(ChronoUnit.DAYS.between(time.start(), time.end()) / 91.3);
        return quarters >= 2 && Math.abs(timesPaid(stated, time) / quarters - 1) < 0.2;
    }

    /** How many times a stated dividend all shares together were paid; not a number when nobody knows. */
    private double timesPaid(Fact stated, Period time) {
        Value paid = stated.value().signum() <= 0 ? null : dividendsInAll(List.of(time)).get(time);
        BigDecimal count = paid == null ? null : averageShares(time);
        return count == null ? Double.NaN : paid.amount().doubleValue() / count.doubleValue() / amount(stated, currency + "/shares").doubleValue();
    }

    /**
     * As reported, else computed. The year under one name and nine months under another need not mean the same, so one
     * name has to do for that if possible. An amount per share is rather taken from any name that states it for the
     * quarter: it does not add up exactly, because the number of shares changes in between.
     */
    private Value quarter(List<String> tags, String unit, Period quarter) {
        Value stated = perShare(unit) ? direct(tags, unit, quarter) : null;
        return stated != null ? stated : Stream.concat(tags.stream().map(List::of), Stream.of(tags)).map(names -> {
            Value direct = direct(names, unit, quarter);
            return direct != null ? direct : computed(names, unit, quarter);
        }).filter(Objects::nonNull).findFirst().orElse(null);
    }

    private Value direct(List<String> tags, String unit, Period quarter) {
        Fact fact = facts.stated(tags, unit, quarter.start(), quarter.end());
        if (fact != null && quarter.quarter() == 4) {
            // Some annual reports name the whole year's value as that of its last quarter too.
            Period year = yearAround(quarter.end());
            Fact whole = year == null ? null : facts.stated(tags, unit, year.start(), year.end());
            if (whole != null && whole.value().compareTo(fact.value()) == 0) return null;
        }
        return fact == null ? null : new Value(amount(fact, unit), origin(fact, "Quartal bis " + DAY.format(quarter.end())));
    }

    /** The difference of two year-to-date values, which is how cash flows and fourth quarters are filed. */
    private Value computed(List<String> tags, String unit, Period quarter) {
        String until = "Quartal bis " + DAY.format(quarter.end());
        Basis basis = bases.getOrDefault(quarter, LATEST);
        Period year = yearAround(quarter.end());
        Fact now = year == null ? null : facts.stated(tags, unit, year.start(), quarter.end(), basis.year());
        if (now == null) return null;
        Period soFar = new Period("", year.start(), quarter.end(), 0);
        if (dividend(tags) && (dividendPerQuarter || onlyOneQuarter(now, soFar))) {
            return paidEveryQuarter(now, soFar) || lastOfYear(tags, unit, quarter, now) ? new Value(amount(now, unit), origin(now, until)) : null;
        }
        if (quarter.quarter() == 1) return new Value(amount(now, unit), origin(now, until));
        Map.Entry<LocalDate, Period> before = quarters.lowerEntry(quarter.end());
        if (before == null || before.getValue().quarter() != quarter.quarter() - 1) return null;
        Fact then = facts.stated(tags, unit, year.start(), before.getKey(), basis.before());
        // Some name an amount only when the next year compares itself with it.
        Fact earlier = then != null ? then : facts.stated(tags, unit, year.start(), before.getKey());
        if (earlier != null && (!dividend(tags) || !quartersAreMore(earlier, new Period("", year.start(), before.getKey(), 0)))) {
            return new Value(amount(now, unit).subtract(amount(earlier, unit)), "berechnet aus zwei Zeiträumen; " + origin(now, until));
        }
        if (quarter.quarter() != 4) return null;
        // The year less its three reported quarters.
        BigDecimal rest = amount(now, unit);
        Map.Entry<LocalDate, Period> cursor = before;
        for (int count = 3; count >= 1; count--) {
            if (cursor == null || cursor.getValue().quarter() != count) return null;
            Fact part = facts.stated(tags, unit, cursor.getValue().start(), cursor.getKey());
            if (part == null) return null;
            rest = rest.subtract(amount(part, unit));
            cursor = quarters.lowerEntry(cursor.getKey());
        }
        return new Value(rest, "berechnet: Jahr minus drei Quartale; " + origin(now, until));
    }

    /** An annual report that names the dividend of one quarter means the last one, if it is that of the quarter before or after it. */
    private boolean lastOfYear(List<String> tags, String unit, Period fourth, Fact stated) {
        return fourth.quarter() == 4 && Stream.of(quarters.lowerEntry(fourth.end()), quarters.higherEntry(fourth.end())).filter(Objects::nonNull)
                .map(beside -> facts.stated(tags, unit, beside.getValue().start(), beside.getKey())).filter(Objects::nonNull)
                .anyMatch(beside -> amount(beside, unit).compareTo(amount(stated, unit)) == 0);
    }

    /** The sum of the last four quarters; where one of them is missing, the last fiscal year moved on by what was reported since. */
    private Value lastYear(List<Period> columns, Map<Period, Value> values, List<String> tags, String unit) {
        Period last = quarters.lastEntry().getValue();
        // Right after the annual report the last twelve months are that year, without the rounding of four quarters.
        Value whole = years.containsKey(last.end()) ? values.get(years.get(last.end())) : null;
        if (whole != null) return whole;
        List<Period> four = columns.stream().filter(column -> column.quarter() > 0 && ChronoUnit.DAYS.between(column.end(), last.end()) < 300).toList();
        if (!dividend(tags) && (perShare(unit) ? mixed(four, NET_INCOME) : mixed(four, tags))) return null;
        if (four.size() == 4 && values.keySet().containsAll(four)) {
            return new Value(four.stream().map(column -> values.get(column).amount()).reduce(BigDecimal.ZERO, BigDecimal::add),
                    "SEC EDGAR, Summe der vier Quartale bis " + DAY.format(last.end()));
        }
        Period year = years.isEmpty() ? null : years.lastEntry().getValue();
        Period running = yearAround(last.end());
        Period then = aYearBefore(last);
        if (year == null || running == null || then == null || !running.start().equals(year.end().plusDays(1))) return null;
        for (String name : tags) {
            List<String> tag = List.of(name);
            Fact stated = facts.stated(tag, unit, year.start(), year.end());
            Fact now = facts.stated(tag, unit, running.start(), last.end());
            Fact before = stated == null ? null : facts.stated(tag, unit, year.start(), then.end(), stated.filed());
            if (now == null || before == null || dividend(tag) && (dividendPerQuarter || onlyOneQuarter(stated, year))) continue;
            return new Value(amount(stated, unit).add(amount(now, unit)).subtract(amount(before, unit)),
                    "SEC EDGAR, letztes Geschäftsjahr und seither, bis " + DAY.format(last.end()));
        }
        return null;
    }

    /**
     * Whether a sum over the last quarters would mix the company with and without a business it has parted with: its newest
     * report states the running year and the year before without that business, the older reports still count it.
     */
    private boolean mixed(List<Period> four, List<String> tags) {
        Period last = quarters.lastEntry().getValue();
        Period running = yearAround(last.end());
        Period year = years.isEmpty() ? null : years.lastEntry().getValue();
        Period then = aYearBefore(last);
        if (year == null || running == null || then == null || !running.start().equals(year.end().plusDays(1))) return false;
        List<Period> since = four.stream().filter(quarter -> quarter.end().isAfter(year.end())).toList();
        double wrong = 0;
        for (String name : tags) {
            Fact now = facts.stated(List.of(name), currency, running.start(), last.end());
            Map<Period, Value> parts = flow(since, List.of(name), currency);
            if (now == null || since.size() != last.quarter() || parts.size() != since.size()) continue;
            wrong += Math.abs(sum(parts) - now.value().doubleValue());
            break;
        }
        // By how much the first part of the year before was restated, the rest of it would have been as well.
        List<Period> rest = four.stream().filter(quarter -> !quarter.end().isAfter(year.end())).toList();
        double days = ChronoUnit.DAYS.between(year.start(), then.end());
        for (String name : tags) {
            Fact annual = facts.stated(List.of(name), currency, year.start(), year.end(), bases.getOrDefault(quarters.get(year.end()), LATEST).year());
            Fact before = facts.stated(List.of(name), currency, year.start(), then.end());
            Map<Period, Value> parts = flow(rest, List.of(name), currency);
            if (annual == null || before == null || rest.size() != 4 - last.quarter() || parts.size() != rest.size()) continue;
            wrong += Math.abs(annual.value().doubleValue() - sum(parts) - before.value().doubleValue()) * (365 - days) / days;
            break;
        }
        double sum = sum(flow(four, tags, currency));
        return wrong > 0.05 * Math.abs(sum);
    }

    private static double sum(Map<Period, Value> values) {
        return values.values().stream().mapToDouble(value -> value.amount().doubleValue()).sum();
    }

    private Period aYearBefore(Period quarter) {
        return quarters.values().stream().filter(other -> Math.abs(ChronoUnit.DAYS.between(other.end(), quarter.end()) - 365) <= 10).findFirst().orElse(null);
    }

    /** Whether the company does so as a rule; then its years without quarters to compare with are no better. */
    private boolean dividendPerQuarter() {
        return years.values().stream().filter(year -> {
            Fact fact = facts.stated(DIVIDEND, currency + "/shares", year.start(), year.end());
            return fact != null && onlyOneQuarter(fact, year);
        }).limit(2).count() == 2;
    }

    private Map<Period, Value> balance(List<Period> columns, List<String> tags) {
        Map<Period, Value> values = new LinkedHashMap<>();
        for (Period column : columns) {
            Fact fact = facts.stated(tags, currency, null, column.end());
            if (fact != null) values.put(column, new Value(fact.value(), origin(fact, "Stand " + DAY.format(column.end()))));
        }
        return values;
    }

    /** Long-term debt with the part due soon; without the long-term part there is no statement. */
    private Map<Period, Value> debt(List<Period> columns) {
        Map<Period, Value> values = new LinkedHashMap<>();
        for (Period column : columns) {
            Fact longer = facts.stated(LONG_DEBT, currency, null, column.end());
            Fact due = facts.stated(DUE_DEBT, currency, null, column.end());
            Fact shorter = facts.stated(SHORT_DEBT, currency, null, column.end());
            Fact whole = facts.stated(WHOLE_DEBT, currency, null, column.end());
            String at = "Stand " + DAY.format(column.end());
            boolean dueHoldsAll = due != null && facts.of("DebtCurrent", currency).contains(due);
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
            Fact both = facts.stated(CASH_AND_SHORT, currency, null, column.end());
            Fact cash = facts.stated(CASH, currency, null, column.end());
            Fact invested = facts.stated(SHORT_INVESTMENTS, currency, null, column.end());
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

    private static boolean perShare(String unit) {
        return unit.endsWith("/shares");
    }

    /** An amount per share counts today's number of shares. */
    private BigDecimal amount(Fact fact, String unit) {
        BigDecimal factor = perShare(unit) ? splits.since(fact.filed()) : BigDecimal.ONE;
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

    private static FundamentalFigure.Kind kind(Period column) {
        return column.twelveMonths() ? FundamentalFigure.Kind.CURRENT : FundamentalFigure.Kind.HISTORICAL;
    }

    private void money(List<FundamentalFigure> rows, String label, List<Period> columns, Map<Period, Value> values) {
        for (Period column : columns) {
            Value value = values.get(column);
            if (value != null) rows.add(scaled(label, column.label(), value, currency, kind(column)));
        }
    }

    private void perShare(List<FundamentalFigure> rows, String label, List<Period> columns, Map<Period, Value> values) {
        for (Period column : columns) {
            Value value = values.get(column);
            if (value != null) rows.add(plain(label, column.label(), value, currency, cents(value), kind(column)));
        }
    }

    private static void percent(List<FundamentalFigure> rows, String label, List<Period> columns, Map<Period, Value> part, Map<Period, Value> whole, String how) {
        for (Period column : columns) {
            Value value = share(part.get(column), whole.get(column), how);
            if (value != null) rows.add(plain(label, column.label(), value, "%", 1, kind(column)));
        }
    }

    private static Value share(Value part, Value whole, String how) {
        if (part == null || whole == null || whole.amount().signum() <= 0) return null;
        return new Value(part.amount().multiply(BigDecimal.valueOf(100)).divide(whole.amount(), 2, RoundingMode.HALF_UP), "berechnet: " + how);
    }

    private void shares(List<FundamentalFigure> rows, List<Period> columns) {
        int before = rows.size();
        for (Period column : columns) {
            Fact average = inShares(facts.stated(AVERAGE_SHARES, "shares", column.start(), column.end()), column);
            // The cover page names the number of a day after the period; the balance names it at the period's end.
            Fact fact = shareCount(column.end(), average);
            String how = "";
            if (fact == null) {
                fact = average;
                how = "gewichteter Durchschnitt; ";
            }
            if (fact == null) continue;
            BigDecimal count = fact.value().multiply(splits.since(fact.filed()));
            rows.add(scaled("Aktien im Umlauf", column.label(), new Value(count, how + origin(fact, "Stand " + DAY.format(fact.end())) + perOrdinaryShare(fact)),
                    "Stück", FundamentalFigure.Kind.HISTORICAL));
        }
        if (rows.size() > before) return;
        // Who only counts each class of its shares for itself pays a dividend for all of them. Not by quarter: declared in one, paid in the next.
        List<Period> whole = columns.stream().filter(Period::year).toList();
        Map<Period, Value> each = dividends(whole);
        dividendsInAll(whole).forEach((year, paid) -> {
            if (!each.containsKey(year) || each.get(year).amount().signum() <= 0) return;
            rows.add(scaled("Aktien im Umlauf", year.label(), new Value(paid.amount().divide(each.get(year).amount(), 0, RoundingMode.HALF_UP),
                    "geschätzt: alle Dividenden durch die Dividende je Aktie; " + paid.origin()), "Stück", FundamentalFigure.Kind.HISTORICAL));
        });
    }

    /** Some companies state thousands or millions of shares and call them shares; the profit and the profit per share tell. */
    private Fact inShares(Fact average, Period column) {
        Fact profit = facts.stated(NET_INCOME, currency, column.start(), column.end());
        Fact perShare = facts.stated(EPS, currency + "/shares", column.start(), column.end());
        if (average == null || profit == null || perShare == null) return average;
        return average.thousandfold(SecFacts.thousands(profit.value().doubleValue() / perShare.value().doubleValue() / average.value().doubleValue()));
    }

    /** Cover pages are typed by hand; a number far off the average of the same period lost or gained a digit and is passed over. */
    private Fact shareCount(LocalDate end, Fact average) {
        for (String tag : SHARES) {
            Fact best = null;
            for (Fact fact : facts.of(tag, "shares")) {
                long after = ChronoUnit.DAYS.between(end, fact.end());
                if (after < 0 || after > 80 || fact.value().signum() <= 0) continue;
                if (average != null && average.value().signum() > 0) {
                    double ratio = fact.value().multiply(splits.since(fact.filed())).doubleValue()
                            / average.value().multiply(splits.since(average.filed())).doubleValue();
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
