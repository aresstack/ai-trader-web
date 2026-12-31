package com.aresstack.aitrader.application.context;

import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.ToolTopic;
import com.aresstack.aitrader.domain.context.RateQuote;
import com.aresstack.aitrader.domain.news.ExternalNewsItem;

import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/**
 * The market context as tools of the desk: what an advisor knows about a US company comes from here, not from
 * its training. Every answer names its sources and says plainly when a source gave nothing, so an advisor never
 * has to guess whether there was nothing or no access. The tools only read; none of them touches an order. The news
 * have tools of their own ({@code NewsTools}), because everybody reads them from one place.
 */
public final class ContextTools {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'").withZone(ZoneOffset.UTC);
    private static final int MAX_ITEMS = 40;

    private ContextTools() {
    }

    public static void register(DeskToolbox toolbox, MarketContext context) {
        toolbox.topic(ToolTopic.of("data", "a company's figures, analysts and filings from the outside sources, interest rates, and which source delivers", ""));
        com.aresstack.aitrader.application.sources.SourceTools.register(toolbox, context.sources());
        toolbox.register(new DeskTool("data_filings",
                "What a US company itself reported to the SEC in the last months: current reports (8-K, the US "
                        + "counterpart of an ad hoc announcement) with what they are about, and quarterly and annual "
                        + "reports, each with time and link to the original document.",
                List.of(text("symbol", "US ticker symbol, e.g. NVDA.", true)),
                arguments -> DeskToolResult.text(filings(context, string(arguments, "symbol")))));
        toolbox.register(new DeskTool("data_rates",
                "US interest rates as their publishers state them: yields of US government bonds by maturity and the "
                        + "overnight rates (SOFR, effective federal funds rate with the Fed's target range).",
                List.of(new DeskTool.Parameter("days", "Published days per rate, default 1; more shows the course.", DeskTool.Kind.NUMBER, false)),
                arguments -> DeskToolResult.text(rates(context, number(arguments, "days", 1)))));
    }

    static String filings(MarketContext context, String symbol) {
        MarketContext.Answer<ExternalNewsItem> answer = context.filings(symbol);
        if (answer.failed()) return answer.label() + ": nichts, weil: " + answer.failure();
        if (answer.items().isEmpty()) return answer.label() + ": keine Meldungen im Zeitraum.";
        StringBuilder text = new StringBuilder(answer.label() + " zu " + symbol.strip().toUpperCase(java.util.Locale.ROOT) + "\n");
        int count = 0;
        for (ExternalNewsItem item : answer.items()) {
            if (count++ == MAX_ITEMS) break;
            text.append(line(item, answer.label())).append('\n');
        }
        return text.toString().stripTrailing();
    }

    static String rates(MarketContext context, int days) {
        List<MarketContext.Answer<RateQuote>> answers = context.rates(days);
        if (answers.isEmpty()) return "Keine Zinsquelle eingerichtet.";
        StringBuilder text = new StringBuilder();
        for (MarketContext.Answer<RateQuote> answer : answers) {
            text.append(answer.label()).append('\n');
            if (answer.failed()) {
                text.append("  nichts, weil: ").append(answer.failure()).append('\n');
                continue;
            }
            for (RateQuote rate : answer.items()) {
                text.append("  ").append(rate.day()).append(" | ").append(rate.name()).append(" [").append(rate.id()).append("] | ")
                        .append(String.format(java.util.Locale.ROOT, "%.2f", rate.percent())).append(" %")
                        .append(rate.note().isEmpty() ? "" : " | " + rate.note()).append('\n');
            }
            String notice = context.notice(answer.provider());
            if (!notice.isEmpty()) text.append("  Hinweis des Herausgebers: ").append(notice).append('\n');
        }
        return text.toString().stripTrailing();
    }

    private static String line(ExternalNewsItem item, String label) {
        String when = item.publishedAt() != null ? TIME.format(item.publishedAt())
                : item.publishedDay() != null ? item.publishedDay().toString() : "Zeit unbekannt";
        // A source that found the company by its name only may have found another one of that name.
        boolean guessed = item.links().stream()
                .anyMatch(link -> link.scope() == com.aresstack.aitrader.domain.news.NewsScope.COMPANY && !link.certain());
        return when + " | " + (item.publisher().isEmpty() ? label : item.publisher() + " über " + label) + " | " + item.title()
                + " | " + item.url() + (guessed ? " | Zuordnung unsicher: über den Firmennamen gefunden, kann ein anderes Unternehmen meinen" : "") + (item.summary().isEmpty() ? "" : "\n    " + item.summary().replace('\n', ' '));
    }

    private static DeskTool.Parameter text(String name, String description, boolean required) {
        return new DeskTool.Parameter(name, description, DeskTool.Kind.TEXT, required);
    }

    private static String string(Map<String, Object> arguments, String name) {
        Object value = arguments.get(name);
        return value == null ? "" : value.toString().strip();
    }

    private static int number(Map<String, Object> arguments, String name, int fallback) {
        Object value = arguments.get(name);
        if (value == null || value.toString().isBlank()) return fallback;
        try {
            return (int) Double.parseDouble(value.toString().strip());
        } catch (NumberFormatException unreadable) {
            return fallback;
        }
    }
}
