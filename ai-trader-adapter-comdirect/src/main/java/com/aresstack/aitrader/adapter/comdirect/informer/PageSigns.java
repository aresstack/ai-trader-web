package com.aresstack.aitrader.adapter.comdirect.informer;

import com.aresstack.aitrader.application.company.AnalystLists;
import org.jsoup.nodes.Attribute;
import org.jsoup.nodes.Element;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the arrows and dots a page shows instead of words: from the names of their classes, pictures and symbols.
 * Nobody promises how a page names them, so everything that is not one clear direction stays empty, and the names
 * can be written into the log for the next version.
 */
final class PageSigns {
    private static final Pattern COLUMN = Pattern.compile("\\b(trend|tendenz|signal)", Pattern.CASE_INSENSITIVE);
    private static final Set<String> ARROW = Set.of("arrow", "pfeil", "trend", "tendenz", "caret", "triangle", "dreieck");
    private static final Set<String> UP = Set.of("up", "upward", "upwards", "hoch", "oben", "aufwärts", "aufwaerts", "steigend", "steigt", "positiv", "positive", "pos", "plus",
            "kaufen", "kauf", "buy", "grün", "gruen", "green", "rising", "rise", "bullish", "north");
    private static final Set<String> DOWN = Set.of("down", "downward", "downwards", "runter", "unten", "abwärts", "abwaerts", "fallend", "fällt", "faellt", "negativ", "negative",
            "neg", "minus", "verkaufen", "verkauf", "sell", "rot", "red", "falling", "fall", "bearish", "south");
    private static final Set<String> LEVEL = Set.of("neutral", "gleich", "gleichbleibend", "seitwärts", "seitwaerts", "sideways", "side", "unverändert", "unveraendert",
            "unchanged", "halten", "hold", "equal", "even", "steady", "flat", "gelb", "yellow", "konstant");
    /** Only an arrow's side is a direction; a cell may be aligned to the right as well. */
    private static final Set<String> SIDE = Set.of("right", "rechts", "east");
    private static final Pattern FILE = Pattern.compile("([^/?#()'\"]+?)(?:\\.[a-z0-9]{2,5})?(?:[?#].*)?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern BACKGROUND = Pattern.compile("url\\(\\s*['\"]?([^)'\"]+)");

    private enum Way { UP, LEVEL, DOWN }

    private PageSigns() {
    }

    /** True for a column whose cells show a direction. */
    static boolean column(String head) {
        return COLUMN.matcher(head).find();
    }

    /** The direction a cell shows as one of the signs of {@link AnalystLists}; the cell's own words when it shows none. */
    static String sign(Element cell) {
        String text = InformerHtml.text(cell);
        if (!text.isEmpty()) {
            if (text.matches("[▲△↑⬆↗⇧]")) return AnalystLists.UP;
            if (text.matches("[▼▽↓⬇↘⇩]")) return AnalystLists.DOWN;
            if (text.matches("[►▶→➔➡⇨=]")) return AnalystLists.LEVEL;
            return text;
        }
        // An arrow says more than its colour, and what lies in the cell more than the cell itself.
        EnumSet<Way> arrows = EnumSet.noneOf(Way.class);
        EnumSet<Way> others = EnumSet.noneOf(Way.class);
        for (Element element : cell.select("*")) {
            for (String mark : marks(element)) {
                Set<String> words = words(mark);
                boolean arrow = words.stream().anyMatch(ARROW::contains);
                Way way = way(words, arrow);
                if (way != null) (arrow ? arrows : others).add(way);
            }
        }
        EnumSet<Way> found = arrows.isEmpty() ? others : arrows;
        if (found.size() != 1) return "";
        return switch (found.iterator().next()) {
            case UP -> AnalystLists.UP;
            case LEVEL -> AnalystLists.LEVEL;
            case DOWN -> AnalystLists.DOWN;
        };
    }

    private static Way way(Set<String> words, boolean arrow) {
        boolean up = words.stream().anyMatch(UP::contains);
        boolean down = words.stream().anyMatch(DOWN::contains);
        if (up && down) return null;
        if (up) return Way.UP;
        if (down) return Way.DOWN;
        return words.stream().anyMatch(LEVEL::contains) || arrow && words.stream().anyMatch(SIDE::contains) ? Way.LEVEL : null;
    }

    /** "icon-arrowUp--green" as arrow, up, green, icon. */
    private static Set<String> words(String mark) {
        Set<String> words = new LinkedHashSet<>();
        for (String word : mark.replaceAll("(?<=\\p{Ll})(?=\\p{Lu})", " ").toLowerCase(Locale.GERMAN).split("[^\\p{L}]+")) if (!word.isEmpty()) words.add(word);
        return words;
    }

    /** What an element is called: its classes, its picture or symbol and the words meant for screen readers. */
    private static List<String> marks(Element element) {
        List<String> marks = new ArrayList<>(element.classNames());
        for (Attribute attribute : element.attributes()) {
            String value = attribute.getValue().strip();
            switch (attribute.getKey().toLowerCase(Locale.ROOT)) {
                case "src", "data-src" -> marks.add(file(value));
                // A symbol is named behind the hash of a shared file.
                case "href", "xlink:href" -> {
                    if (element.tagName().equals("use") || element.tagName().equals("image")) marks.add(value.contains("#") ? value.substring(value.lastIndexOf('#') + 1) : file(value));
                }
                case "alt", "title", "aria-label" -> marks.add(value);
                case "style" -> {
                    Matcher picture = BACKGROUND.matcher(value);
                    if (picture.find()) marks.add(file(picture.group(1)));
                }
                default -> {
                    if (attribute.getKey().startsWith("data-") && value.matches("[\\p{L}_-]{2,30}")) marks.add(value);
                }
            }
        }
        marks.removeIf(String::isBlank);
        return marks;
    }

    private static String file(String address) {
        if (address.startsWith("data:")) return "";
        Matcher name = FILE.matcher(address);
        return name.find() ? name.group(1) : "";
    }

    /** How the signs of a table's direction column are named and how often each occurs, for the log. */
    static List<String> describe(Element table) {
        List<String> columns = InformerHtml.section(table).columns();
        int index = -1;
        for (int i = 0; i < columns.size() && index < 0; i++) if (column(columns.get(i))) index = i;
        if (index < 0) return List.of();
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Element row : table.select("tr")) {
            List<Element> cells = row.select("> th, > td").stream().filter(cell -> !cell.hasClass("table__column-mobile-toggle") && !cell.hasClass("hidden-all")).toList();
            if (index >= cells.size() || row.closest("thead") != null) continue;
            Element cell = cells.get(index);
            List<String> names = new ArrayList<>();
            for (Element element : cell.children().select("*")) {
                if (names.size() < 4) names.add(element.tagName() + (marks(element).isEmpty() ? "" : "[" + String.join(" ", marks(element)) + "]"));
            }
            if (names.isEmpty()) names.add(marks(cell).isEmpty() ? "leer" : "Zelle[" + String.join(" ", marks(cell)) + "]");
            String sign = sign(cell);
            String name = String.join(" ", names).replaceAll("\\d{5,}", "…");
            counts.merge((name.length() > 140 ? name.substring(0, 140) + "…" : name) + " = " + (sign.isEmpty() ? "nicht erkannt" : sign), 1, Integer::sum);
        }
        return counts.entrySet().stream().limit(6).map(entry -> entry.getValue() + "× " + entry.getKey()).toList();
    }
}
