package com.aresstack.aitrader.application.research.sectors;

import com.aresstack.aitrader.domain.research.sectors.GroupLevel;
import com.aresstack.aitrader.domain.research.sectors.PeriodReturn;
import com.aresstack.aitrader.domain.research.sectors.ReturnBasis;
import com.aresstack.aitrader.domain.research.sectors.ReturnPeriod;
import com.aresstack.aitrader.domain.research.sectors.SectorBoard;
import com.aresstack.aitrader.domain.research.sectors.SectorGroup;
import com.aresstack.aitrader.domain.research.sectors.SectorStock;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Reads a table the user copied or exported (tab, semicolon or comma separated, first line the
 * column names) into a {@link SectorBoard}. A table with a ticker column holds stocks; one with
 * only a name column holds sectors or industries. Columns are found by their German or English
 * name; unknown columns are ignored, missing values stay missing. Nothing is fetched from anywhere.
 */
public final class SectorTable {
    /** What an import understood, for the user to check before it is used. */
    public record Result(SectorBoard board, int rows, int skipped, List<String> recognised, List<String> notes) { }

    /**
     * @param universe   universe the user says the rows belong to
     * @param groupLevel level of the rows of a table without ticker column
     * @param session    trading day the returns refer to
     * @param groupScope what group aggregates cover, e.g. "US-Gesamtmarkt"; null when unknown
     */
    public record Options(MarketUniverse universe, GroupLevel groupLevel, LocalDate session, String groupScope, String currency) {
        public Options {
            java.util.Objects.requireNonNull(universe, "universe");
            java.util.Objects.requireNonNull(session, "session");
            groupLevel = groupLevel == null ? GroupLevel.INDUSTRY : groupLevel;
            currency = currency == null || currency.isBlank() ? "USD" : currency;
        }
    }

    private enum Column {
        SYMBOL("ticker", "symbol", "kürzel", "kuerzel"),
        NAME("company", "name", "unternehmen", "firma", "bezeichnung"),
        ISIN("isin"),
        SECTOR("sector", "sektor"),
        INDUSTRY("industry", "branche"),
        CAP("market cap", "marketcap", "mkt cap", "marktkapitalisierung", "marktkap.", "börsenwert"),
        DAY("change", "perf day", "performance (day)", "veränderung", "1 tag", "tag", "1t"),
        WEEK("perf week", "performance (week)", "1 woche", "woche", "1w"),
        MONTH("perf month", "performance (month)", "1 monat", "monat", "1m"),
        COUNT("stocks", "anzahl", "werte");

        private final List<String> names;

        Column(String... names) {
            this.names = List.of(names);
        }
    }

    private SectorTable() {
    }

    /**
     * @throws IllegalArgumentException with a message for the user when the text is no usable table
     */
    public static Result parse(String text, Options options, Instant now) {
        List<List<String>> lines = lines(text);
        if (lines.size() < 2) throw new IllegalArgumentException("Die Tabelle braucht eine Kopfzeile und mindestens eine Datenzeile.");
        Map<Column, Integer> columns = columns(lines.getFirst());
        boolean stocks = columns.containsKey(Column.SYMBOL);
        if (!stocks && !columns.containsKey(Column.NAME)) {
            throw new IllegalArgumentException("Keine Spalte „Ticker“ oder „Name“ gefunden. Erkannt: " + String.join(", ", lines.getFirst()));
        }
        List<String> notes = new ArrayList<>();
        if (columns.keySet().stream().noneMatch(column -> column == Column.DAY || column == Column.WEEK || column == Column.MONTH)) {
            notes.add("Keine Renditespalte gefunden (z. B. „Change“, „Perf Week“, „Perf Month“).");
        }
        if (stocks && !columns.containsKey(Column.CAP)) notes.add("Ohne Spalte „Market Cap“ bleibt die Marktkarte leer.");
        if (stocks && !columns.containsKey(Column.INDUSTRY)) notes.add("Ohne Spalte „Industry“ ist kein Branchenvergleich möglich.");
        Map<String, SectorStock> stockRows = new LinkedHashMap<>();
        Map<String, SectorGroup> groupRows = new LinkedHashMap<>();
        int skipped = 0;
        for (List<String> line : lines.subList(1, lines.size())) {
            String key = cell(line, columns, stocks ? Column.SYMBOL : Column.NAME);
            if (key == null) {
                skipped++;
                continue;
            }
            Map<ReturnPeriod, PeriodReturn> returns = new EnumMap<>(ReturnPeriod.class);
            put(returns, ReturnPeriod.DAY, cell(line, columns, Column.DAY), options);
            put(returns, ReturnPeriod.WEEK, cell(line, columns, Column.WEEK), options);
            put(returns, ReturnPeriod.MONTH, cell(line, columns, Column.MONTH), options);
            BigDecimal cap = amount(cell(line, columns, Column.CAP)).orElse(null);
            if (stocks) {
                String symbol = key.toUpperCase(Locale.ROOT);
                stockRows.put(symbol, new SectorStock(symbol, cell(line, columns, Column.NAME), cell(line, columns, Column.ISIN),
                        cell(line, columns, Column.SECTOR), cell(line, columns, Column.INDUSTRY), null, cap,
                        cap == null ? null : options.currency(), returns));
            } else {
                Integer count = amount(cell(line, columns, Column.COUNT)).map(BigDecimal::intValue).orElse(null);
                groupRows.put(key.toLowerCase(Locale.ROOT), new SectorGroup(options.groupLevel(), key,
                        options.groupLevel() == GroupLevel.INDUSTRY ? cell(line, columns, Column.SECTOR) : null, returns, cap, count));
            }
        }
        if (stockRows.isEmpty() && groupRows.isEmpty()) throw new IllegalArgumentException("Keine Datenzeile mit Ticker oder Name gefunden.");
        SectorBoard board = new SectorBoard(options.universe().id(), options.universe().label(), "laut importierter Tabelle",
                "Tabellenimport", now, false, stocks ? null : options.groupScope(), null, Map.of(),
                List.copyOf(groupRows.values()), List.copyOf(stockRows.values()));
        List<String> recognised = columns.keySet().stream().map(column -> lines.getFirst().get(columns.get(column))).toList();
        return new Result(board, stockRows.size() + groupRows.size(), skipped, recognised, notes);
    }

