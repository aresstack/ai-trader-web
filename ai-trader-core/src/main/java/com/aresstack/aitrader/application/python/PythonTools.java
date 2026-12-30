package com.aresstack.aitrader.application.python;

import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.ToolTopic;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * The tools a research advisor calculates with. It writes Python as a data scientist does; what its script shows
 * stands in the laboratory's window, and the advisor gets it in words.
 */
public final class PythonTools {
    /** Under this name the calculations of an advisor are kept. */
    public static final String ADVISOR = "Berater";
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");
    private static final Pattern FENCE = Pattern.compile("^```\\w*\\s*\\n(.*?)\\n?```$", Pattern.DOTALL);
    private static final int LISTED = 30;
    private static final int SCRIPT = 5_000;

    private PythonTools() {
    }

    /** @param show brings the laboratory's window on screen; called before a script starts */
    public static void register(DeskToolbox toolbox, Calculations calculations, Runnable show) {
        toolbox.topic(ToolTopic.of("python", "calculate with Python on prices, company figures, news and measured signals; results and "
                        + "charts appear in the window Forschungslabor",
                "Was sich ausrechnen lässt, schätzt du nicht: Für häufige Fragen gibt es fertige Rechnungen (python_question), alles "
                        + "andere rechnet python_run in Python auf den Kursen, Geschäftszahlen, Nachrichten und gemessenen Signalen des "
                        + "Programms (lies vorher einmal python_help). Der Nutzer sieht das Ergebnis im Fenster Forschungslabor.",
                "python", "rechne", "berechn", "ausrechn", "rechnung", "auswert", "korrel", "statistik", "regression", "simul", "backtest",
                "monte carlo", "skript", "forschungslabor", "durchschnittlich", "wahrscheinlich", "üblicherweise", "normalerweise", "wie oft",
                "wie tief", "wie weit", "wie lange", "schwankt", "schwankung", "volatil", "gleichschritt", "erholung", "rückgang", "basispreis",
                "gelohnt"));
        toolbox.register(new DeskTool("python_question",
                "Answers one of these frequent questions with a calculation that was checked before, without writing a script: "
                        + Arrays.stream(ReadyQuestion.values()).map(question -> question.id() + " (" + question.text() + ")").collect(Collectors.joining(", "))
                        + ". The answer, a chart and tables appear in the window Forschungslabor, and you get them as text. Prefer it to python_run "
                        + "where it fits.",
                List.of(new DeskTool.Parameter("question", "The English word from the list above, e.g. setbacks.", DeskTool.Kind.TEXT, true),
                        new DeskTool.Parameter("name", "What it is about: a share by name, ISIN, WKN or US symbol, for a warrant the share behind it; "
                                + "for " + ReadyQuestion.PRODUCT.id() + " the warrant, knock-out or certificate itself by WKN or ISIN; "
                                + "for " + ReadyQuestion.TOGETHER.id() + " an index such as DAX or the name of a watchlist.", DeskTool.Kind.TEXT, true)),
                arguments -> DeskToolResult.text(question(calculations, show, text(arguments, "question"), text(arguments, "name")))));
        toolbox.register(new DeskTool("python_run",
                        "Calculate with Python on the program's own data, as a data scientist does in a notebook: pandas, numpy, scipy, "
                                + "statsmodels, scikit-learn and matplotlib are there, and the module desk hands you prices, company figures, "
                                + "dividends, analysts' calls, insider trades, news, chart patterns, the measured track record of every "
                                + "signal, index members, dates and interest rates, e.g. "
                                + "closes = desk.closes([\"SAP\", \"Siemens\"], days=365). Give one complete script; nothing is left over from "
                                + "earlier runs. The value of the last line, print(), show(table, \"title\") and every matplotlib chart appear in "
                                + "the window Forschungslabor, which opens by itself, and you get them as text. Use it whenever a question can be "
                                + "calculated (returns, risk, correlation, seasons, what happened after an event or a pattern, whether a trading "
                                + "rule would have worked, forecasts and their error) instead of estimating. Call python_help once before your "
                                + "first script of a conversation: it lists all functions of desk with their columns and limits.",
                        List.of(new DeskTool.Parameter("title", "What the script answers, in a few German words; the user reads it above the "
                                        + "result, e.g. Welche DAX-Werte laufen gemeinsam?", DeskTool.Kind.TEXT, true),
                                new DeskTool.Parameter("code", "The whole Python script.", DeskTool.Kind.TEXT, true)),
                        arguments -> DeskToolResult.text(run(calculations, show, text(arguments, "title"), text(arguments, "code")))))
                .register(DeskTool.of("python_help",
                        "The guide to python_run: what the module desk delivers, with columns and limits, how results are shown to the user, "
                                + "examples, and what makes a result honest. Read it once before the first script of a conversation.",
                        arguments -> {
                            calculations.warmUp();
                            return DeskToolResult.text(guide());
                        }))
                .register(new DeskTool("python_results",
                        "The calculations kept in the window Forschungslabor, also those the user ran: without a number the list, with a number "
                                + "that one again, its script included, to talk about it or to build on it.",
                        List.of(new DeskTool.Parameter("number", "The number of one calculation.", DeskTool.Kind.NUMBER, false)),
                        arguments -> DeskToolResult.text(results(calculations, arguments.get("number")))));
    }

