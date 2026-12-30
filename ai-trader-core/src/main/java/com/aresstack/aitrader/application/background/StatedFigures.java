package com.aresstack.aitrader.application.background;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The figures that stand in a material, so that what a language model made of it can be checked: a sentence with a price, a
 * day or a rate that does not stand there was invented and is not shown. A figure may be rounded when the sentence says so
 * ("rund 740 $"), and it may be written the German or the English way.
 */
public final class StatedFigures {
    private static final Pattern FIGURE = Pattern.compile("(?<![\\d.,])\\d+(?:[.,]\\d+)*");
    private static final Pattern GERMAN_THOUSANDS = Pattern.compile("\\d{1,3}(?:\\.\\d{3})+(?:,\\d+)?");
    private static final Pattern ENGLISH_THOUSANDS = Pattern.compile("\\d{1,3}(?:,\\d{3})+(?:\\.\\d+)?");
    /** "26.02.2026" and "26.2.", of which only the day and the month count. */
    private static final Pattern DAY = Pattern.compile("0?(\\d{1,2})\\.0?(\\d{1,2})(?:\\.(?:\\d{4}|\\d{2}))?");
    private static final Pattern ROUGHLY = Pattern.compile("(?:rund|etwa|gut|knapp|fast|ca\\.|circa|ungefähr|über|unter)\\s+(?:[−-]|\\+)?$", Pattern.CASE_INSENSITIVE);

    private final Set<BigDecimal> stated = new HashSet<>();
    private final Set<String> days = new HashSet<>();

    private StatedFigures(String material) {
        Matcher found = FIGURE.matcher(material);
        while (found.find()) {
            stated.addAll(readings(found.group()));
            Matcher day = DAY.matcher(found.group());
            if (!day.matches()) continue;
            days.add(day.group(1) + "." + day.group(2));
            // "26. Februar" says the same.
            stated.add(number(day.group(1)));
        }
    }

    public static StatedFigures of(String material) {
        return new StatedFigures(material == null ? "" : material);
    }

    /** Whether every figure of the sentence stands in the material; a sentence without any figure always passes. */
    public boolean cover(String sentence) {
        Matcher found = FIGURE.matcher(sentence);
        while (found.find()) {
            Matcher day = DAY.matcher(found.group());
            if (day.matches() && days.contains(day.group(1) + "." + day.group(2))) continue;
            List<BigDecimal> readings = readings(found.group());
            boolean rounded = ROUGHLY.matcher(sentence.substring(0, found.start())).find();
            if (readings.stream().noneMatch(figure -> stated.contains(figure) || rounded && roughly(figure))) return false;
        }
        return true;
    }

    /** Whether a stated figure becomes this one when it is rounded to as many places as this one has. */
    private boolean roughly(BigDecimal figure) {
        BigDecimal half = BigDecimal.ONE.movePointLeft(figure.scale()).divide(BigDecimal.valueOf(2), 6, RoundingMode.HALF_UP);
        return stated.stream().anyMatch(one -> one.subtract(figure).abs().compareTo(half) <= 0);
    }

    /** What the figure may mean: "1.239" is a thousand and more in a German text and a little over one in an English one. */
    private static List<BigDecimal> readings(String figure) {
        List<BigDecimal> readings = new ArrayList<>();
        if (GERMAN_THOUSANDS.matcher(figure).matches()) readings.add(number(figure.replace(".", "").replace(',', '.')));
        if (ENGLISH_THOUSANDS.matcher(figure).matches()) readings.add(number(figure.replace(",", "")));
        String plain = figure.replace(',', '.');
        if (plain.indexOf('.') == plain.lastIndexOf('.')) readings.add(number(plain));
        // Several parts that are no thousands are a date or a time, each part on its own.
        else if (readings.isEmpty()) for (String part : plain.split("\\.")) readings.add(number(part));
        return readings;
    }

    private static BigDecimal number(String plain) {
        BigDecimal number = new BigDecimal(plain).stripTrailingZeros();
        // Zero is written in many ways, and all of them are the same figure.
        return number.signum() == 0 ? BigDecimal.ZERO : number;
    }
}
