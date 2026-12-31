package com.aresstack.aitrader.application.watchlist.many;

import com.aresstack.aitrader.domain.Isin;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * Finds the securities in a text that was copied somewhere or read from a file: one per line, several beside each other, or a table
 * from a spreadsheet, another program or this one. Numbers, prices and everything else in it are left alone.
 *
 * <p>In a table the titles of the columns say what is what; without them the content does. In a plain list a line that ends with a
 * colon names the group of the lines below it.
 */
public final class ValueText {
    /** Nobody looks through more than that, and every value is a question to the broker. */
    public static final int MOST = 200;
    /** A table may begin below some lines about its origin. */
    private static final int PREAMBLE = 40;
    private static final char[] SEPARATORS = {'\t', ';', '|', ','};
    private static final Set<String> SUMS = Set.of("summe", "gesamt", "gesamtsumme", "zwischensumme", "total", "sum");

    /**
     * @param values each once, in the order of the text
     * @param beyond how many more there were than {@link #MOST}
     */
    public record Content(List<WrittenValue> values, int beyond) {
        public Content {
            values = List.copyOf(values);
        }
    }

    private enum Column {
        ISIN("isin", "isincode", "isinnummer"),
        WKN("wkn", "wertpapierkennnummer", "wertpapierkennummer", "kennnummer", "wpkn"),
        NUMBER("wknisin", "isinwkn"),
        SYMBOL("symbol", "ticker", "tickersymbol", "kürzel", "kuerzel", "börsenkürzel", "tickerkürzel"),
        GROUP("gruppe", "group", "kategorie", "category"),
        NAME("name", "bezeichnung", "wertpapier", "wertpapierbezeichnung", "wertpapiername", "unternehmen", "unternehmensname", "firma",
                "aktie", "aktien", "titel", "instrument", "basiswert", "company", "companyname", "security", "securityname", "holding", "stock");

        private final Set<String> spellings;

        Column(String... spellings) {
            this.spellings = Set.of(spellings);
        }
    }

    /** What the columns of a table hold, as its titles say. */
    private record Titles(char separator, int size, Map<Column, Integer> columns) {
    }

    private ValueText() {
    }

