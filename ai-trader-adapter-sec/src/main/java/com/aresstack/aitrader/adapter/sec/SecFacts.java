package com.aresstack.aitrader.adapter.sec;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

/**
 * What one company filed with the SEC as structured data, as far as somebody asks for it. A value counts as the company
 * last filed it. Mistakes that such data is known to contain are left out: values repeated in the invitation to the
 * shareholders' meeting, dividends nobody pays, and corrections that only lose or gain a thousand.
 */
final class SecFacts {
    /** One reported value. {@code start} is null for a balance at a day. */
    record Fact(LocalDate start, LocalDate end, BigDecimal value, String form, LocalDate filed, String filing, int fiscalYear, boolean wholeYear) {
        long days() {
            return start == null ? 0 : ChronoUnit.DAYS.between(start, end) + 1;
        }

        boolean quarterlyReport() {
            return form.startsWith("10-Q");
        }

        /** Two reports now and then begin the same period a few days apart. */
        boolean covers(LocalDate from, LocalDate to) {
            return end.equals(to) && (from == null ? start == null : start != null && Math.abs(ChronoUnit.DAYS.between(start, from)) <= 6);
        }

        Fact since(LocalDate day) {
            return new Fact(day, end, value, form, filed, filing, fiscalYear, wholeYear);
        }

        /** The value a thousand times larger, or smaller for a negative number, that many times over. */
        Fact thousandfold(int times) {
            return new Fact(start, end, value.scaleByPowerOfTen(3 * times), form, filed, filing, fiscalYear, wholeYear);
        }
    }

    private static final BigDecimal NO_DIVIDEND = BigDecimal.valueOf(1000);

    private final Set<String> wanted;
    /** Tag, then unit, then every value ever filed. */
    private final Map<String, Map<String, List<Fact>>> facts = new HashMap<>();
    private String companyName = "";

    SecFacts(Set<String> wanted) {
        this.wanted = wanted;
    }

    /**
     * Reads one answer of the SEC and adds it to what is known already.
     *
     * @param filings which reports count, by their accession number
     */
    void add(String body, Predicate<String> filings) {
        try (JsonParser parser = new JsonFactory().createParser(body)) {
            if (parser.nextToken() != JsonToken.START_OBJECT) throw new IllegalStateException("Geschäftszahlen der SEC haben ein unbekanntes Format.");
            while (parser.nextToken() == JsonToken.FIELD_NAME) {
                String field = parser.currentName();
                parser.nextToken();
                if (field.equals("entityName")) {
                    if (companyName.isEmpty()) companyName = parser.getValueAsString("");
                } else if (field.equals("facts")) {
                    readTaxonomies(parser, filings);
                } else {
                    parser.skipChildren();
                }
            }
        } catch (IOException unreadable) {
            throw new IllegalStateException("Geschäftszahlen der SEC sind nicht lesbar.");
        }
    }

    private void readTaxonomies(JsonParser parser, Predicate<String> filings) throws IOException {
        while (parser.nextToken() == JsonToken.FIELD_NAME) {
            String taxonomy = parser.currentName();
            parser.nextToken();
            String prefix = switch (taxonomy) {
                case "us-gaap" -> "";
                case "ifrs-full" -> "ifrs:";
                case "dei" -> "dei:";
                default -> null;
            };
            if (prefix == null) {
                parser.skipChildren();
                continue;
            }
            while (parser.nextToken() == JsonToken.FIELD_NAME) {
                String tag = prefix + parser.currentName();
                parser.nextToken();
                if (wanted.contains(tag)) readTag(parser, facts.computeIfAbsent(tag, key -> new LinkedHashMap<>()), tag, filings);
                else parser.skipChildren();
            }
        }
    }

    private static void readTag(JsonParser parser, Map<String, List<Fact>> units, String tag, Predicate<String> filings) throws IOException {
        while (parser.nextToken() == JsonToken.FIELD_NAME) {
            String field = parser.currentName();
            parser.nextToken();
            if (!field.equals("units")) {
                parser.skipChildren();
                continue;
            }
            while (parser.nextToken() == JsonToken.FIELD_NAME) {
                boolean dividend = tag.contains("Dividend") && parser.currentName().endsWith("/shares");
                List<Fact> values = units.computeIfAbsent(parser.currentName(), key -> new ArrayList<>());
                parser.nextToken();
                while (parser.nextToken() == JsonToken.START_OBJECT) {
                    Fact fact = readFact(parser);
                    if (fact == null || !filings.test(fact.filing()) || invitation(fact.form())) continue;
                    if (dividend && fact.value().compareTo(NO_DIVIDEND) >= 0) continue;
                    values.add(fact);
                }
            }
        }
    }

