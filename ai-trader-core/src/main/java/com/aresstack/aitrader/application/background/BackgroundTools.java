package com.aresstack.aitrader.application.background;

import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.ToolTopic;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * Lets an advisor answer what the language models cost. The limit itself only the user changes: no model decides
 * how much models may cost.
 */
public final class BackgroundTools {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEEE, d. MMMM", Locale.GERMANY);

    private BackgroundTools() {
    }

    public static void register(DeskToolbox toolbox, BackgroundModel model) {
        toolbox.topic(ToolTopic.of("ai", "what the language models of this program cost", "",
                "sprachmodell", "ki kosten", "tageslimit", "openrouter", "guthaben", "kostest", "berater kost", "kostet mich der berater",
                "kosten die berater", "kosten mich die berater", "kosten der berater", "kostet ihr", "gekostet", "tokens"));
        toolbox.register(new DeskTool("ai_costs", "What the language models cost today and on the last days, purpose by purpose, and the daily "
                + "limit for what the program asks by itself. Read only: the limit is changed by the user, in the settings under \"Berater\".",
                List.of(new DeskTool.Parameter("days", "So many days back, 7 when left out.", DeskTool.Kind.NUMBER, false)),
                arguments -> DeskToolResult.text(report(model, arguments.get("days") instanceof Number days ? Math.clamp(days.intValue(), 1, BackgroundModel.KEPT_DAYS) : 7))));
    }

    static String report(BackgroundModel model, int days) {
        BackgroundModel.Limits limits = model.limits();
        StringBuilder text = new StringBuilder(limits.on()
                ? "Von selbst darf das Programm höchstens " + Spending.words(limits.centsPerDay()) + " am Tag ausgeben, heute sind es bisher "
                + Spending.words(model.today().cents(true)) + "."
                : "Das Programm fragt von selbst keine KI, so ist es eingestellt.");
        text.append(" Was der Nutzer selbst fragt, zählt mit, wird aber nie gestoppt.");
        List<Spending> recent = model.recent(days).stream().filter(day -> !day.day().isBefore(model.today().day().minusDays(days - 1L))).toList();
        if (recent.isEmpty()) return text.append("\nIn dieser Zeit wurde kein Sprachmodell gefragt.").toString();
        for (Spending day : recent) {
            text.append("\n\n").append(DAY.format(day.day())).append(": ").append(Spending.words(day.cents()));
            for (Spending.Item item : day.dearestFirst()) {
                text.append("\n- ").append(item.purpose()).append(": ").append(item.words())
                        .append(item.calls() == 1 ? ", eine Anfrage" : ", " + item.calls() + " Anfragen").append(item.byItself() ? ", von selbst" : "");
            }
        }
        return text.toString();
    }
}