    /** What an advisor has to know to write a script. */
    public static String guide() {
        try (InputStream in = PythonTools.class.getResourceAsStream("python-guide.md")) {
            if (in == null) throw new IllegalStateException("python-guide.md fehlt.");
            // A checkout on Windows ends the lines differently.
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (IOException unreadable) {
            throw new UncheckedIOException(unreadable);
        }
    }

    private static String question(Calculations calculations, Runnable show, String id, String name) {
        ReadyQuestion question = ReadyQuestion.find(id).orElseThrow(() -> new IllegalArgumentException("Eine fertige Rechnung „" + id + "“ gibt es nicht. Es gibt: "
                + Arrays.stream(ReadyQuestion.values()).map(ReadyQuestion::id).collect(Collectors.joining(", ")) + "."));
        if (name.isBlank()) throw new IllegalArgumentException("Es fehlt, worum es geht (name).");
        show.run();
        return CalculationText.of(calculations.answer(question, name, name, ADVISOR));
    }

    private static String run(Calculations calculations, Runnable show, String title, String code) {
        String script = script(code);
        if (script.isBlank()) throw new IllegalArgumentException("Es fehlt das Skript (code).");
        show.run();
        return CalculationText.of(calculations.run(title, script, ADVISOR));
    }

    /** Models like to wrap code as they do in a chat. */
    static String script(String code) {
        Matcher fenced = FENCE.matcher(code.strip());
        return fenced.matches() ? fenced.group(1) : code;
    }

    private static String results(Calculations calculations, Object number) {
        if (number == null || number.toString().isBlank()) {
            List<Calculation> kept = calculations.list();
            if (kept.isEmpty()) return "Im Forschungslabor steht noch nichts.";
            StringBuilder text = new StringBuilder("Im Forschungslabor, neueste zuerst:");
            kept.stream().limit(LISTED).forEach(one -> text.append('\n').append(one.number()).append(" · ").append(TIME.format(one.at().atZone(ZoneId.systemDefault())))
                    .append(" · ").append(one.title()).append(one.by().isEmpty() ? " (vom Nutzer)" : "").append(one.report().ok() ? "" : " · nicht fertig geworden"));
            if (kept.size() > LISTED) text.append("\n… und ").append(kept.size() - LISTED).append(" ältere");
            return text.toString();
        }
        int wanted = number(number);
        Calculation found = calculations.find(wanted).orElseThrow(() -> new IllegalArgumentException("Eine Auswertung " + wanted + " gibt es nicht."));
        String script = found.code().length() <= SCRIPT ? found.code() : found.code().substring(0, SCRIPT) + "\n# … gekürzt";
        String result = CalculationText.of(found);
        int room = CalculationText.MOST - script.length() - 40;
        return "Das Skript:\n" + script + "\n\n" + (result.length() <= room ? result : result.substring(0, room) + " … (gekürzt)");
    }

    /** Models give a number as 3, 3.0 or "3". */
    private static int number(Object value) {
        try {
            return value instanceof Number number ? number.intValue() : (int) Double.parseDouble(value.toString().strip());
        } catch (NumberFormatException none) {
            throw new IllegalArgumentException("number muss die Nummer einer Auswertung sein, nicht „" + value + "“.");
        }
    }

    private static String text(Map<String, Object> arguments, String name) {
        Object value = arguments.get(name);
        return value == null ? "" : value.toString();
    }
}
