package com.aresstack.aitrader.application.python;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * What a script brought out.
 *
 * @param end     how it ended
 * @param error   what went wrong, empty when nothing did
 * @param place   the lines of the script that led there
 * @param parts   what it showed, in the order in which it appeared; also what came before an error
 * @param notes   warnings of the libraries
 * @param origins where its data come from, one line each
 * @param seconds how long it calculated, without waiting for data
 * @param cut     whether something was left out because there was too much of it
 */
public record PythonReport(End end, String error, List<String> place, List<Part> parts, List<String> notes,
                           List<String> origins, double seconds, boolean cut) {
    public enum End {
        OK,
        /** The script made a mistake. */
        ERROR,
        /** It took longer than allowed. */
        TIME,
        /** It wanted more memory than allowed. */
        MEMORY,
        /** The user stopped it. */
        STOPPED,
        /** Not the script's fault: the room could not run it. */
        BROKEN
    }

    public PythonReport {
        Objects.requireNonNull(end, "end");
        error = error == null ? "" : error;
        place = List.copyOf(place);
        parts = List.copyOf(parts);
        notes = List.copyOf(notes);
        origins = List.copyOf(origins);
    }

    /** The room could not run the script. */
    public static PythonReport broken(String reason) {
        return new PythonReport(End.BROKEN, reason, List.of(), List.of(), List.of(), List.of(), 0, false);
    }

    public boolean ok() {
        return end == End.OK;
    }

    /** One thing the script showed. */
    public sealed interface Part permits Text, Table, Picture {
    }

    /** Printed text. */
    public record Text(String text) implements Part {
        public Text {
            Objects.requireNonNull(text, "text");
        }
    }

    public enum Kind { NUMBER, TIME, FLAG, TEXT }

    /** @param digits decimals that make sense for this column's numbers */
    public record Column(String name, Kind kind, int digits) {
        public Column {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(kind, "kind");
        }
    }

    /**
     * @param rows        the entries row by row: number, text, flag or null; times are written out
     * @param index       how many of the first columns name the row
     * @param moreRows    rows that were left out
     * @param moreColumns columns that were left out
     */
    public record Table(String title, List<Column> columns, List<List<Object>> rows, int index, int moreRows,
                        int moreColumns) implements Part {
        public Table {
            title = title == null ? "" : title;
            columns = List.copyOf(columns);
            List<List<Object>> copy = new ArrayList<>(rows.size());
            for (List<Object> row : rows) copy.add(Collections.unmodifiableList(new ArrayList<>(row)));
            rows = Collections.unmodifiableList(copy);
        }
    }

    /**
     * A chart.
     *
     * @param about what it shows in words and numbers, for a reader who does not see it
     */
    public record Picture(String title, String about, byte[] png) implements Part {
        public Picture {
            title = title == null ? "" : title;
            about = about == null ? "" : about;
            Objects.requireNonNull(png, "png");
        }
    }
}
