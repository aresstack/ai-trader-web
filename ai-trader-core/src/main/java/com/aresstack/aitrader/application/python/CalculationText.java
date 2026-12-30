package com.aresstack.aitrader.application.python;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * A calculation in words, for a model that sees neither the window nor the charts. It stays short enough to be handed
 * over whole: what is left out is named.
 */
public final class CalculationText {
    /** Characters of an answer; the models' tool results end at 12,000. */
    static final int MOST = 11_000;
    private static final int FIRST_ROWS = 30;
    private static final int LAST_ROWS = 10;
    private static final int COLUMNS = 14;
    private static final int CELL = 80;
    /** Characters of its answer and of what the user clicked, where a result is only what a question is about. */
    private static final int ANSWER = 1_500, CLICKED = 2_500;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    private CalculationText() {
    }

    public static String of(Calculation calculation) {
        PythonReport report = calculation.report();
        String name = "Auswertung " + calculation.number() + " „" + calculation.title() + "“";
        StringBuilder text = new StringBuilder(switch (report.end()) {
            case OK -> name + " ist fertig" + seconds(report) + ". Der Nutzer sieht sie im Fenster Forschungslabor.";
            // Without a line of the script it was not the script: the data it asked for are not there.
            case ERROR -> name + (report.place().isEmpty() ? " bekam nicht die Daten, die sie braucht. Nimm, was es gibt, oder sag dem Nutzer, was fehlt."
                    : " brach mit einem Fehler ab. Verbessere das Skript und lass es noch einmal laufen; die neue Fassung ersetzt diese.");
            case TIME -> name + " brauchte zu lange und wurde beendet. Rechne mit weniger Daten oder weniger Wiederholungen.";
            case MEMORY -> name + " wollte zu viel Speicher und wurde beendet. Rechne mit weniger Daten auf einmal.";
            case STOPPED -> name + " hat der Nutzer angehalten.";
            case BROKEN -> name + " konnte nicht laufen: " + report.error() + " Am Skript liegt es nicht.";
        });
        if (!report.error().isEmpty() && report.end() != PythonReport.End.BROKEN) text.append('\n').append(report.error());
        for (String line : report.place()) text.append('\n').append(line);
        if (!report.ok() && !report.parts().isEmpty()) text.append("\nVorher erschien noch:");
        List<String> tail = new ArrayList<>();
        if (!report.notes().isEmpty()) tail.add("Hinweise der Bibliotheken: " + shorten(String.join(" | ", report.notes()), 1_200));
        if (!report.origins().isEmpty()) tail.add("Daten: " + shorten(String.join("; ", report.origins()), 1_500));
        if (report.cut()) tail.add("Es war mehr, als gezeigt werden kann; ein Teil fehlt.");
        if (report.ok() && report.parts().isEmpty()) tail.add("Das Skript hat nichts gezeigt. Der Wert der letzten Zeile, print(), show() und Diagramme erscheinen.");
        int room = MOST - text.length() - tail.stream().mapToInt(line -> line.length() + 2).sum();
        text.append(parts(report.parts(), room));
        for (String line : tail) text.append("\n\n").append(line);
        return text.toString();
    }

    /**
     * A result the user has a question about: which one it is, its answer in sentences and what was clicked in it. Everything
     * else the advisor can read.
     *
     * @param clicked null for the result as a whole
     */
    public static String asked(Calculation calculation, PythonReport.Part clicked) {
        PythonReport report = calculation.report();
        StringBuilder text = new StringBuilder("Auswertung " + calculation.number() + " im Fenster Forschungslabor, gerechnet am "
                + TIME.format(calculation.at().atZone(ZoneId.systemDefault())) + ": " + calculation.title());
        if (!report.ok()) {
            text.append("\nSie ist nicht fertig geworden: ").append(problem(report));
            for (String line : report.place()) text.append('\n').append(line);
        }
        PythonReport.Part answer = report.parts().stream().filter(PythonReport.Text.class::isInstance).findFirst().orElse(null);
        if (answer != null) text.append("\n\n").append(shorten(part(answer), ANSWER));
        if (clicked != null && clicked != answer) text.append("\n\nAngeklickt hat der Nutzer darin:\n").append(shorten(part(clicked), CLICKED));
        return text.append("\n\nAlles davon, auch das Skript, liefert python_results mit number=").append(calculation.number()).append('.').toString();
    }

