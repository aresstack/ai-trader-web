package com.aresstack.aitrader.adapter.local.derivative;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Read the two public rate publications the valuation uses:
 * <ul>
 *   <li>European Central Bank, data portal, CSV: euro short-term rate and the spot rates of the
 *       euro area yield curve (AAA government bonds), continuously compounded;</li>
 *   <li>U.S. Department of the Treasury, daily par yield curve, CSV: bond-equivalent yields.</li>
 * </ul>
 * Columns are found by their names, so added or reordered columns do no harm. A cell that is no
 * number is skipped.
 */
final class PublishedRates {
    static final String ECB_SOURCE = "EZB (Euro-Zinsstrukturkurve, €STR)";
    static final String TREASURY_SOURCE = "US-Schatzamt (Daily Treasury Par Yield Curve)";
    private static final Pattern TENOR = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(mo|month|yr|year|y|m)\\w*", Pattern.CASE_INSENSITIVE);
    private static final DateTimeFormatter US_DATE = DateTimeFormatter.ofPattern("M/d/yyyy");

    private PublishedRates() {
    }

    /** Per day the rates in percent by term in calendar days. */
    static NavigableMap<LocalDate, NavigableMap<Integer, BigDecimal>> ecb(String csv) {
        NavigableMap<LocalDate, NavigableMap<Integer, BigDecimal>> curves = new TreeMap<>();
        List<List<String>> rows = rows(csv);
        if (rows.isEmpty()) return curves;
        List<String> header = rows.get(0);
        int key = header.indexOf("KEY");
        int day = header.indexOf("TIME_PERIOD");
        int value = header.indexOf("OBS_VALUE");
        if (key < 0 || day < 0 || value < 0) return curves;
        for (List<String> row : rows.subList(1, rows.size())) {
            if (row.size() <= Math.max(key, Math.max(day, value))) continue;
            Integer tenor = ecbTenor(row.get(key));
            LocalDate date = isoDate(row.get(day));
            BigDecimal rate = number(row.get(value));
            if (tenor == null || date == null || rate == null) continue;
            curves.computeIfAbsent(date, ignored -> new TreeMap<>()).put(tenor, rate);
        }
        return curves;
    }

    /** Map a series key to its term: "…SR_3M" is three months, the euro short-term rate one day. */
    static Integer ecbTenor(String seriesKey) {
        String last = seriesKey.substring(seriesKey.lastIndexOf('.') + 1).toUpperCase(Locale.ROOT);
        if (seriesKey.toUpperCase(Locale.ROOT).startsWith("EST.")) return last.equals("WT") ? 1 : null;
        if (!last.startsWith("SR_")) return null;
        int days = 0;
        Matcher matcher = Pattern.compile("(\\d+)([YM])").matcher(last.substring(3));
        while (matcher.find()) days += Math.round(Integer.parseInt(matcher.group(1)) * (matcher.group(2).equals("Y") ? 365.25 : 30.4375));
        return days > 0 ? days : null;
    }

    static NavigableMap<LocalDate, NavigableMap<Integer, BigDecimal>> treasury(String csv) {
        NavigableMap<LocalDate, NavigableMap<Integer, BigDecimal>> curves = new TreeMap<>();
        List<List<String>> rows = rows(csv);
        if (rows.isEmpty()) return curves;
        List<String> header = rows.get(0);
        Integer[] tenors = new Integer[header.size()];
        int day = -1;
        for (int i = 0; i < header.size(); i++) {
            if (header.get(i).equalsIgnoreCase("Date")) day = i;
            else tenors[i] = treasuryTenor(header.get(i));
        }
        if (day < 0) return curves;
        for (List<String> row : rows.subList(1, rows.size())) {
            if (row.size() <= day) continue;
            LocalDate date = usDate(row.get(day));
            if (date == null) continue;
            for (int i = 0; i < row.size() && i < tenors.length; i++) {
                BigDecimal rate = tenors[i] == null ? null : number(row.get(i));
                if (rate != null) curves.computeIfAbsent(date, ignored -> new TreeMap<>()).put(tenors[i], rate);
            }
        }
        return curves;
    }

    /** Read a column title such as "3 Mo", "1.5 Month" or "2 Yr" as calendar days. */
    static Integer treasuryTenor(String title) {
        Matcher matcher = TENOR.matcher(title.strip());
        if (!matcher.matches()) return null;
        double count = Double.parseDouble(matcher.group(1));
        boolean years = matcher.group(2).toLowerCase(Locale.ROOT).startsWith("y");
        return (int) Math.round(count * (years ? 365.25 : 30.4375));
    }

    private static LocalDate isoDate(String text) {
        try {
            return LocalDate.parse(text.strip());
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static LocalDate usDate(String text) {
        try {
            return LocalDate.parse(text.strip(), US_DATE);
        } catch (DateTimeParseException e) {
            return isoDate(text);
        }
    }

    private static BigDecimal number(String text) {
        try {
            return new BigDecimal(text.strip());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Split CSV with quoted cells; enough for the two publications, which contain no line breaks in cells. */
    static List<List<String>> rows(String csv) {
        List<List<String>> rows = new ArrayList<>();
        if (csv == null) return rows;
        for (String line : csv.split("\\R")) {
            if (line.isBlank()) continue;
            List<String> cells = new ArrayList<>();
            StringBuilder cell = new StringBuilder();
            boolean quoted = false;
            for (int i = 0; i < line.length(); i++) {
                char c = line.charAt(i);
                if (c == '"') {
                    if (quoted && i + 1 < line.length() && line.charAt(i + 1) == '"') { cell.append('"'); i++; }
                    else quoted = !quoted;
                } else if (c == ',' && !quoted) {
                    cells.add(cell.toString().strip());
                    cell.setLength(0);
                } else {
                    cell.append(c);
                }
            }
            cells.add(cell.toString().strip());
            if (rows.isEmpty() && !cells.isEmpty() && cells.get(0).startsWith("\uFEFF")) cells.set(0, cells.get(0).substring(1));
            rows.add(cells);
        }
        return rows;
    }
}
