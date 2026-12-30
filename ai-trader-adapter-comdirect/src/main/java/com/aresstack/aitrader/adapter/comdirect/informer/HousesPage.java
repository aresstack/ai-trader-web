package com.aresstack.aitrader.adapter.comdirect.informer;

import com.aresstack.aitrader.application.company.AnalystHouses;
import com.aresstack.aitrader.domain.HouseRecord;
import com.aresstack.aitrader.domain.InfoSection;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Reads a table that lists research houses with the share of their forecasts that came true. Its columns are known by
 * their heads, and without heads by what stands in them; a table that leaves a doubt is not read.
 */
final class HousesPage {
    private static final BigDecimal ROUNDING = new BigDecimal("0.1");

    private HousesPage() {
    }

    /** The houses of the first table that compares some; empty when the page has none. */
    static List<HouseRecord> houses(InformerPage page, Instant now) {
        for (InfoSection table : page.tables()) {
            List<HouseRecord> houses = houses(table, now);
            if (houses.size() >= 2) return houses;
        }
        return List.of();
    }

    private static List<HouseRecord> houses(InfoSection table, Instant now) {
        List<String> heads = table.columns().stream().map(column -> column.toLowerCase(Locale.GERMAN)).toList();
        int rate = column(heads, -1, "eingetroffen", "treffer", "erfolgsquote", "quote");
        if (rate < 0) rate = percentages(table);
        int count = column(heads, rate, "anzahl", "prognosen", "progn.");
        int name = column(heads, rate, "analyst", "institut", "haus", "bank", "quelle", "name");
        if (name == count) count = -1;
        if (name < 0) name = names(table, rate);
        if (rate < 0 || name < 0) return List.of();
        Map<String, HouseRecord> houses = new LinkedHashMap<>();
        for (List<String> row : table.rows()) {
            if (rate >= row.size() || name >= row.size()) continue;
            String house = AnalystHouses.name(row.get(name));
            String share = row.get(rate);
            // The head may carry the sign instead of every cell.
            BigDecimal hits = ReportPage.percent(share.contains("%") ? share : share + " %");
            Integer forecasts = count < 0 || count >= row.size() ? null : ReportPage.whole(row.get(count));
            if (house.isEmpty() || InformerHtml.placeholder(row.get(name)) || hits == null) continue;
            houses.putIfAbsent(house, new HouseRecord(house, forecasts, hits, List.of(), now));
        }
        return new ArrayList<>(houses.values());
    }

    /** The only column that holds nothing but percentages; -1 when there are several. */
    private static int percentages(InfoSection table) {
        int found = -1;
        int width = table.rows().stream().mapToInt(List::size).max().orElse(0);
        for (int i = 0; i < width; i++) {
            int column = i;
            long filled = table.rows().stream().filter(row -> column < row.size() && !InformerHtml.placeholder(row.get(column))).count();
            long percent = table.rows().stream().filter(row -> column < row.size() && row.get(column).contains("%") && ReportPage.percent(row.get(column)) != null).count();
            if (filled < 2 || percent < filled) continue;
            if (found >= 0) return -1;
            found = column;
        }
        return found;
    }

    /** The first column of words; -1 without one. */
    private static int names(InfoSection table, int rate) {
        int width = table.rows().stream().mapToInt(List::size).max().orElse(0);
        for (int i = 0; i < width; i++) {
            int column = i;
            if (column != rate && table.rows().stream().filter(row -> column < row.size()).allMatch(row -> row.get(column).matches(".*\\p{L}{2,}.*"))) return column;
        }
        return -1;
    }

    /** The column that carries one of the words, the first word counting most; -1 without one. */
    private static int column(List<String> heads, int except, String... words) {
        for (String word : words) {
            for (int i = 0; i < heads.size(); i++) if (i != except && heads.get(i).contains(word)) return i;
        }
        return -1;
    }

    /**
     * False when the comparison counts something else than the page of a single call: both must say the same of the
     * same house. A house it does not list proves nothing.
     */
    static boolean agrees(List<HouseRecord> houses, HouseRecord seen) {
        if (seen == null || seen.hitRate() == null) return true;
        return houses.stream().filter(house -> house.name().equals(AnalystHouses.name(seen.name()))).findFirst()
                .map(house -> house.hitRate().subtract(seen.hitRate()).abs().compareTo(ROUNDING) <= 0
                        && (house.forecasts() == null || seen.forecasts() == null || house.forecasts().equals(seen.forecasts()))).orElse(true);
    }
}
