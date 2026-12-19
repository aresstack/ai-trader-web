package com.aresstack.aitrader.application.export;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.util.regex.Pattern;

/**
 * Write a {@link CsvTable} as RFC 4180 CSV with CRLF line ends.
 *
 * <p>Fields with the delimiter, quotes, line breaks or surrounding blanks are quoted. Text that a
 * spreadsheet would run as a formula ({@code = + - @}, tab or carriage return at the start) is
 * prefixed with an apostrophe, unless it is a number such as {@code -1.5} or {@code +1,23}. Plain decimal
 * numbers switch to a decimal comma when the options ask for it.
 */
public final class CsvWriter {
    private static final Pattern PLAIN_NUMBER = Pattern.compile("[+-]?\\d+(\\.\\d+)?");
    /** Signed digits with grouping or decimal marks, e.g. {@code +1,23} or {@code -18.234,5}: never a formula. */
    private static final Pattern NUMERIC = Pattern.compile("[+-]?[\\d.,]*\\d[\\d.,]*%?");
    private static final String LINE_END = "\r\n";

    private CsvWriter() {
    }

    public static String write(CsvTable table, CsvOptions options) {
        StringBuilder out = new StringBuilder();
        append(out, table, options);
        return out.toString();
    }

    public static void write(CsvTable table, CsvOptions options, Writer target) {
        try {
            target.write(write(table, options));
            target.flush();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void append(StringBuilder out, CsvTable table, CsvOptions options) {
        int columns = table.headers().size();
        if (options.header()) line(out, columns, table.headers()::get, options);
        for (int row = 0; row < table.rows().size(); row++) {
            int index = row;
            line(out, columns, column -> table.value(index, column), options);
        }
    }

    private static void line(StringBuilder out, int columns, java.util.function.IntFunction<String> value,
                             CsvOptions options) {
        for (int column = 0; column < columns; column++) {
            if (column > 0) out.append(options.delimiter());
            out.append(field(value.apply(column), options));
        }
        out.append(LINE_END);
    }

    /** One field, neutralised against formula injection and quoted where needed. */
    static String field(String raw, CsvOptions options) {
        if (raw == null || raw.isEmpty()) return "";
        String value = raw;
        boolean number = PLAIN_NUMBER.matcher(value).matches();
        if (number && options.decimalComma()) value = value.replace('.', ',');
        if (!number && startsLikeFormula(value) && !NUMERIC.matcher(value).matches()) value = "'" + value;
        boolean quote = value.indexOf(options.delimiter()) >= 0 || value.indexOf('"') >= 0
                || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0
                || Character.isWhitespace(value.charAt(0)) || Character.isWhitespace(value.charAt(value.length() - 1));
        if (!quote) return value;
        return '"' + value.replace("\"", "\"\"") + '"';
    }

    private static boolean startsLikeFormula(String value) {
        char first = value.charAt(0);
        return first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r';
    }
}
