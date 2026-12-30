package com.aresstack.aitrader.application.research.etf;

import com.aresstack.aitrader.domain.research.etf.EtfArea;
import com.aresstack.aitrader.domain.research.etf.EtfFund;
import com.aresstack.aitrader.domain.research.etf.EtfProduct.Distribution;
import com.aresstack.aitrader.domain.research.etf.EtfProduct.Replication;
import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * The exchange-traded funds most people look for, sorted by what they invest in. The list is shipped with the application, so
 * the ETF screener shows something sensible before anybody has searched; any other fund is found by the broker's search.
 */
public final class EtfCatalog {
    private static final String RESOURCE = "etf-list.tsv";

    private final Map<EtfArea, List<EtfFund>> areas = new EnumMap<>(EtfArea.class);
    private final Map<String, EtfFund> funds = new HashMap<>();
    private final Map<String, String> courses;

    /** The funds shipped with the application. */
    public EtfCatalog() {
        // DAX and MDAX count the dividends in, unlike most indexes a broker quotes.
        this(Shipped.FUNDS, Map.of("DAX", "DE0008469008", "MDAX", "DE0008467416"));
    }

    /**
     * @param funds   these and no others, the largest of an area first, e.g. the invented ones of the demo mode
     * @param courses ISINs of the indexes whose course can be laid beside a fund because it includes the dividends, by the
     *                name of the index as the funds write it
     */
    public EtfCatalog(Collection<EtfFund> funds, Map<String, String> courses) {
        this.courses = Map.copyOf(courses);
        for (EtfFund fund : funds) {
            if (this.funds.putIfAbsent(fund.isin(), fund) == null && fund.area() != null) areas.computeIfAbsent(fund.area(), area -> new ArrayList<>()).add(fund);
        }
        areas.replaceAll((area, all) -> List.copyOf(all));
    }

    /** The areas there are funds for, in the order they are offered. */
    public List<EtfArea> areas() {
        return List.copyOf(areas.keySet());
    }

    public List<EtfFund> in(EtfArea area) {
        return area == null ? List.of() : areas.getOrDefault(area, List.of());
    }

    public List<EtfFund> all() {
        return areas.values().stream().flatMap(List::stream).toList();
    }

    public Optional<EtfFund> find(String isin) {
        return Optional.ofNullable(isin == null ? null : funds.get(isin.strip().toUpperCase(Locale.ROOT)));
    }

    /** The ISIN of the fund's index if its course can be laid beside the fund. */
    public Optional<String> indexCourse(EtfFund fund) {
        return Optional.ofNullable(courses.get(fund.index()));
    }

    /**
     * The funds a search text fits: every word stands somewhere in name, index, area or ISIN, whatever the spelling, so „sp500“
     * finds the S&amp;P 500. Funds on an index of just that name come first, then the others, each in the order of the list.
     */
    public List<EtfFund> search(String text) {
        String whole = String.join("", words(text));
        List<EtfFund> exact = new ArrayList<>(), others = new ArrayList<>();
        for (EtfFund fund : all()) {
            if (fits(fund, text)) (letters(fund.index()).equals(whole) || letters(fund.area().label()).equals(whole) ? exact : others).add(fund);
        }
        exact.addAll(others);
        return exact;
    }

    /** Whether every word stands somewhere in what is known about the fund; never for an empty text. */
    public static boolean fits(EtfFund fund, String text) {
        List<String> words = words(text);
        String known = letters(fund.name() + "|" + fund.index() + "|" + (fund.area() == null ? "" : fund.area().label()) + "|" + fund.isin());
        return !words.isEmpty() && words.stream().allMatch(known::contains);
    }

    private static List<String> words(String text) {
        return Arrays.stream((text == null ? "" : text).split("\\s+")).map(EtfCatalog::letters).filter(word -> !word.isEmpty()).toList();
    }

    private static String letters(String text) {
        return text.toLowerCase(Locale.GERMAN).replaceAll("[^\\p{L}\\p{Nd}]", "");
    }

    private static final class Shipped {
        static final List<EtfFund> FUNDS = ShippedTable.rows(RESOURCE).stream().map(Shipped::fund).toList();

        private static EtfFund fund(String[] row) {
            return new EtfFund(row[1], row[2], EtfArea.valueOf(row[0]), row[3],
                    switch (row[7]) {
                        case "kept" -> Distribution.ACCUMULATING;
                        case "paid" -> Distribution.DISTRIBUTING;
                        default -> throw new IllegalStateException(RESOURCE + ": " + row[1] + " " + row[7]);
                    },
                    switch (row[8]) {
                        case "full", "gold" -> Replication.PHYSICAL;
                        case "sample" -> Replication.SAMPLING;
                        case "swap" -> Replication.SYNTHETIC;
                        default -> throw new IllegalStateException(RESOURCE + ": " + row[1] + " " + row[8]);
                    },
                    row[4].isEmpty() ? null : new BigDecimal(row[4]),
                    row[5].isEmpty() ? null : new Money(new BigDecimal(row[5]).movePointRight(6), "EUR"), LocalDate.parse(row[6]));
        }
    }
}
