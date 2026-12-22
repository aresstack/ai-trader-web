package com.aresstack.aitrader.adapter.finviz.etf;

import com.aresstack.aitrader.application.research.etf.EtfRawRow;
import com.aresstack.aitrader.application.research.etf.EtfTableReader;
import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the table of the Finviz ETF screener from text the user copied in the browser (cells
 * separated by tabs) or exported as CSV. The application does not fetch the free website itself.
 * Columns are found by their heading, never by position, so any view of the screener works; a
 * table of another origin with the same kind of headings (ISIN, name, costs) is read as well.
 * Amounts with K, M, B or T are multiplied out, percentages lose their sign, "-" is no value.
 */
public final class FinvizEtfTable implements EtfTableReader {
    public static final String LINK = "https://finviz.com/screener/etf";
    private static final List<String> TICKER = List.of("ticker", "symbol");
    private static final List<String> NAME = List.of("name", "company", "fund", "fund name", "etf", "bezeichnung");
    private static final List<String> ISIN = List.of("isin");
    private static final List<String> WKN = List.of("wkn");
    private static final List<String> INDEX = List.of("index", "benchmark", "underlying index", "tracked index");
    private static final List<String> COSTS = List.of("expense", "expense ratio", "expenses", "ter", "ongoing charges", "laufende kosten");
    private static final List<String> ASSETS = List.of("aum", "assets", "assets under management", "fund size", "fondsvolumen", "net assets");
    private static final List<String> VOLUME = List.of("avg volume", "average volume", "avg vol");
    private static final Pattern AMOUNT = Pattern.compile("([-+]?[0-9][0-9.,]*)\\s*([KMBT])?", Pattern.CASE_INSENSITIVE);
    private static final Pattern SYMBOL = Pattern.compile("[A-Za-z][A-Za-z0-9.\\-/]{0,11}");

    @Override public String provider() {
        return "Finviz";
    }

    @Override public String link() {
        return LINK;
    }

    @Override public List<EtfRawRow> read(String text) {
        if (text == null || text.isBlank()) throw new IllegalArgumentException("Es wurde keine Tabelle eingefügt.");
        List<String> header = null;
        char delimiter = '\t';
        int ticker = -1, name = -1, isin = -1, wkn = -1, index = -1, costs = -1, assets = -1, volume = -1;
        List<EtfRawRow> rows = new ArrayList<>();
        for (String line : text.split("\\R")) {
            if (line.isBlank()) continue;
            char candidate = line.indexOf('\t') >= 0 ? '\t' : line.indexOf(';') >= 0 ? ';' : ',';
            List<String> cells = split(line, header == null ? candidate : delimiter);
            List<String> lower = cells.stream().map(cell -> cell.toLowerCase(Locale.ROOT)).toList();
            if (cells.size() > 1 && (indexOf(lower, TICKER) >= 0 || indexOf(lower, ISIN) >= 0)) {
                // A header line; further pages repeat it.
                header = cells;
                delimiter = candidate;
                ticker = indexOf(lower, TICKER);
                name = indexOf(lower, NAME);
                isin = indexOf(lower, ISIN);
                wkn = indexOf(lower, WKN);
                index = indexOf(lower, INDEX);
                costs = indexOf(lower, COSTS);
                assets = indexOf(lower, ASSETS);
                volume = indexOf(lower, VOLUME);
                continue;
            }
            if (header == null || cells.size() != header.size()) continue;
            String symbol = ticker < 0 ? "" : cells.get(ticker);
            if (!symbol.isEmpty() && !SYMBOL.matcher(symbol).matches()) continue;
            Map<String, String> values = new LinkedHashMap<>();
            for (int i = 0; i < header.size(); i++) values.put(header.get(i), cells.get(i));
            BigDecimal size = assets < 0 ? null : amount(cells.get(assets));
            EtfRawRow row = new EtfRawRow(isin < 0 ? "" : cells.get(isin), wkn < 0 ? "" : cells.get(wkn), symbol, name < 0 ? "" : cells.get(name),
                    index < 0 ? "" : cells.get(index), costs < 0 ? null : percent(cells.get(costs)),
                    size == null ? null : new Money(size, currency(cells.get(assets))), volume < 0 ? null : amount(cells.get(volume)), values);
            if (row.identified()) rows.add(row);
        }
        if (header == null) {
            throw new IllegalArgumentException("Keine ETF-Tabelle erkannt. Bitte die Tabelle mit ihrer Kopfzeile (Spalte „Ticker“ oder „ISIN“) kopieren.");
        }
        return rows;
    }

    /** A number with an optional K, M, B or T; {@code null} for "-" or anything that is no number. */
    static BigDecimal amount(String cell) {
        String text = cell == null ? "" : cell.replace("$", "").replace("€", "").replace("USD", "").replace("EUR", "").strip();
        Matcher matcher = AMOUNT.matcher(text);
        if (!matcher.matches()) return null;
        BigDecimal value;
        try {
            value = new BigDecimal(matcher.group(1).replace(",", ""));
        } catch (NumberFormatException noNumber) {
            return null;
        }
        if (matcher.group(2) == null) return value;
        return switch (matcher.group(2).toUpperCase(Locale.ROOT)) {
            case "K" -> value.movePointRight(3);
            case "M" -> value.movePointRight(6);
            case "B" -> value.movePointRight(9);
            default -> value.movePointRight(12);
        };
    }

    static BigDecimal percent(String cell) {
        String text = cell == null ? "" : cell.replace("%", "").strip();
        if (text.isEmpty() || text.equals("-")) return null;
        try {
            return new BigDecimal(text.replace(",", "."));
        } catch (NumberFormatException noNumber) {
            return null;
        }
    }

    /** Finviz states fund assets in US dollars; a euro sign or code in the cell wins. */
    private static String currency(String cell) {
        return cell.contains("€") || cell.contains("EUR") ? "EUR" : "USD";
    }

    static List<String> split(String line, char delimiter) {
        List<String> cells = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"' && delimiter != '\t') {
                if (quoted && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    cell.append('"');
                    i++;
                } else {
                    quoted = !quoted;
                }
            } else if (c == delimiter && !quoted) {
                cells.add(cell.toString().strip());
                cell.setLength(0);
            } else {
                cell.append(c);
            }
        }
        cells.add(cell.toString().strip());
        return cells;
    }

    private static int indexOf(List<String> names, List<String> aliases) {
        for (String alias : aliases) {
            int index = names.indexOf(alias);
            if (index >= 0) return index;
        }
        return -1;
    }
}
