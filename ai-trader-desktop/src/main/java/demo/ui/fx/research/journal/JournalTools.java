package demo.ui.fx.research.journal;

import com.aresstack.aitrader.application.journal.Journal;
import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.ToolTopic;
import com.aresstack.aitrader.domain.journal.JournalFigures;
import com.aresstack.aitrader.domain.journal.JournalHabit;
import com.aresstack.aitrader.domain.journal.JournalHabits;
import com.aresstack.aitrader.domain.journal.JournalReview;
import com.aresstack.aitrader.domain.journal.JournalText;
import com.aresstack.aitrader.domain.journal.JournalTrade;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The trading journal for the advisors: they read it, and they write down what the user has learnt when asked to. */
final class JournalTools {
    private static final int USUAL = 10, MOST = 50;

    private final JournalDesk desk;

    private JournalTools(JournalDesk desk) {
        this.desk = desk;
    }

    static void register(DeskToolbox toolbox, JournalDesk desk) {
        JournalTools tools = new JournalTools(desk);
        toolbox.topic(ToolTopic.of("journal", "the trading journal: every finished and running trade of the user with reason, result, holding time and stop, "
                        + "key figures and habits that cost money", "", "tagebuch", "journal", "trades", "letzte käufe", "letzten käufe", "letzten zehn", "gelernt", "lernen",
                "fehler", "gewohnheit", "trefferquote", "verlustserie", "abgeschlossen", "gewinne und verluste",
                "gewinn gemacht", "verlust gemacht", "gewinn habe ich", "verlust habe ich", "verdient", "verloren", "gewonnen", "gehandelt", "abgeschnitten"));
        toolbox.register(new DeskTool("journal_read",
                "The user's own trades from the trading journal, each from purchase to sale after fees, with the reason the user gave, the planned stop, what became of it and "
                        + "what the user learnt; also key figures and habits found by fixed rules. Play money and real money are separate accounts; never add them up "
                        + "or mix them. Say so when there are too few trades to conclude anything. Use it before you judge how the user trades.",
                List.of(new DeskTool.Parameter("count", "How many of the latest trades to list, 10 when left out, at most 50.", DeskTool.Kind.NUMBER, false),
                        new DeskTool.Parameter("security", "Only trades with this security: part of its name, WKN or ISIN.", DeskTool.Kind.TEXT, false)),
                arguments -> DeskToolResult.text(tools.read(arguments))));
        toolbox.register(new DeskTool("journal_note",
                "Write one sentence into the trading journal at one trade: why it was bought or what was learnt from it. Only when the user asks for it or agrees, and in "
                        + "the user's own words. It replaces the sentence that is there.",
                List.of(new DeskTool.Parameter("trade", "The id of the trade from journal_read.", DeskTool.Kind.TEXT, true),
                        new DeskTool.Parameter("why", "Why it was bought, one German sentence.", DeskTool.Kind.TEXT, false),
                        new DeskTool.Parameter("lesson", "What was learnt, one German sentence.", DeskTool.Kind.TEXT, false)),
                arguments -> DeskToolResult.text(tools.note(arguments))));
    }

    private String read(Map<String, Object> arguments) {
        int count = arguments.get("count") instanceof Number number ? Math.clamp(number.intValue(), 1, MOST) : USUAL;
        String security = text(arguments, "security").toLowerCase(java.util.Locale.ROOT);
        Instant now = desk.clock().instant();
        List<String> parts = new ArrayList<>();
        for (Journal.Page page : desk.journal().pages()) {
            List<JournalTrade> trades = page.trades().trades().stream().filter(trade -> security.isEmpty() || trade.instrument().name().toLowerCase(java.util.Locale.ROOT).contains(security)
                    || trade.instrument().wkn().equalsIgnoreCase(security) || trade.instrument().isin().equalsIgnoreCase(security)).toList();
            if (!trades.isEmpty()) parts.add(read(page, trades, count, now));
        }
        if (parts.isEmpty()) return !desk.journal().ready() ? "Das Handelstagebuch wird noch gelesen, bitte gleich noch einmal fragen."
                : security.isEmpty() ? "Das Handelstagebuch ist noch leer. Es füllt sich von selbst mit jedem Kauf und Verkauf." : "Dazu steht kein Geschäft im Handelstagebuch.";
        return String.join("\n\n", parts);
    }

