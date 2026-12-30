package com.aresstack.aitrader.application.research.statistics;

import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.domain.statistics.IndustryCourse;
import com.aresstack.aitrader.domain.statistics.VolatilityProfile;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.StringJoiner;

/** {@link SecurityStatistics} for the advisors. */
public final class StatisticsTools {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final int[] STRETCHES = {1, 5, 20, 60, 250};
    private static final int USUAL_TERM = 30;

    private StatisticsTools() {
    }

    public static DeskTool security(SecurityStatistics statistics) {
        return new DeskTool("statistics_security",
                "How much a share or index fluctuates (standard deviation of the daily changes in percent a year) now and over the last "
                        + "twelve months, how strongly a share follows the main index of its market (beta), and how it did against the other "
                        + "companies of its industry. Given the implied volatility of a warrant or certificate it also says whether that is "
                        + "dear, usual or cheap for this underlying. Ask it before you call a product expensive or a share risky.",
                List.of(new DeskTool.Parameter("isin", "ISIN of the share or index; for a warrant that of its underlying.", DeskTool.Kind.TEXT, true),
                        new DeskTool.Parameter("implied_volatility", "Implied volatility of a product in percent, e.g. 42.", DeskTool.Kind.NUMBER, false),
                        new DeskTool.Parameter("days", "Calendar days the product still runs. Default " + USUAL_TERM + ".", DeskTool.Kind.NUMBER, false)),
                arguments -> DeskToolResult.text(answer(statistics, String.valueOf(arguments.get("isin")).strip(),
                        number(arguments, "implied_volatility", 0) / 100, (int) number(arguments, "days", USUAL_TERM))));
    }

    static String answer(SecurityStatistics statistics, String isin, double implied, int days) {
        VolatilityProfile volatility = statistics.volatility(isin).orElseThrow(() ->
                new IllegalArgumentException("Zu " + isin + " sind keine oder zu wenige Tageskurse gespeichert."));
        StringBuilder text = new StringBuilder(isin).append(", Stand Tagesschluss ").append(DAY.format(volatility.asOf())).append(".\n");
        text.append("Schwankung im Jahr: zuletzt ").append(percent(volatility.recent())).append('.');
        for (VolatilityProfile.Span span : volatility.spans()) {
            if (!span.comparable()) continue;
            text.append("\n  über ").append(span.sessions()).append(" Handelstage: zuletzt ").append(percent(span.recent())).append(", in den letzten zwölf Monaten meist ")
                    .append(percent(span.usual())).append(", je ein Zehntel der Zeit unter ").append(percent(span.calm())).append(" und über ").append(percent(span.wild()));
        }
        if (implied > 0) text.append('\n').append(volatility.compare(implied, days)
                .map(comparison -> "Erwartete Schwankung " + percent(implied) + ": " + comparison.label() + ". " + comparison.explanation())
                .orElse("Ob die erwartete Schwankung viel oder wenig ist, lässt sich mit so wenigen Tageskursen nicht sagen."));
        text.append('\n').append(statistics.beta(isin).map(beta -> String.format(Locale.GERMANY,
                "Beta %.2f gegenüber %s, gemessen an %d gemeinsamen Handelstagen, Gleichlauf (Korrelation) %.2f.",
                beta.beta(), beta.index(), beta.sessions(), beta.correlation())).orElse("Beta: nicht bekannt."));
        return text.append('\n').append(statistics.industry(isin).map(StatisticsTools::course).orElse("Branchenvergleich: nicht bekannt.")).toString();
    }

    private static String course(IndustryCourse course) {
        StringJoiner parts = new StringJoiner("; ");
        for (int sessions : STRETCHES) {
            if (course.ahead(sessions).isEmpty()) continue;
            parts.add(String.format(Locale.GERMANY, "%s: Aktie %+.1f %%, Branche %+.1f %%", sessions == 1 ? "1 Handelstag" : sessions + " Handelstage",
                    course.shareChange(sessions).getAsDouble(), course.industryChange(sessions).getAsDouble()));
        }
        LocalDate day = course.asOf();
        return "Branche " + course.industry() + " (Mittel aus " + course.companies() + " anderen Unternehmen, Stand " + DAY.format(day) + "): " + parts + ".";
    }

    private static String percent(double fraction) {
        return Math.round(fraction * 100) + " %";
    }

    private static double number(Map<String, Object> arguments, String name, double usual) {
        return arguments.get(name) instanceof Number value ? value.doubleValue() : usual;
    }
}
