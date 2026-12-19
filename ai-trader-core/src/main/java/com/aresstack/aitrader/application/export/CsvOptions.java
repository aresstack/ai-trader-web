package com.aresstack.aitrader.application.export;

/**
 * How a table is written as CSV.
 *
 * @param delimiter    field separator, e.g. {@code ;} for German spreadsheets, {@code ,} or a tab
 * @param header       write the column titles as the first line
 * @param decimalComma write plain decimal numbers with a comma instead of a point
 */
public record CsvOptions(char delimiter, boolean header, boolean decimalComma) {
    public CsvOptions {
        if (delimiter == '"' || delimiter == '\r' || delimiter == '\n' || delimiter == '\'') {
            throw new IllegalArgumentException("Unsupported CSV delimiter: " + delimiter);
        }
    }

    /** Semicolon, header and decimal comma: opens directly in a German spreadsheet application. */
    public static CsvOptions german() {
        return new CsvOptions(';', true, true);
    }

    /** Comma, header and decimal point as in RFC 4180. */
    public static CsvOptions international() {
        return new CsvOptions(',', true, false);
    }
}