    /** Files come from spreadsheets and old programs: with a mark at their beginning, in UTF-8, or in the characters of Windows. */
    public static String decode(byte[] content) {
        if (starts(content, 0xEF, 0xBB, 0xBF)) return new String(content, 3, content.length - 3, StandardCharsets.UTF_8);
        if (starts(content, 0xFF, 0xFE)) return new String(content, 2, content.length - 2, StandardCharsets.UTF_16LE);
        if (starts(content, 0xFE, 0xFF)) return new String(content, 2, content.length - 2, StandardCharsets.UTF_16BE);
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(content)).toString();
        } catch (CharacterCodingException other) {
            return new String(content, Charset.forName("windows-1252"));
        }
    }

    private static boolean starts(byte[] content, int... mark) {
        if (content.length < mark.length) return false;
        for (int i = 0; i < mark.length; i++) if ((content[i] & 0xFF) != mark[i]) return false;
        return true;
    }

    public static Content read(String text) {
        List<String> lines = lines(text);
        return once(titled(lines).or(() -> untitled(lines)).orElseGet(() -> listed(lines, ValueLine::read)));
    }

    /**
     * The same for a text that is known to be a list and nothing else: what stands between two commas is a value of its own, also a
     * number behind a name.
     */
    public static Content each(String text) {
        return once(listed(lines(text), ValueLine::each));
    }

    private static List<String> lines(String text) {
        return (text == null ? "" : text).replace("\uFEFF", "").replace('\u00a0', ' ').lines().filter(line -> !line.isBlank()).toList();
    }

    private static Content once(List<WrittenValue> read) {
        List<WrittenValue> once = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (WrittenValue value : read) if (value.known() && seen.add(value.key())) once.add(value);
        return new Content(once.subList(0, Math.min(MOST, once.size())), Math.max(0, once.size() - MOST));
    }

    // ── A table with titles ────────────────────────────────────

    private static Optional<List<WrittenValue>> titled(List<String> lines) {
        Titles titles = null;
        List<WrittenValue> values = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            Titles here = titles == null && i >= PREAMBLE ? null : titles(lines.get(i), i == 0);
            if (here != null && (titles == null || here.separator() == titles.separator())) titles = here;
            else if (titles != null) {
                WrittenValue value = row(ValueLine.cells(lines.get(i), titles.separator()), titles);
                if (value != null) values.add(value);
            } else if (i >= PREAMBLE) {
                break;
            }
        }
        return titles == null ? Optional.empty() : Optional.of(values);
    }

    /** @param first whether a single word can be the title of the only column */
    private static Titles titles(String line, boolean first) {
        Titles best = null;
        for (char separator : SEPARATORS) {
            List<String> cells = ValueLine.cells(line, separator);
            if (cells.size() < 2 && !first || cells.stream().anyMatch(ValueText::says)) continue;
            Map<Column, Integer> columns = new EnumMap<>(Column.class);
            for (int i = 0; i < cells.size(); i++) {
                Column column = column(cells.get(i));
                if (column != null) columns.putIfAbsent(column, i);
            }
            // "Name / WKN", "Name des Wertpapiers": where nothing says it plainly, one of the words does.
            for (int i = 0; i < cells.size() && cells.size() > 1 && !columns.containsKey(Column.NAME); i++) {
                if (!columns.containsValue(i) && ValueLine.words(cells.get(i)).stream().anyMatch(Column.NAME.spellings::contains)) columns.put(Column.NAME, i);
            }
            boolean telling = columns.keySet().stream().anyMatch(column -> column != Column.GROUP);
            if (telling && (best == null || columns.size() > best.columns().size())) best = new Titles(separator, cells.size(), columns);
        }
        return best;
    }

    /** Whether a cell holds something about a security, so that it is no title. */
    private static boolean says(String cell) {
        return Isin.valid(cell) || !cell.isBlank() && cell.strip().chars().noneMatch(Character::isLetter) && cell.strip().chars().anyMatch(Character::isDigit);
    }

    private static Column column(String title) {
        String plain = String.join("", ValueLine.words(title));
        for (Column column : Column.values()) if (column.spellings.contains(plain)) return column;
        return null;
    }

    private static WrittenValue row(List<String> cells, Titles titles) {
        if (cells.size() < 2 && titles.size() > 1) return null;
        String name = cell(cells, titles, Column.NAME), symbol = cell(cells, titles, Column.SYMBOL), group = cell(cells, titles, Column.GROUP);
        if (SUMS.contains(String.join("", ValueLine.words(name)))) return null;
        ValueLine.Piece named = ValueLine.piece(name);
        ValueLine.Piece number = ValueLine.piece(cell(cells, titles, Column.NUMBER));
        String isin = first(valid(cell(cells, titles, Column.ISIN)), number == null ? "" : number.isin(), named == null ? "" : named.isin());
        String wkn = first(cell(cells, titles, Column.WKN), number == null ? "" : number.wkn(), named == null ? "" : named.wkn());
        // What the column for the ISIN holds is worth a look even with a slip in it.
        String unread = isin.isEmpty() ? cell(cells, titles, Column.ISIN) : "";
        String called = first(named == null ? "" : named.name(), name.isEmpty() && symbol.isEmpty() && wkn.isEmpty() ? unread : "");
        WrittenValue value = new WrittenValue(name, isin, wkn, called, first(symbol, named == null ? "" : named.symbol()), group);
        return value.known() ? value : null;
    }

    private static String cell(List<String> cells, Titles titles, Column column) {
        Integer index = titles.columns().get(column);
        String cell = index == null || index >= cells.size() ? "" : cells.get(index);
        return cell.equals("-") || cell.equals("–") ? "" : cell;
    }

    private static String valid(String isin) {
        return Isin.valid(isin) ? isin : "";
    }

    private static String first(String... parts) {
        for (String part : parts) if (!part.isEmpty()) return part;
        return "";
    }

    // ── A table without titles ─────────────────────────────────

    /** Rows of the same width, and at least one column of numbers beside the names: then each row is one security. */
    private static Optional<List<WrittenValue>> untitled(List<String> lines) {
        if (lines.size() < 2) return Optional.empty();
        for (char separator : SEPARATORS) {
            List<List<String>> rows = lines.stream().map(line -> ValueLine.cells(line, separator)).toList();
            int width = rows.getFirst().size();
            if (width < 2 || rows.stream().anyMatch(row -> row.size() != width)) continue;
            List<Integer> texts = new ArrayList<>();
            for (int i = 0; i < width; i++) {
                int index = i;
                if (rows.stream().map(row -> row.get(index)).anyMatch(cell -> ValueLine.named(cell))) texts.add(i);
            }
            if (texts.size() == width && separator != '\t') return Optional.empty();
            return Optional.of(rows.stream().map(row -> untitled(row, texts, rows)).toList());
        }
        return Optional.empty();
    }

    private static WrittenValue untitled(List<String> row, List<Integer> texts, Collection<List<String>> rows) {
        // "AAPL", "Apple Inc.": a column of short signs in front of another one with words holds the tickers.
        boolean signs = texts.size() > 1 && rows.stream().map(each -> each.get(texts.getFirst())).allMatch(ValueLine::sign);
        String symbol = signs ? row.get(texts.getFirst()) : "";
        String name = texts.isEmpty() ? "" : row.get(texts.get(signs ? 1 : 0));
        String isin = "", wkn = "";
        for (String cell : row) {
            ValueLine.Piece piece = ValueLine.piece(cell);
            if (piece == null) continue;
            if (isin.isEmpty()) isin = piece.isin();
            if (wkn.isEmpty() && (piece.name().isEmpty() || cell.equals(name))) wkn = piece.wkn();
        }
        ValueLine.Piece named = ValueLine.piece(name);
        return new WrittenValue(name, isin, wkn, named == null ? "" : named.name(), first(symbol, named == null ? "" : named.symbol()), "");
    }

    // ── A list ─────────────────────────────────────────────────

    private static List<WrittenValue> listed(List<String> lines, Function<String, List<WrittenValue>> reader) {
        List<WrittenValue> values = new ArrayList<>();
        String group = "";
        for (String line : lines) {
            Optional<String> title = ValueLine.title(line);
            if (title.isPresent()) group = title.get();
            else for (WrittenValue value : reader.apply(line)) values.add(value.in(group));
        }
        return values;
    }
}
