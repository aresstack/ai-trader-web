package com.aresstack.aitrader.application.watchlist.many;

import com.aresstack.aitrader.domain.Isin;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** One line of a list: a security with its numbers in any order, or several beside each other. */
final class ValueLine {
    private static final Pattern BULLET = Pattern.compile("^\\s*(?:[-–—*•·▪◦‣>]+|\\(?\\d{1,3}[.)])\\s+");
    private static final Pattern ISIN = Pattern.compile("(?i)(?:\\bISIN\\b[\\s:.]*)?\\b([A-Z]{2}[A-Z0-9]{9}[0-9])\\b");
    private static final Pattern NAMED_WKN = Pattern.compile("(?i)\\bWKN\\b[\\s:.]*([A-Z0-9]{6})\\b");
    /** With at least one digit: six letters in a row are a name. */
    private static final Pattern WKN = Pattern.compile("(?=[A-Z]*[0-9])[A-Z0-9]{6}");
    /** "(NVDA)", "(NASDAQ: NVDA)", "(NVDA:US)". */
    private static final Pattern SIGN_IN_BRACKETS = Pattern.compile("\\((?:[A-Za-z .]+:\\s*)?([A-Z]{1,5}(?:[.-][A-Z]{1,2})?)(?::[A-Z]{2})?\\)");
    private static final Pattern NAMED_SIGN = Pattern.compile("(?i)\\b(?:Kürzel|Symbol|Ticker)\\b[\\s:.]+([A-Z0-9.]{1,8})\\b");
    private static final Pattern SIGN = Pattern.compile("[A-Z0-9]{1,5}(?:[.-][A-Z]{1,2})?");
    private static final String AMOUNT = "[+\\-−±]?\\s*\\d[\\d.,'’]*";
    private static final String UNIT = "(?:%|‰|€|\\$|£|EUR|USD|CHF|GBP|Stk\\.?|Stück|Mio\\.?|Mrd\\.?)";
    /** Prices, changes, quantities, days and dashes. */
    private static final Pattern NUMBER = Pattern.compile("(?i)" + AMOUNT + "(?:\\s*" + UNIT + ")*|" + UNIT + "\\s*" + AMOUNT + "|\\d[\\d.:/-]*\\d|[-–—.]+|n/?a");
    /** What a price list has behind the name: "120,50 € +1,2 %". */
    private static final Pattern PRICES_BEHIND = Pattern.compile("(?i)(?:\\s+" + AMOUNT + "\\s*" + UNIT + "|\\s+[+\\-−]?\\d+[.,]\\d+)+\\s*$");
    /** "Amazon.com, Inc.": behind the comma still the same name. */
    private static final Set<String> LEGAL_FORMS = Set.of("inc", "incorporated", "corp", "corporation", "co", "ltd", "limited", "llc", "lp", "plc", "ag", "se", "sa",
            "nv", "kgaa", "gmbh", "class", "cl", "a", "b", "c", "adr", "ads", "vz", "vorzugsaktien", "vorzüge", "st", "stammaktien", "na");
    /** The address of a page says nothing about a security. */
    private static final Pattern ADDRESS = Pattern.compile("(?i)\\S+://\\S*|www\\.\\S+");
    /** Longer than that nothing is called; it is a sentence. */
    private static final int LONGEST = 70, LONGEST_TITLE = 40;

    /** What one part of a line says about a security. */
    record Piece(String text, String isin, String wkn, String name, String symbol) {
        boolean numbered() {
            return name.isEmpty() && symbol.isEmpty();
        }

        private Piece and(Piece other) {
            return new Piece(name.isEmpty() && !other.name.isEmpty() ? other.text : text, isin.isEmpty() ? other.isin : isin, wkn.isEmpty() ? other.wkn : wkn,
                    name.isEmpty() ? other.name : name, symbol.isEmpty() ? other.symbol : symbol);
        }

