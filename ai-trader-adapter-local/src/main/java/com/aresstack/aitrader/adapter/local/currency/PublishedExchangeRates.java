package com.aresstack.aitrader.adapter.local.currency;

import java.io.BufferedReader;
import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

/**
 * The daily euro rates as the European Central Bank publishes them, before they become a table: per day the
 * units of each currency for one euro. Reads the data portal's CSV line by line, since the whole history
 * since 1999 is a quarter of a million lines. Columns are found by their names; a line that is no rate, e.g.
 * a bank holiday without a value, is skipped.
 */
final class PublishedExchangeRates {
    private final NavigableMap<LocalDate, Map<String, Double>> byDay = new TreeMap<>();

    /** Adds what a publication holds; later values replace earlier ones of the same day. @return the rates read */
    int read(BufferedReader csv) throws IOException {
        String header = csv.readLine();
        if (header == null) return 0;
        List<String> columns = Arrays.asList(header.replace("\uFEFF", "").replace("\"", "").split(","));
        int currency = columns.indexOf("CURRENCY");
        int against = columns.indexOf("CURRENCY_DENOM");
        int day = columns.indexOf("TIME_PERIOD");
        int value = columns.indexOf("OBS_VALUE");
        if (currency < 0 || against < 0 || day < 0 || value < 0) throw new IOException("Unbekanntes Format der Wechselkurse");
        int count = 0;
        for (String line = csv.readLine(); line != null; line = csv.readLine()) {
            // The four columns stand before any free text, so a plain split is enough.
            String[] cells = line.split(",", -1);
            if (cells.length <= Math.max(Math.max(currency, against), Math.max(day, value)) || !"EUR".equals(cells[against])) continue;
            if (add(cells[day], cells[currency], cells[value])) count++;
        }
        return count;
    }

    private boolean add(String day, String currency, String value) {
        if (value.isBlank() || !currency.matches("[A-Z]{3}")) return false;
        try {
            double rate = Double.parseDouble(value);
            if (!(rate > 0) || Double.isInfinite(rate)) return false;
            put(LocalDate.parse(day), currency, rate);
            return true;
        } catch (NumberFormatException | DateTimeParseException noRate) {
            return false;
        }
    }

    void put(LocalDate day, String currency, double rate) {
        byDay.computeIfAbsent(day, ignored -> new TreeMap<>()).put(currency.intern(), rate);
    }

    boolean isEmpty() {
        return byDay.isEmpty();
    }

    LocalDate lastDay() {
        return byDay.isEmpty() ? null : byDay.lastKey();
    }

    List<LocalDate> days() {
        return new ArrayList<>(byDay.keySet());
    }

    /** One row per currency in the order of {@link #days()}, NaN where no rate was fixed. */
    Map<String, double[]> rows() {
        Map<String, double[]> rows = new TreeMap<>();
        int index = 0;
        for (Map<String, Double> rates : byDay.values()) {
            for (Map.Entry<String, Double> rate : rates.entrySet()) {
                rows.computeIfAbsent(rate.getKey(), ignored -> {
                    double[] row = new double[byDay.size()];
                    Arrays.fill(row, Double.NaN);
                    return row;
                })[index] = rate.getValue();
            }
            index++;
        }
        return rows;
    }
}
