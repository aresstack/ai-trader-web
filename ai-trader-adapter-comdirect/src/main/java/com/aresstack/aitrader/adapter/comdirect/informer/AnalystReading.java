package com.aresstack.aitrader.adapter.comdirect.informer;

import com.aresstack.aitrader.application.company.AnalystLists;
import com.aresstack.aitrader.domain.AnalystConsensus;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.AnalystRating.Recommendation;
import com.aresstack.aitrader.domain.InfoSection;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Recognises analyst ratings and their summary by the words a page uses, whatever its layout is:
 * a table with houses or days next to a rating yields single ratings, counts next to at least two
 * different grades yield the provider's summary, as rows, as columns or as lines of text. What is
 * not recognised stays with the caller verbatim; nothing is guessed.
 */
final class AnalystReading {
    private static final Pattern GRADE = Pattern.compile("(?:stark |strong |klar )?(?:kaufen|kauf|buy|aufstocken|akkumulieren|accumulate|übergewichten"
            + "|overweight|outperform(?:er)?|halten|hold|neutral|gleichgewichten|equal[- ]?weight|market[- ]?perform(?:er)?|verkaufen|verkauf|sell"
            + "|reduzieren|reduce|untergewichten|underweight|underperform(?:er)?)");
    /** "12", "12 Analysten", "12 (63 %)", never an amount or a share of something. */
    private static final Pattern COUNT = Pattern.compile("(\\d{1,3})(?:\\s*(?:analysten?|empfehlungen?|stimmen?|mal|x))?(?:\\s*\\([^)]*\\))?");
    private static final Pattern CURRENT = Pattern.compile("aktuell|heute|derzeit|momentan|current");
    private static final Pattern CURRENCY = Pattern.compile("\\b([A-Z]{3})\\b");
    /** What stands next to the day of a summary; the "Stand" of a price has a time behind it. */
    private static final Pattern MADE = Pattern.compile("\\bstand\\b(?!.*\\d{1,2}:\\d{2})|\\bletzte vom\\b", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private AnalystReading() {
    }

    /** The single ratings of a table; empty when it is no table of ratings. */
    static List<AnalystRating> ratings(InfoSection table) {
        List<String> columns = lower(table.columns());
        int day = column(columns, "datum", "tag", "zeit");
        int house = column(columns, "institut", "haus", "bank", "broker", "analyst", "quelle");
        int rating = column(columns, "bewertung", "empfehlung", "einstufung", "rating", "votum", "urteil");
        if (rating < 0 || house < 0 && day < 0 || rating == house) return List.of();
        int target = column(columns, "kursziel", "ziel");
        int previous = column(columns, "vorher", "bisher", "zuvor", "vorige", "alte", "letzte");
        if (previous == rating) previous = -1;
        int unit = column(columns, "währung");
        int note = column(columns, "kommentar", "anmerkung", "hinweis", "titel", "änderung", "tendenz");
        List<AnalystRating> ratings = new ArrayList<>();
        boolean known = false;
        for (List<String> row : table.rows()) {
            String who = cell(row, house);
            String what = cell(row, rating);
            if (who.isEmpty() && what.isEmpty()) continue;
            Optional<InformerHtml.Figure> goal = InformerHtml.figure(cell(row, target));
            String currency = goal.map(InformerHtml.Figure::unit).filter(text -> !text.isEmpty()).orElse(cell(row, unit));
            if (currency.isEmpty() && target >= 0) currency = currency(table.columns().get(target));
            String before = cell(row, previous);
            AnalystRating read = new AnalystRating(who, day(cell(row, day)), null, what, before.isEmpty() ? null : Recommendation.parse(before),
                    goal.map(InformerHtml.Figure::value).orElse(null), goal.isPresent() ? currency : "", InformerHtml.placeholder(cell(row, note)) ? "" : cell(row, note));
            known |= read.recommendation() != Recommendation.OTHER;
            ratings.add(read);
        }
        // Agencies rate a company's credit in tables of the same shape; their grades are no advice on the share.
        return known ? ratings : List.of();
    }

    /** The summary the provider shows, from the first part of the page that counts the grades; null without one. */
    static AnalystConsensus consensus(List<InfoSection> tables, List<InfoSection> texts) {
        List<InfoSection> parts = new ArrayList<>(tables);
        for (InfoSection text : texts) parts.add(pairs(text));
        for (InfoSection part : parts) {
            Map<String, String> values = values(part);
            int buy = 0;
            int hold = 0;
            int sell = 0;
            EnumSet<Recommendation> grades = EnumSet.noneOf(Recommendation.class);
            for (Map.Entry<String, String> entry : values.entrySet()) {
                Integer count = GRADE.matcher(entry.getKey()).matches() ? count(entry.getValue()) : null;
                if (count == null) continue;
                Recommendation grade = Recommendation.parse(entry.getKey());
                grades.add(grade);
                switch (grade) {
                    case BUY -> buy += count;
                    case HOLD -> hold += count;
                    case SELL -> sell += count;
                    case OTHER -> { }
                }
            }
            if (grades.size() < 2 || buy + hold + sell == 0) continue;
            Integer analysts = values.entrySet().stream().filter(entry -> entry.getKey().contains("anzahl") || entry.getKey().contains("analysten"))
                    .map(entry -> count(entry.getValue())).filter(java.util.Objects::nonNull).findFirst().orElse(null);
            Targets targets = targets(parts, part);
            return new AnalystConsensus(buy, hold, sell, analysts, targets.average, targets.high, targets.low, targets.currency, asOf(part, tables, texts), false);
        }
        return null;
    }

    /** True when the page has the provider's summary, but without a single count: nobody rates this share. */
    static boolean nobody(List<InfoSection> tables) {
        for (InfoSection table : tables) {
            Map<String, String> values = values(table);
            List<String> counts = values.entrySet().stream().filter(entry -> GRADE.matcher(entry.getKey()).matches()).map(Map.Entry::getValue).toList();
            if (counts.size() >= 2 && counts.stream().allMatch(value -> InformerHtml.placeholder(value) || "0".equals(value))) return true;
        }
        return false;
    }

    /** True for a part that says nothing but how many are for buying, holding and selling and when the last one spoke. */
    static boolean counts(InfoSection table) {
        return table.columns().isEmpty() && table.rows().stream().allMatch(row -> GRADE.matcher(label(row.get(0))).matches()
                || row.stream().anyMatch(cell -> MADE.matcher(cell).find()));
    }

    private record Targets(BigDecimal average, BigDecimal high, BigDecimal low, String currency) { }

    /** The price targets of the summary itself, otherwise of the first part of the page that names some. */
    private static Targets targets(List<InfoSection> parts, InfoSection summary) {
        List<InfoSection> order = new ArrayList<>(List.of(summary));
        for (InfoSection part : parts) if (part != summary) order.add(part);
        for (InfoSection part : order) {
            // Without the word it may be any high and low, such as those of the last year.
            boolean about = part.title().toLowerCase(Locale.ROOT).contains("ziel");
            InformerHtml.Figure average = null;
            InformerHtml.Figure plain = null;
            InformerHtml.Figure high = null;
            InformerHtml.Figure low = null;
            for (Map.Entry<String, String> entry : values(part).entrySet()) {
                String label = entry.getKey();
                if (!about && !label.contains("ziel") || label.contains("%") || label.contains("potenzial") || label.contains("abstand")) continue;
                InformerHtml.Figure figure = InformerHtml.figure(entry.getValue()).filter(value -> !value.unit().contains("%")).orElse(null);
                if (figure == null) continue;
                if (contains(label, "höchst", "hoch", "max", "ober")) high = high == null ? figure : high;
                else if (contains(label, "niedrig", "tief", "min", "unter")) low = low == null ? figure : low;
                else if (contains(label, "durchschnitt", "ø", "mittel", "mittl", "median", "konsens")) average = average == null ? figure : average;
                else if (label.startsWith("kursziel")) plain = plain == null ? figure : plain;
            }
            if (average == null) average = plain;
            if (average == null && (high == null || low == null)) continue;
            String currency = "";
            for (InformerHtml.Figure figure : java.util.Arrays.asList(average, high, low)) {
                if (currency.isEmpty() && figure != null) currency = currency(figure.unit());
            }
            return new Targets(value(average), value(high), value(low), currency);
        }
        return new Targets(null, null, null, "");
    }

    private static BigDecimal value(InformerHtml.Figure figure) {
        return figure == null ? null : figure.value();
    }

    /**
     * Label and value of a small table, labels in lower case. A table over time counts with its
     * newest column or row; a table whose columns are the labels is read across.
     */
    private static Map<String, String> values(InfoSection table) {
        Map<String, String> values = new LinkedHashMap<>();
        List<String> columns = lower(table.columns());
        int current = -1;
        for (int i = 1; i < columns.size() && current < 0; i++) {
            if (CURRENT.matcher(columns.get(i)).find()) current = i;
        }
        for (List<String> row : table.rows()) {
            if (row.size() < 2) continue;
            String value = current > 0 && current < row.size() ? row.get(current) : firstFigure(row);
            values.putIfAbsent(label(row.get(0)), value);
        }
        if (columns.size() > 1 && !table.rows().isEmpty()) {
            List<String> row = table.rows().stream().filter(candidate -> !candidate.isEmpty()
                    && CURRENT.matcher(candidate.get(0).toLowerCase(Locale.ROOT)).find()).findFirst().orElse(table.rows().get(0));
            for (int i = 0; i < columns.size() && i < row.size(); i++) values.putIfAbsent(label(columns.get(i)), row.get(i));
        }
        return values;
    }

    /** The first cell behind the label that holds a number; bars and signs stand in cells of their own. */
    private static String firstFigure(List<String> row) {
        for (int i = 1; i < row.size(); i++) {
            if (InformerHtml.figure(row.get(i)).isPresent()) return row.get(i);
        }
        return row.get(1);
    }

    /** Lines such as "Kaufen: 12", "12 Kaufen" or a label with its number in the next line, as rows of a table. */
    static InfoSection pairs(InfoSection text) {
        List<List<String>> rows = new ArrayList<>();
        List<String> lines = text.rows().stream().filter(row -> row.size() == 1).map(row -> row.get(0)).toList();
        Pattern labelled = Pattern.compile("(.{3,40}?)[: ]\\s*([+-]?\\d[\\d.,]*(?:\\s*(?:%|[A-Z]{3}|€|Analysten?|\\([^)]*\\)))*)");
        Pattern counted = Pattern.compile("(\\d{1,3})\\s*(?:x|mal)?\\s*(\\p{L}{3,20})");
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            Matcher both = labelled.matcher(line);
            Matcher count = counted.matcher(line);
            if (both.matches()) {
                rows.add(List.of(both.group(1), both.group(2)));
            } else if (count.matches() && GRADE.matcher(count.group(2).toLowerCase(Locale.ROOT)).matches()) {
                rows.add(List.of(count.group(2), count.group(1)));
            } else if (i + 1 < lines.size() && line.length() <= 40 && InformerHtml.figure(line).isEmpty()
                    && InformerHtml.figure(lines.get(i + 1)).isPresent()) {
                rows.add(List.of(line, lines.get(++i)));
            }
        }
        return new InfoSection(text.title(), List.of(), rows);
    }

