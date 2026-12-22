package com.aresstack.aitrader.adapter.comdirect.etf;

import com.aresstack.aitrader.domain.research.etf.EtfProduct;
import com.aresstack.aitrader.domain.trading.Money;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads label and value pairs from a fund page and understands the values. Labels are matched
 * by their wording, not by their place on the page, so a changed layout costs single values
 * instead of the whole reading; what is not recognised stays unknown.
 */
final class EtfPageText {
    private static final Pattern NUMBER = Pattern.compile("([+-]?)\\s*(\\d{1,3}(?:\\.\\d{3})+(?:,\\d+)?|\\d+(?:,\\d+)?)");
    private static final Pattern CURRENCY = Pattern.compile("\\b([A-Z]{3})\\b");
    static final List<String> CHARGES = List.of("laufende kosten", "gesamtkostenquote", "ter", "total expense ratio", "verwaltungsgebühr");
    static final List<String> VOLUME = List.of("fondsvolumen", "fondsvermögen", "fondsgröße");
    static final List<String> DISTRIBUTION = List.of("ertragsverwendung", "ausschüttungsart", "ausschüttung", "ertragsverwendungsart");
    static final List<String> REPLICATION = List.of("replikationsmethode", "replikationsart", "replikation", "abbildungsart", "indexabbildung", "nachbildung");
    static final List<String> BENCHMARK = List.of("benchmark", "vergleichsindex", "referenzindex", "index", "basiswert");
    static final List<String> PROVIDER = List.of("fondsgesellschaft", "kapitalverwaltungsgesellschaft", "kvg", "emittent", "anbieter", "gesellschaft");
    static final List<String> FUND_CURRENCY = List.of("fondswährung", "währung");
    static final List<String> DOMICILE = List.of("fondsdomizil", "auflageland", "domizil");
    static final List<String> UCITS = List.of("ucits", "ogaw", "ucits-konform", "ogaw-konform");

    private EtfPageText() {
    }

    static String clean(String text) {
        return text == null ? "" : text.replace('\u00a0', ' ').replaceAll("\\s+", " ").strip();
    }

    private static String label(String text) {
        return clean(text).replaceAll("[:*¹²³]+$", "").strip().toLowerCase(Locale.GERMAN);
    }

    /**
     * Every label with its value in page order: two-cell table rows and definition lists. Cells
     * that carry their label in {@code data-label} belong to lists of several products and are
     * left out, so a list of related funds never passes for the page's own master data. The first
     * value of a label wins.
     */
    static Map<String, String> pairs(Element root) {
        Map<String, String> pairs = new LinkedHashMap<>();
        for (Element row : root.select("tr")) {
            List<Element> cells = row.children().stream().filter(cell -> cell.tagName().equals("th") || cell.tagName().equals("td")).toList();
            if (cells.size() == 2 && !cells.get(1).hasAttr("data-label")) put(pairs, cells.get(0).text(), cells.get(1).text());
        }
        for (Element term : root.select("dt")) {
            Element value = term.nextElementSibling();
            if (value != null && value.tagName().equals("dd")) put(pairs, term.text(), value.text());
        }
        return pairs;
    }

    private static void put(Map<String, String> pairs, String label, String value) {
        String key = label(label);
        String text = clean(value);
        if (key.isEmpty() || key.length() > 60 || text.isEmpty() || text.equals("--") || text.equals("-") || text.equalsIgnoreCase("k.A.")
                || text.equalsIgnoreCase("n.a.")) {
            return;
        }
        pairs.putIfAbsent(key, text);
    }

    /** The value of the first alias that is a label; an alias also matches a label that starts with it, e.g. "laufende kosten (ter)". */
    static Optional<String> value(Map<String, String> pairs, List<String> aliases) {
        for (String alias : aliases) {
            String exact = pairs.get(alias);
            if (exact != null) return Optional.of(exact);
        }
        for (String alias : aliases) {
            for (Map.Entry<String, String> pair : pairs.entrySet()) {
                String key = pair.getKey();
                if (key.startsWith(alias + " ") || key.startsWith(alias + "(") || key.endsWith("(" + alias + ")")) return Optional.of(pair.getValue());
            }
        }
        return Optional.empty();
    }