    /** Why a script did not get to its end, in a sentence for the user. */
    public static String problem(PythonReport report) {
        return switch (report.end()) {
            case TIME -> "Das Skript rechnete zu lange und wurde beendet.";
            case MEMORY -> "Das Skript wollte zu viel Speicher und wurde beendet.";
            case STOPPED -> "Angehalten.";
            case ERROR, BROKEN, OK -> report.error();
        };
    }

    private static String part(PythonReport.Part part) {
        return switch (part) {
            case PythonReport.Text printed -> printed.text().strip();
            case PythonReport.Table table -> table(table);
            case PythonReport.Picture picture -> "[Diagramm" + (picture.title().isEmpty() ? "" : " „" + picture.title() + "“") + "]\n" + picture.about();
        };
    }

    private static String parts(List<PythonReport.Part> parts, int room) {
        StringBuilder text = new StringBuilder();
        for (int index = 0; index < parts.size(); index++) {
            String part = "\n\n" + part(parts.get(index));
            if (text.length() + part.length() > room) {
                text.append(part, 0, Math.max(0, Math.min(part.length(), room - text.length() - 200)));
                int left = parts.size() - index - 1;
                text.append(" …\n(Hier gekürzt").append(left > 0 ? ", " + left + (left == 1 ? " weiteres Teil fehlt" : " weitere Teile fehlen") : "")
                        .append("; der Nutzer sieht alles. Für mehr Zahlen gib gezielt weniger aus.)");
                break;
            }
            text.append(part);
        }
        return text.toString();
    }

    private static String table(PythonReport.Table table) {
        int rows = table.rows().size() + table.moreRows(), columns = Math.min(table.columns().size(), COLUMNS);
        StringBuilder text = new StringBuilder("[Tabelle" + (table.title().isEmpty() ? "" : " „" + table.title() + "“") + ", " + rows
                + (rows == 1 ? " Zeile" : " Zeilen") + "]");
        text.append('\n').append(table.columns().stream().limit(columns).map(PythonReport.Column::name).collect(Collectors.joining(" | ")));
        int left = table.columns().size() - columns + table.moreColumns();
        if (left > 0) text.append(" | … ").append(left).append(left == 1 ? " weitere Spalte" : " weitere Spalten");
        List<List<Object>> all = table.rows();
        boolean whole = all.size() <= FIRST_ROWS + LAST_ROWS;
        for (int row = 0; row < all.size(); row++) {
            if (!whole && row == FIRST_ROWS) {
                text.append("\n… ").append(rows - FIRST_ROWS - LAST_ROWS).append(" Zeilen dazwischen …");
                row = all.size() - LAST_ROWS;
            }
            List<String> cells = new ArrayList<>();
            for (int column = 0; column < columns; column++) cells.add(cell(all.get(row).get(column), table.columns().get(column).digits()));
            text.append('\n').append(String.join(" | ", cells));
        }
        if (table.moreRows() > 0) text.append("\n… danach noch ").append(table.moreRows()).append(" Zeilen, die nicht angezeigt werden");
        return text.toString();
    }

    private static String cell(Object value, int digits) {
        return shorten(CellText.of(value, digits, false).replace('\n', ' '), CELL);
    }

    private static String seconds(PythonReport report) {
        return report.seconds() < 0.1 ? "" : String.format(Locale.GERMANY, " (%.1f Sekunden)", report.seconds());
    }

    private static String shorten(String text, int most) {
        return text.length() <= most ? text : text.substring(0, most) + " …";
    }
}