    private static Fact readFact(JsonParser parser) throws IOException {
        LocalDate start = null;
        LocalDate end = null;
        LocalDate filed = null;
        BigDecimal value = null;
        String form = "";
        String filing = "";
        int fiscalYear = 0;
        boolean wholeYear = false;
        while (parser.nextToken() == JsonToken.FIELD_NAME) {
            String field = parser.currentName();
            JsonToken token = parser.nextToken();
            switch (field) {
                case "start" -> start = day(parser.getValueAsString(""));
                case "end" -> end = day(parser.getValueAsString(""));
                case "filed" -> filed = day(parser.getValueAsString(""));
                case "val" -> value = token.isNumeric() ? parser.getDecimalValue() : null;
                case "form" -> form = parser.getValueAsString("");
                case "accn" -> filing = parser.getValueAsString("");
                case "fy" -> fiscalYear = parser.getValueAsInt(0);
                case "fp" -> wholeYear = "FY".equals(parser.getValueAsString(""));
                default -> parser.skipChildren();
            }
        }
        return end == null || value == null || filed == null ? null : new Fact(start, end, value, form, filed, filing, fiscalYear, wholeYear);
    }

    /**
     * The invitation to the shareholders' meeting (DEF 14A) repeats the profit next to the managers' pay, often in
     * millions without saying so, and is filed after the annual report. What a company earned stands in its reports.
     */
    private static boolean invitation(String form) {
        return form.contains("14A") || form.contains("14C");
    }

    private static LocalDate day(String text) {
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException unreadable) {
            return null;
        }
    }

    String companyName() {
        return companyName;
    }

    boolean has(String tag) {
        return facts.containsKey(tag);
    }

    List<Fact> of(String tag, String unit) {
        return facts.getOrDefault(tag, Map.of()).getOrDefault(unit, Collections.emptyList());
    }

    /** Every value of these tags by its unit. */
    Stream<Map.Entry<String, List<Fact>>> units(List<String> tags) {
        return tags.stream().map(tag -> facts.getOrDefault(tag, Map.of())).flatMap(units -> units.entrySet().stream());
    }

    void change(String tag, String unit, UnaryOperator<Fact> change) {
        of(tag, unit).replaceAll(change);
    }

    void drop(String tag, String unit, Predicate<Fact> wrong) {
        of(tag, unit).removeIf(wrong);
    }

    /** The value of the first tag that states the period, as last filed. */
    Fact stated(List<String> tags, String unit, LocalDate start, LocalDate end) {
        return stated(tags, unit, start, end, LocalDate.MAX);
    }

    /** As {@link #stated(List, String, LocalDate, LocalDate)}, but as it was known on that day. */
    Fact stated(List<String> tags, String unit, LocalDate start, LocalDate end, LocalDate until) {
        for (String tag : tags) {
            Fact best = null;
            for (Fact fact : of(tag, unit)) {
                if (fact.covers(start, end) && !fact.filed().isAfter(until) && (best == null || better(fact, best, unit))) best = fact;
            }
            if (best != null) return best;
        }
        return null;
    }

    private static boolean better(Fact fact, Fact than, String unit) {
        // A quarterly report that names a whole year has mixed up its periods more often than it corrects the annual report.
        if (fact.days() >= 350 && fact.quarterlyReport() != than.quarterlyReport()) return than.quarterlyReport();
        double times = fact.value().doubleValue() / than.value().doubleValue();
        int thousands = thousands(times);
        // An amount per share is right without the thousands, any other amount with them.
        if (thousands != 0 && Math.abs(times / Math.pow(1000, thousands) - 1) < 0.01) return thousands > 0 != unit.endsWith("/shares");
        return fact.filed().isAfter(than.filed());
    }

    /** 1 when a value is about a thousand times another, -2 for a millionth; 0 for any other proportion. */
    static int thousands(double proportion) {
        if (!(proportion > 0) || Double.isInfinite(proportion)) return 0;
        double power = Math.log10(proportion) / 3;
        return Math.abs(power - Math.rint(power)) < 0.1 ? (int) Math.rint(power) : 0;
    }
}
