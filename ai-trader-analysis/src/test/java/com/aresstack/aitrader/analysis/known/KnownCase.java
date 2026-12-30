package com.aresstack.aitrader.analysis.known;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One question with its known answer, a line of {@code cases.csv}.
 *
 * @param area        part of the program it belongs to, e.g. "Kosten"
 * @param title       the question in the words of the user
 * @param calculation which calculation of the program answers it
 * @param given       what the calculation starts from
 * @param expected    the answers, each with as many decimals as they have to agree in
 */
record KnownCase(String area, String number, String title, String calculation, Map<String, String> given, Map<String, String> expected) {
    static List<KnownCase> all() {
        return lines("cases.csv").stream().map(line -> {
            String[] cell = line.split(";", -1);
            return new KnownCase(cell[0], cell[1], cell[2], cell[3], pairs(cell[4]), pairs(cell[5]));
        }).toList();
    }

    /** The lines of a file next to the cases, without its headings. */
    static List<String> lines(String file) {
        try (InputStream in = KnownCase.class.getResourceAsStream("/known-results/" + file)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().skip(1).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Map<String, String> pairs(String text) {
        Map<String, String> pairs = new LinkedHashMap<>();
        for (String pair : text.split(" ")) pairs.put(pair.substring(0, pair.indexOf('=')), pair.substring(pair.indexOf('=') + 1));
        return pairs;
    }

    boolean has(String key) {
        return given.containsKey(key);
    }

    String text(String key) {
        if (!has(key)) throw new IllegalArgumentException(this + " gives no " + key);
        return given.get(key);
    }

    /** {@code null} where the case does not give it. */
    BigDecimal number(String key) {
        return has(key) ? new BigDecimal(given.get(key)) : null;
    }

    double real(String key) {
        return Double.parseDouble(text(key));
    }

    int whole(String key) {
        return Integer.parseInt(text(key));
    }

    /** Several entries of one kind, each with its parts: {@code 100:12.50,200:11.80}. */
    List<String[]> entries(String key) {
        return List.of(text(key).split(",")).stream().map(entry -> entry.split(":")).toList();
    }

    double[] reals(String key) {
        return entries(key).stream().mapToDouble(entry -> Double.parseDouble(entry[0])).toArray();
    }

    /** What of the answers the program misses; empty when it finds them all. */
    List<String> missed(Map<String, ? extends Number> found) {
        return expected.entrySet().stream().filter(answer -> {
            Number value = found.get(answer.getKey());
            BigDecimal known = new BigDecimal(answer.getValue());
            // Half a step of the last decimal: rounded the same way both show the same number.
            double allowed = 0.5 * Math.pow(10, -known.scale()) * (1 + 1e-6) + 1e-12;
            return value == null || !(Math.abs(value.doubleValue() - known.doubleValue()) <= allowed);
        }).map(answer -> answer.getKey() + ": known " + answer.getValue() + ", program " + found.get(answer.getKey())).toList();
    }

    @Override public String toString() {
        return area + " " + number + ": " + title;
    }
}