        /** Whether the numbers of another part can belong to the same security. */
        private boolean takes(Piece other) {
            if (!isin.isEmpty() && !other.isin.isEmpty() || !wkn.isEmpty() && !other.wkn.isEmpty()) return false;
            String german = Isin.wkn(isin.isEmpty() ? other.isin : isin), number = wkn.isEmpty() ? other.wkn : wkn;
            return german.isEmpty() || number.isEmpty() || german.equals(number);
        }

        private WrittenValue value() {
            return new WrittenValue(text, isin, wkn, name, symbol, "");
        }
    }

    private ValueLine() {
    }

    /** The words of a text in small letters, without anything between them. */
    static List<String> words(String text) {
        List<String> words = new ArrayList<>();
        for (String word : text.toLowerCase(Locale.GERMAN).split("[^\\p{L}\\p{N}]+")) if (!word.isEmpty()) words.add(word);
        return words;
    }

    /** The group a line names for those below it: "Chips:". */
    static Optional<String> title(String line) {
        String text = BULLET.matcher(line).replaceFirst("").strip();
        if (!text.endsWith(":") || text.length() > LONGEST_TITLE || text.length() < 2) return Optional.empty();
        String name = text.substring(0, text.length() - 1).strip();
        return name.isEmpty() || ISIN.matcher(name).find() ? Optional.empty() : Optional.of(name);
    }

    static List<WrittenValue> read(String line) {
        List<Piece> pieces = pieces(line);
        long named = pieces.stream().filter(piece -> !piece.numbered()).count();
        // "723610, Siemens AG, 716460, SAP SE": the number comes first, so what follows is its name.
        boolean numberFirst = named > 0 && pieces.getFirst().numbered() && pieces.stream().filter(Piece::numbered).count() >= named;
        List<WrittenValue> values = new ArrayList<>();
        Piece open = null;
        for (Piece piece : pieces) {
            boolean same = open != null && open.takes(piece) && (piece.numbered() || numberFirst && open.numbered());
            if (!same && open != null) values.add(open.value());
            open = same ? open.and(piece) : piece;
        }
        if (open != null) values.add(open.value());
        return values;
    }

    /** Every part of a line for itself. */
    static List<WrittenValue> each(String line) {
        return pieces(line).stream().map(Piece::value).toList();
    }

    private static List<Piece> pieces(String line) {
        char separator = line.indexOf('\t') >= 0 ? '\t' : line.indexOf(';') >= 0 ? ';' : line.contains(" | ") ? '|' : line.contains(" / ") ? '/' : ',';
        List<String> parts = new ArrayList<>(separator == '/' ? List.of(line.split("\\s+/\\s+")) : cells(line, separator));
        // "NVIDIA, AMD und Intel"
        if (separator == ',' && parts.size() > 1 && parts.getLast().contains(" und ")) {
            String[] last = parts.removeLast().split("\\s+und\\s+", 2);
            parts.add(last[0]);
            parts.add(last[1]);
        }
        List<Piece> pieces = new ArrayList<>();
        for (String listed : parts) {
            String part = BULLET.matcher(listed).replaceFirst("").strip();
            List<String> words = List.of(part.split("\\s+"));
            // "723610 716460": numbers beside each other need no comma.
            if (words.size() > 1 && words.stream().allMatch(ValueLine::code)) {
                words.forEach(word -> pieces.add(piece(word)));
                continue;
            }
            Piece piece = piece(part);
            if (piece == null) continue;
            boolean form = !pieces.isEmpty() && !pieces.getLast().name().isEmpty() && piece.isin().isEmpty() && LEGAL_FORMS.containsAll(words(part));
            if (form) {
                Piece whole = pieces.removeLast();
                pieces.add(new Piece(whole.text() + ", " + part, whole.isin(), whole.wkn(), whole.name() + " " + part, whole.symbol()));
            } else {
                pieces.add(piece);
            }
        }
        return pieces;
    }

    private static boolean code(String word) {
        return WKN.matcher(word).matches() || Isin.valid(word);
    }

    /** A short sign as exchanges give them: "AAPL", "BRK.B". */
    static boolean sign(String cell) {
        return SIGN.matcher(cell).matches() && cell.chars().anyMatch(Character::isLetter);
    }

