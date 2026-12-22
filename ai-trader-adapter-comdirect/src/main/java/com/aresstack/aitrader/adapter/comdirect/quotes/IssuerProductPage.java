package com.aresstack.aitrader.adapter.comdirect.quotes;

import org.jsoup.Jsoup;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a Morgan Stanley product page states about the product's underlying: the issuer's
 * indication with its time, the day's range and the previous close. The page is read as running
 * text, by its German labels, so a change of its markup does not break the reading; a change of
 * its wording makes the reading empty instead of wrong.
 *
 * @param price        the underlying's indication from the block "Basiswert info"
 * @param asOf         "Letzte Aktualisierung Kursindikation", else the time next to the indication
 * @param dayLow       "Tagestief" of the underlying; {@code null} when not stated
 * @param dayHigh      "Tageshoch" of the underlying; {@code null} when not stated
 * @param previousClose "Schlusskurs letzter Handelstag"; {@code null} when not stated
 * @param underlying   name of the underlying as the page states it
 */
record IssuerProductPage(BigDecimal price, String currency, Instant asOf, BigDecimal dayLow, BigDecimal dayHigh,
                         BigDecimal previousClose, String underlying) {
    /** The site states its times in German local time. */
    static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private static final String NUMBER = "(\\d{1,3}(?:\\.\\d{3})*(?:,\\d+)?|\\d+(?:,\\d+)?)";
    private static final String MONEY = NUMBER + "\\s*([A-Z]{3})\\b";
    private static final String TIME = "(\\d{2}\\.\\d{2}\\.\\d{4}\\s+\\d{2}:\\d{2}:\\d{2})";
    /**
     * The value must stand in the indication field itself, right behind its label: nothing but
     * punctuation may lie between them. A field without a value ("–") therefore reads as empty
     * instead of reaching on into the product data, where the strike is an amount in the same currency.
     */
    private static final Pattern INDICATION = Pattern.compile("Basiswert\\s+info\\b[^\\p{L}\\p{N}]{0,10}" + MONEY
            + "(?:[^\\p{L}]{0,40}?" + TIME + ")?");
    private static final Pattern UPDATED = Pattern.compile("Letzte\\s+Aktualisierung\\s+Kursindikation\\W{0,5}" + TIME);
    private static final Pattern RANGE_BLOCK = Pattern.compile("Tageshoch\\W{0,5}" + MONEY + "\\W{0,5}Tagestief\\W{0,5}" + MONEY
            + "\\W{0,5}Schlusskurs\\s+letzter\\s+Handelstag\\W{0,5}" + MONEY);
    private static final Pattern NAME = Pattern.compile("Kursdaten\\s+Basiswert\\s+(.{2,80}?)\\s+Tageshoch");
    private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss");

    /** Reads the page; empty when it carries no underlying indication with a time. */
    static Optional<IssuerProductPage> parse(String html) {
        if (html == null || html.isBlank()) return Optional.empty();
        String text = Jsoup.parse(html).text().replace('\u00a0', ' ');
        Matcher indication = INDICATION.matcher(text);
        if (!indication.find()) return Optional.empty();
        BigDecimal price = number(indication.group(1));
        String currency = indication.group(2);
        Matcher updated = UPDATED.matcher(text);
        Instant asOf = updated.find() ? time(updated.group(1)) : time(indication.group(3));
        if (price == null || price.signum() <= 0 || asOf == null) return Optional.empty();
        BigDecimal low = null;
        BigDecimal high = null;
        BigDecimal close = null;
        // The product has a day range of its own; the underlying's is the one in the price's currency followed by the previous close.
        Matcher range = RANGE_BLOCK.matcher(text);
        while (range.find()) {
            if (!currency.equals(range.group(2)) || !currency.equals(range.group(4)) || !currency.equals(range.group(6))) continue;
            high = number(range.group(1));
            low = number(range.group(3));
            close = number(range.group(5));
            break;
        }
        Matcher name = NAME.matcher(text);
        return Optional.of(new IssuerProductPage(price, currency, asOf, low, high, close, name.find() ? name.group(1).strip() : ""));
    }

    /**
     * Whether the indication fits the rest of the page: inside the day's range where one is
     * stated, with a small margin because range and indication are updated separately.
     */
    boolean consistent() {
        if (dayLow == null || dayHigh == null || dayLow.signum() <= 0 || dayHigh.compareTo(dayLow) < 0) return true;
        BigDecimal margin = new BigDecimal("0.02");
        return price.compareTo(dayLow.multiply(BigDecimal.ONE.subtract(margin))) >= 0
                && price.compareTo(dayHigh.multiply(BigDecimal.ONE.add(margin))) <= 0;
    }

    private static BigDecimal number(String german) {
        if (german == null) return null;
        try {
            return new BigDecimal(german.replace(".", "").replace(',', '.'));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Instant time(String text) {
        if (text == null) return null;
        try {
            return LocalDateTime.parse(text.replaceAll("\\s+", " "), FORMAT).atZone(ZONE).toInstant();
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