    private static String read(Journal.Page page, List<JournalTrade> trades, int count, Instant now) {
        List<String> lines = new ArrayList<>();
        lines.add((page.book().practice() ? "ÜBUNG (Spielgeld): " : "ECHTES GELD: ") + page.book().name() + (page.book().past() ? ", früheres Konto" : ""));
        JournalFigures figures = JournalFigures.of(trades);
        lines.add(figures(figures) + (figures.caution().isEmpty() ? "" : " " + figures.caution()));
        List<JournalHabit> habits = JournalHabits.of(trades);
        for (JournalHabit habit : habits) lines.add("Gewohnheit: " + habit.sentence() + " " + habit.why() + (habit.cost() >= 1 ? " Kosten: " + JournalText.euros(habit.cost()) + "." : "")
                + " Rat: " + habit.advice() + " Lektion: " + habit.lesson());
        JournalReview.of(trades).groups().forEach((aspect, groups) -> {
            if (groups.size() < 2 || aspect == JournalReview.Aspect.SECURITY) return;
            lines.add("Nach " + aspect.label() + ": " + String.join("; ", groups.stream().map(group -> group.name() + " " + group.figures().gains() + "/" + group.figures().count()
                    + " mit Gewinn, zusammen " + JournalText.signed(group.figures().total())).toList()));
        });
        lines.add("Die letzten Geschäfte, das neueste zuerst:");
        trades.stream().limit(count).forEach(trade -> lines.add(line(trade, now)));
        if (trades.size() > count) lines.add("und " + (trades.size() - count) + " weitere.");
        return String.join("\n", lines);
    }

    private static String figures(JournalFigures figures) {
        if (figures.count() == 0) return "";
        return "Abgeschlossen: " + figures.count() + ", Ergebnis nach Gebühren " + JournalText.signed(figures.total()) + ", Trefferquote " + Math.round(figures.hitRate())
                + " %, mittlerer Gewinn " + JournalText.euros(figures.meanGain()) + ", mittlerer Verlust " + JournalText.euros(figures.meanLoss())
                + (figures.perRisk() == null ? "" : ", je Euro Risiko " + JournalText.signed(figures.perRisk())) + ".";
    }

    private static String line(JournalTrade trade, Instant now) {
        return "- [" + trade.id() + "] " + trade.instrument().label() + " (" + trade.product().label() + "): "
                + (trade.result() == null ? "läuft noch" : JournalText.signed(trade.result()) + " (" + JournalText.percent(trade.percent()) + ")") + ". "
                + TradeWords.story(trade, now) + " " + TradeWords.plan(trade) + (trade.averagedDown() ? " Im Minus nachgekauft." : "")
                + (trade.why().isEmpty() ? " Kein Grund notiert." : " Grund: " + trade.why())
                + (trade.note().lesson().isEmpty() ? "" : " Gelernt: " + trade.note().lesson());
    }

    private String note(Map<String, Object> arguments) {
        String id = text(arguments, "trade"), why = text(arguments, "why"), lesson = text(arguments, "lesson");
        Optional<JournalTrade> trade = desk.journal().trade(id);
        if (trade.isEmpty()) throw new IllegalArgumentException("Dieses Geschäft steht nicht im Handelstagebuch; die Kennungen nennt journal_read.");
        if (why.isEmpty() && lesson.isEmpty()) throw new IllegalArgumentException("Es fehlt der Satz: why oder lesson.");
        desk.journal().note(id, note -> {
            var changed = why.isEmpty() ? note : note.why(why);
            return lesson.isEmpty() ? changed : changed.lesson(lesson);
        });
        return "Notiert bei " + trade.get().instrument().label() + ".";
    }

    private static String text(Map<String, Object> arguments, String name) {
        Object value = arguments.get(name);
        return value == null ? "" : value.toString().strip();
    }
}
