package com.aresstack.aitrader.adapter.finviz;

import com.aresstack.aitrader.application.port.ScreenerPort.ScreenerException;
import com.aresstack.aitrader.domain.screener.EarningsDate;
import com.aresstack.aitrader.domain.screener.ScreenerRow;
import com.aresstack.aitrader.domain.screener.ScreenerTable;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads Finviz result tables from text: the table copied from the screener page (cells separated
 * by tabs) or the CSV export. Columns are found by their heading, never by position, so any view
 * works. Several pages may follow each other; each starts with its header line.
 */
final class FinvizTable {
    static final String NO_EARNINGS_COLUMN = "Die Tabelle enthält keine Earnings-Spalte; Berichtstermine liegen für diesen Abruf nicht vor.";
    private static final Pattern TOTAL = Pattern.compile("(?:#\\s*\\d+\\s*/\\s*|\\b)(\\d[\\d.,]*)\\s+Total\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern SYMBOL = Pattern.compile("[A-Za-z][A-Za-z0-9.\\-/]{0,11}");
    private static final List<String> TICKER = List.of("ticker", "symbol");
    private static final List<String> COMPANY = List.of("company", "name");
    private static final List<String> EXCHANGE = List.of("exchange");
    private static final List<String> EARNINGS = List.of("earnings", "earnings date");
    private static final List<String> NUMBER = List.of("no.", "no", "#");

    private FinvizTable() {
    }

    static ScreenerTable read(String text, ScreenerTable.Access mode, LocalDate today) {
        if (text == null || text.isBlank()) throw new ScreenerException("Es wurde keine Tabelle eingefügt.");
        Integer total = null;
        List<String> header = null;
        char delimiter = '\t';
        int ticker = -1, company = -1, exchange = -1, earnings = -1, number = -1;
        boolean contiguous = true;
        int expectedNumber = 1;
        List<ScreenerRow> rows = new ArrayList<>();
        for (String line : text.split("\\R")) {
            if (line.isBlank()) continue;
            Matcher totalMatch = TOTAL.matcher(line);
            if (totalMatch.find() && !line.contains("\t")) {
                total = Integer.parseInt(totalMatch.group(1).replaceAll("[.,]", ""));
                continue;
            }
            char candidateDelimiter = delimiterOf(line);
            List<String> cells = split(line, header == null ? candidateDelimiter : delimiter);
            int tickerAt = indexOf(lower(cells), TICKER);
            if (tickerAt < 0 && header != null && candidateDelimiter != delimiter) {
                // A page copied in another format than the first one.
                List<String> other = split(line, candidateDelimiter);
                if (indexOf(lower(other), TICKER) >= 0) {
                    cells = other;
                    tickerAt = indexOf(lower(cells), TICKER);
                    delimiter = candidateDelimiter;
                }
            }
            if (tickerAt >= 0 && cells.size() > 1) {
                if (header != null && !lower(header).equals(lower(cells))) {
                    throw new ScreenerException("Die eingefügten Seiten haben unterschiedliche Spalten. Bitte alle Seiten in derselben Ansicht kopieren.");
                }
                if (header == null) delimiter = candidateDelimiter;
                header = cells;
                List<String> names = lower(cells);
                ticker = tickerAt;
                company = indexOf(names, COMPANY);
                exchange = indexOf(names, EXCHANGE);
                earnings = indexOf(names, EARNINGS);
                number = indexOf(names, NUMBER);
                continue;
            }
            if (header == null || cells.size() != header.size()) continue;
            String symbol = cells.get(ticker);
            if (!SYMBOL.matcher(symbol).matches()) continue;
            if (number >= 0) {
                try {
                    int position = Integer.parseInt(cells.get(number).replaceAll("[^0-9]", ""));
                    if (position != expectedNumber) contiguous = false;
                    expectedNumber = position + 1;
                } catch (NumberFormatException unnumbered) {
                    // A row without a number tells nothing about gaps.
                }
            }
            Map<String, String> values = new LinkedHashMap<>();
            for (int i = 0; i < header.size(); i++) values.put(header.get(i), cells.get(i));
            EarningsDate date = earnings < 0 ? EarningsDate.unknown() : FinvizEarnings.parse(cells.get(earnings), today);
            rows.add(new ScreenerRow(rows.size() + 1, symbol, exchange < 0 ? "" : cells.get(exchange),
                    company < 0 ? "" : cells.get(company), date, values));
        }
        if (header == null) {
            if (total != null && total == 0) {
                return new ScreenerTable(List.of(), List.of(), 0, true, true, mode, "", List.of());
            }
            throw new ScreenerException("Keine Ergebnistabelle erkannt. Bitte die Tabelle mit ihrer Kopfzeile (Spalte „Ticker“) kopieren.");
        }
        List<String> notes = earnings < 0 ? List.of(NO_EARNINGS_COLUMN) : List.of();
        return new ScreenerTable(header, rows, total, contiguous, total != null && total == 0, mode, "", notes);
    }

    private static char delimiterOf(String line) {
        if (line.indexOf('\t') >= 0) return '\t';
        if (line.indexOf(',') >= 0 && (line.indexOf('"') >= 0 || !line.contains("  "))) return ',';
        return ' ';
    }

    /** Tabs and commas separate cells; without either, runs of two or more blanks do. */
    static List<String> split(String line, char delimiter) {
        List<String> cells = new ArrayList<>();
        if (delimiter == ' ') {
            for (String cell : line.strip().split("\\s{2,}")) cells.add(cell.strip());
            return cells;
        }
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"' && delimiter == ',') {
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

    private static List<String> lower(List<String> cells) {
        return cells.stream().map(cell -> cell.toLowerCase(Locale.ROOT)).toList();
    }

    private static int indexOf(List<String> names, List<String> aliases) {
        for (String alias : aliases) {
            int index = names.indexOf(alias);
            if (index >= 0) return index;
        }
        return -1;
    }
}