    /** "0,20 %" or "0,20% p.a." as 0.20; empty for anything that is no plausible yearly percentage. */
    static BigDecimal percent(String text) {
        if (text == null || !text.contains("%")) return null;
        Matcher matcher = NUMBER.matcher(text);
        if (!matcher.find()) return null;
        BigDecimal value = number(matcher);
        return value.signum() < 0 || value.compareTo(BigDecimal.TEN) > 0 ? null : value;
    }

    /** "71.234,56 Mio. EUR", "71,2 Mrd. USD" or "EUR 512,3 Mio." as an amount with its currency; empty without a currency. */
    static Money amount(String text) {
        if (text == null) return null;
        Matcher matcher = NUMBER.matcher(text);
        if (!matcher.find()) return null;
        BigDecimal value = number(matcher);
        String rest = text.toLowerCase(Locale.GERMAN);
        if (rest.contains("mrd") || rest.contains("milliard")) value = value.movePointRight(9);
        else if (rest.contains("mio") || rest.contains("million")) value = value.movePointRight(6);
        else if (rest.contains("tsd") || rest.contains("tausend")) value = value.movePointRight(3);
        Matcher currency = CURRENCY.matcher(text.replace("Mio", "").replace("Mrd", "").replace("Tsd", ""));
        String unit = currency.find() ? currency.group(1) : text.contains("€") ? "EUR" : text.contains("$") ? "USD" : "";
        return unit.isEmpty() || value.signum() <= 0 ? null : new Money(value.stripTrailingZeros().scale() < 0 ? value.setScale(0) : value, unit);
    }

    private static BigDecimal number(Matcher matcher) {
        BigDecimal value = new BigDecimal(matcher.group(2).replace(".", "").replace(',', '.'));
        return matcher.group(1).equals("-") ? value.negate() : value;
    }

    static String currency(String text) {
        if (text == null) return "";
        Matcher matcher = CURRENCY.matcher(text.toUpperCase(Locale.ROOT));
        if (matcher.find()) return matcher.group(1);
        String lower = text.toLowerCase(Locale.GERMAN);
        return lower.contains("euro") ? "EUR" : lower.contains("dollar") ? "USD" : "";
    }

    static EtfProduct.Distribution distribution(String text) {
        String lower = text == null ? "" : text.toLowerCase(Locale.GERMAN);
        if (lower.contains("thesaur") || lower.contains("accumul")) return EtfProduct.Distribution.ACCUMULATING;
        if (lower.contains("aussch") || lower.contains("distribut")) return EtfProduct.Distribution.DISTRIBUTING;
        return EtfProduct.Distribution.UNKNOWN;
    }

    static EtfProduct.Replication replication(String text) {
        String lower = text == null ? "" : text.toLowerCase(Locale.GERMAN);
        if (lower.contains("synth") || lower.contains("swap")) return EtfProduct.Replication.SYNTHETIC;
        if (lower.contains("sampling") || lower.contains("optimier") || lower.contains("repräsentativ")) return EtfProduct.Replication.SAMPLING;
        if (lower.contains("physisch") || lower.contains("vollständig") || lower.contains("voll repliz") || lower.contains("physical")) {
            return EtfProduct.Replication.PHYSICAL;
        }
        return EtfProduct.Replication.UNKNOWN;
    }

    static EtfProduct.Ucits ucits(String text) {
        String lower = text == null ? "" : text.toLowerCase(Locale.GERMAN).strip();
        // A denial is read first: "nicht konform" contains the word that would otherwise count as a yes.
        if (lower.startsWith("nein") || lower.equals("no") || lower.matches(".*\\b(nicht|kein|keine|non)\\b.*")) return EtfProduct.Ucits.NO;
        if (lower.startsWith("ja") || lower.equals("yes") || lower.contains("konform")) return EtfProduct.Ucits.YES;
        return EtfProduct.Ucits.UNKNOWN;
    }

    /** The page's own heading for the fund. */
    static String heading(Document document) {
        Element heading = document.selectFirst("h1");
        return heading == null ? "" : clean(heading.text());
    }
}