    /** The day the summary was made: "Stand 18.12.26" or "letzte vom 14.12.26", next to the summary first. */
    private static LocalDate asOf(InfoSection summary, List<InfoSection> tables, List<InfoSection> texts) {
        List<InfoSection> parts = new ArrayList<>(List.of(summary));
        parts.addAll(tables);
        parts.addAll(texts);
        for (InfoSection part : parts) {
            List<String> lines = new ArrayList<>(List.of(part.title()));
            lines.addAll(part.columns());
            part.rows().forEach(row -> lines.add(String.join(" ", row)));
            for (String line : lines) {
                LocalDate day = MADE.matcher(line).find() ? day(line) : null;
                if (day != null) return day;
            }
        }
        return null;
    }

    /** The first German date in a text, with or without a time behind it; null without one. */
    static LocalDate day(String text) {
        return AnalystLists.day(text);
    }

    private static Integer count(String text) {
        Matcher count = COUNT.matcher(text == null ? "" : text.strip().toLowerCase(Locale.ROOT));
        return count.matches() ? Integer.valueOf(count.group(1)) : null;
    }

    private static String currency(String text) {
        if (text.contains("€")) return "EUR";
        Matcher code = CURRENCY.matcher(text);
        return code.find() ? code.group(1) : "";
    }

    private static String label(String text) {
        return text.toLowerCase(Locale.ROOT).replaceAll("[:*]+$", "").strip();
    }

    private static List<String> lower(List<String> columns) {
        return columns.stream().map(column -> column.toLowerCase(Locale.ROOT)).toList();
    }

    private static boolean contains(String text, String... words) {
        for (String word : words) if (text.contains(word)) return true;
        return false;
    }

    /** The column that carries one of the words, the first word counting most; -1 without one. */
    private static int column(List<String> columns, String... words) {
        for (String word : words) {
            for (int i = 0; i < columns.size(); i++) {
                if (columns.get(i).contains(word)) return i;
            }
        }
        return -1;
    }

    private static String cell(List<String> row, int index) {
        return index >= 0 && index < row.size() ? row.get(index) : "";
    }
}
