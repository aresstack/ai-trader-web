package com.aresstack.aitrader.adapter.finviz.shared;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A Finviz table read from text: copied from a page in the browser (cells separated by tabs) or
 * taken from a CSV export. Columns are found by their heading, never by position. Several pages
 * may follow each other; each starts with its header line.
 *
 * @param header        column headings in table order; empty when no header line was found
 * @param rows          cells by heading, in source order, pages joined
 * @param reportedTotal the hit count the page stated ("#1 / 4 Total"); null when not in the text
 * @param contiguous    false when the row numbers (column "No.") show that rows are missing
 */
public record CopiedTable(List<String> header, List<Map<String, String>> rows, Integer reportedTotal, boolean contiguous) {
    private static final Pattern TOTAL = Pattern.compile("(?:#\\s*\\d+\\s*/\\s*|\\b)(\\d[\\d.,]*)\\s+Total\\b", Pattern.CASE_INSENSITIVE);
    private static final List<String> NUMBER = List.of("no.", "no", "#");

    /** The text holds pages whose columns differ; they cannot be joined. */
    public static final class MixedColumns extends RuntimeException {
        public MixedColumns() {
            super("Die eingefügten Seiten haben unterschiedliche Spalten. Bitte alle Seiten in derselben Ansicht kopieren.");
        }
    }

    public CopiedTable {
        header = List.copyOf(header);
        rows = List.copyOf(rows);
    }

    public boolean hasHeader() {
        return !header.isEmpty();
    }

    /** The heading of the first column whose name is one of the aliases (lower case); null when none. */
    public String column(List<String> aliases) {
        for (String alias : aliases) {
            for (String name : header) if (name.toLowerCase(Locale.ROOT).equals(alias)) return name;
        }
        return null;
    }

    /**
     * @param keyAliases lower-case headings one of which every header line contains, e.g.
     *                   {@code ticker}; a line is a data row only when its key cell is filled
     */
    public static CopiedTable read(String text, List<String> keyAliases) {
        Integer total = null;
        List<String> header = null;
        char delimiter = '\t';
        int key = -1, number = -1;
        boolean contiguous = true;
        int expectedNumber = 1;
        List<Map<String, String>> rows = new ArrayList<>();
        for (String line : (text == null ? "" : text).split("\\R")) {
            if (line.isBlank()) continue;
            Matcher totalMatch = TOTAL.matcher(line);
            if (totalMatch.find() && !line.contains("\t")) {
                total = Integer.parseInt(totalMatch.group(1).replaceAll("[.,]", ""));
                continue;
            }
            char candidate = delimiterOf(line);
            List<String> cells = split(line, header == null ? candidate : delimiter);
            int keyAt = indexOf(lower(cells), keyAliases);
            if (keyAt < 0 && header != null && candidate != delimiter) {
                // A page copied in another format than the first one.
                List<String> other = split(line, candidate);
                if (indexOf(lower(other), keyAliases) >= 0) {
                    cells = other;
                    keyAt = indexOf(lower(cells), keyAliases);
                    delimiter = candidate;
                }
            }
            if (keyAt >= 0 && cells.size() > 1) {
                if (header != null && !lower(header).equals(lower(cells))) throw new MixedColumns();
                if (header == null) delimiter = candidate;
                header = cells;
                key = keyAt;
                number = indexOf(lower(cells), NUMBER);
                continue;
            }
            if (header == null || cells.size() != header.size() || cells.get(key).isBlank()) continue;
            if (number >= 0) {
                String digits = cells.get(number).replaceAll("[^0-9]", "");
                if (digits.isEmpty()) continue;
                int position = Integer.parseInt(digits);
                // Pages may overlap (rows 1, 2 then 2, 3); only a number that skips ahead means missing rows.
                if (position > expectedNumber) contiguous = false;
                expectedNumber = Math.max(expectedNumber, position + 1);
            }
            Map<String, String> values = new LinkedHashMap<>();
            for (int i = 0; i < header.size(); i++) values.put(header.get(i), cells.get(i));
            rows.add(values);
        }
        return new CopiedTable(header == null ? List.of() : header, rows, total, contiguous);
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