    /** Add an import to what was imported before: same symbols and groups are replaced, the others stay. */
    public static SectorBoard merge(SectorBoard existing, SectorBoard added) {
        if (existing == null || !existing.universe().equals(added.universe())) return added;
        Map<String, SectorStock> stocks = new LinkedHashMap<>();
        existing.stocks().forEach(stock -> stocks.put(stock.symbol(), stock));
        added.stocks().forEach(stock -> stocks.put(stock.symbol(), stock));
        Map<String, SectorGroup> groups = new LinkedHashMap<>();
        existing.groups().forEach(group -> groups.put(group.level() + "|" + group.name().toLowerCase(Locale.ROOT), group));
        added.groups().forEach(group -> groups.put(group.level() + "|" + group.name().toLowerCase(Locale.ROOT), group));
        return new SectorBoard(added.universe(), added.universeLabel(), added.classification(), added.source(), added.asOf(), false,
                added.groupScope() != null ? added.groupScope() : existing.groupScope(), existing.benchmarkName(), existing.benchmark(),
                List.copyOf(groups.values()), List.copyOf(stocks.values()));
    }

    private static void put(Map<ReturnPeriod, PeriodReturn> returns, ReturnPeriod period, String text, Options options) {
        amount(text).ifPresent(value -> returns.put(period,
                new PeriodReturn(value, options.session(), null, ReturnBasis.PRICE, options.currency())));
    }

    private static Map<Column, Integer> columns(List<String> header) {
        Map<Column, Integer> columns = new EnumMap<>(Column.class);
        for (int i = 0; i < header.size(); i++) {
            String name = header.get(i).strip().toLowerCase(Locale.ROOT);
            for (Column column : Column.values()) {
                if (column.names.contains(name)) columns.putIfAbsent(column, i);
            }
        }
        return columns;
    }

    private static String cell(List<String> line, Map<Column, Integer> columns, Column column) {
        Integer index = columns.get(column);
        if (index == null || index >= line.size()) return null;
        String value = line.get(index).strip();
        return value.isEmpty() || value.equals("-") || value.equals("–") ? null : value;
    }

    /**
     * A number as tables write it: "38.25B", "950,5 Mio.", "-2.14%", "−2,14 %", "1,234.5". Empty when
     * the text is no number; a dash is "missing", not zero.
     */
    static Optional<BigDecimal> amount(String text) {
        if (text == null) return Optional.empty();
        String value = text.strip().replace("−", "-").replace("%", "").replace("\u00a0", "").replace(" ", "");
        BigDecimal factor = BigDecimal.ONE;
        String lower = value.toLowerCase(Locale.ROOT);
        String[][] units = {{"mrd.", "1000000000"}, {"mrd", "1000000000"}, {"mio.", "1000000"}, {"mio", "1000000"},
                {"t", "1000000000000"}, {"b", "1000000000"}, {"m", "1000000"}, {"k", "1000"}};
        for (String[] unit : units) {
            if (lower.endsWith(unit[0])) {
                factor = new BigDecimal(unit[1]);
                value = value.substring(0, value.length() - unit[0].length());
                break;
            }
        }
        if (value.isEmpty()) return Optional.empty();
        int comma = value.lastIndexOf(',');
        int dot = value.lastIndexOf('.');
        if (comma >= 0 && dot >= 0) {
            value = comma > dot ? value.replace(".", "").replace(',', '.') : value.replace(",", "");
        } else if (comma >= 0) {
            value = value.replace(',', '.');
        }
        try {
            return Optional.of(new BigDecimal(value).multiply(factor).stripTrailingZeros());
        } catch (NumberFormatException notANumber) {
            return Optional.empty();
        }
    }

    /** Split into lines and cells; the separator is the one the header uses most. Quotes protect separators. */
    private static List<List<String>> lines(String text) {
        if (text == null) return List.of();
        List<String> raw = text.lines().filter(line -> !line.isBlank()).toList();
        if (raw.isEmpty()) return List.of();
        char separator = '\t';
        long best = raw.getFirst().chars().filter(c -> c == '\t').count();
        for (char candidate : new char[] {';', ','}) {
            long count = raw.getFirst().chars().filter(c -> c == candidate).count();
            if (best == 0 && count > 0) {
                separator = candidate;
                best = count;
            }
        }
        List<List<String>> lines = new ArrayList<>();
        for (String line : raw) lines.add(split(line, separator));
        return lines;
    }

    private static List<String> split(String line, char separator) {
        List<String> cells = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') {
                if (quoted && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    cell.append('"');
                    i++;
                } else {
                    quoted = !quoted;
                }
            } else if (c == separator && !quoted) {
                cells.add(cell.toString());
                cell.setLength(0);
            } else {
                cell.append(c);
            }
        }
        cells.add(cell.toString());
        return cells;
    }
}