    /** Whether a cell holds words, not only a number of whatever kind. */
    static boolean named(String cell) {
        Piece piece = piece(cell);
        return piece != null && !piece.numbered();
    }

    /** @return null for a price, a quantity, a day and everything else that is about no security */
    static Piece piece(String part) {
        String text = ADDRESS.matcher(part).replaceAll(" ").strip();
        if (text.isEmpty() || !WKN.matcher(text).matches() && NUMBER.matcher(text).matches()) return null;
        String rest = text, isin = "", wkn = "", symbol = "";
        Matcher numbers = ISIN.matcher(rest);
        while (isin.isEmpty() && numbers.find()) {
            if (!Isin.valid(numbers.group(1))) continue;
            isin = numbers.group(1);
            rest = without(rest, numbers);
        }
        Matcher named = NAMED_WKN.matcher(rest);
        if (named.find()) {
            wkn = named.group(1);
            rest = without(rest, named);
        }
        Matcher sign = NAMED_SIGN.matcher(rest);
        if (!sign.find()) sign = SIGN_IN_BRACKETS.matcher(rest);
        else sign.reset();
        if (sign.find()) {
            symbol = sign.group(1);
            rest = without(rest, sign);
        }
        rest = trimmed(PRICES_BEHIND.matcher(rest).replaceFirst(""));
        if (wkn.isEmpty()) {
            List<String> words = List.of(rest.split("[\\s()]+"));
            // Beside a name the number stands at one of its ends, or in brackets behind it.
            String number = WKN.matcher(words.getLast()).matches() ? words.getLast() : WKN.matcher(words.getFirst()).matches() ? words.getFirst() : "";
            if (!number.isEmpty()) {
                wkn = number;
                int at = number.equals(words.getLast()) ? rest.lastIndexOf(number) : rest.indexOf(number);
                rest = trimmed(rest.substring(0, at) + " " + rest.substring(at + number.length()));
            }
        }
        if (rest.length() > LONGEST) return null;
        if (isin.isEmpty() && wkn.isEmpty() && symbol.isEmpty() && rest.isEmpty()) return null;
        return new Piece(text.length() > LONGEST && !rest.isEmpty() ? rest : text, isin, wkn, rest, symbol);
    }

    private static String without(String text, Matcher found) {
        return text.substring(0, found.start()) + " " + text.substring(found.end());
    }

    /** Without what stood between the name and its numbers. */
    private static String trimmed(String text) {
        return text.replaceAll("\\(\\s*\\)", " ").replaceAll("\\s+", " ").replaceAll("^[\\s,;:|/–—-]+|[\\s,;:|/–—(-]+$", "");
    }

    /** The cells of a line; quotes keep a separator inside, and the comma of a price separates nothing. */
    static List<String> cells(String line, char separator) {
        List<String> cells = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') {
                if (quoted && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    cell.append(c);
                    i++;
                } else {
                    quoted = !quoted;
                }
            } else if (c == separator && !quoted && !(c == ',' && decimal(cell, line, i))) {
                cells.add(plain(cell));
                cell.setLength(0);
            } else {
                cell.append(c);
            }
        }
        cells.add(plain(cell));
        return cells;
    }

    /** "120,50" is one number, "723610,716460" are two. */
    private static boolean decimal(CharSequence before, String line, int comma) {
        int start = before.length();
        while (start > 0 && (Character.isDigit(before.charAt(start - 1)) || before.charAt(start - 1) == '.')) start--;
        if (start == before.length() || start > 0 && Character.isLetter(before.charAt(start - 1))) return false;
        int end = comma + 1;
        while (end < line.length() && Character.isDigit(line.charAt(end))) end++;
        int digits = end - comma - 1;
        return digits > 0 && digits < 5 && (end == line.length() || !Character.isLetter(line.charAt(end)));
    }

    /** Spreadsheets protect numbers and formulas with signs of their own: ="723610", '-A. */
    private static String plain(CharSequence cell) {
        String text = cell.toString().strip();
        if (text.startsWith("=")) text = text.substring(1).strip();
        return text.startsWith("'") ? text.substring(1).strip() : text;
    }
}
