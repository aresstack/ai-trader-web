package com.aresstack.aitrader.application.context;

import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.domain.context.RateQuote;
import com.aresstack.aitrader.domain.news.ExternalNewsItem;

import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The market context as tools of the desk: what an advisor knows about a US company comes from here, not from
 * its training. Every answer names its sources and says plainly when a source gave nothing, so an advisor never
 * has to guess whether there was no news or no access. The tools only read; none of them touches an order.
 */
public final class ContextTools {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'").withZone(ZoneOffset.UTC);
    private static final int MAX_ITEMS = 40;

    private ContextTools() {
    }

    public static void register(DeskToolbox toolbox, MarketContext context) {
        toolbox.register(DeskTool.of("data_sources",
                "The outside data sources for US companies and their surroundings: what each delivers, what it costs "
                        + "and allows, and whether it is ready right now.",
                arguments -> DeskToolResult.text(sources(context))));
        toolbox.register(new DeskTool("data_news",
                "Recent headlines from the connected news sources, newest first, each with time, publisher, link and, "
                        + "where the source gives it, a short excerpt and the tone it measured. With symbol: news about "
                        + "that US company. Without: general market and world news. Sources that gave nothing are named "
                        + "with the reason. For the world situation ask world_news first: it holds what the "
                        + "application has already loaded and needs no outside request.",
                List.of(text("symbol", "US ticker symbol, e.g. NVDA. Leave out for general news.", false),
                        new DeskTool.Parameter("limit", "Most headlines to return, default 20.", DeskTool.Kind.NUMBER, false)),
                arguments -> DeskToolResult.text(news(context, string(arguments, "symbol"), number(arguments, "limit", 20)))));
        toolbox.register(new DeskTool("data_filings",
                "What a US company itself reported to the SEC in the last months: current reports (8-K, the US "
                        + "counterpart of an ad hoc announcement) with what they are about, and quarterly and annual "
                        + "reports, each with time and link to the original document.",
                List.of(text("symbol", "US ticker symbol, e.g. NVDA.", true)),
                arguments -> DeskToolResult.text(filings(context, string(arguments, "symbol")))));
        toolbox.register(new DeskTool("data_company",
                "Figures about one US company beyond news: how its last quarterly results compared with the analysts' "
                        + "estimates, how the analysts' recommendations shifted, and when it reports next. A part the "
                        + "provider does not release is named as missing.",
                List.of(text("symbol", "US ticker symbol, e.g. NVDA.", true)),
                arguments -> DeskToolResult.text(company(context, string(arguments, "symbol")))));
        toolbox.register(new DeskTool("data_rates",
                "US interest rates as their publishers state them: yields of US government bonds by maturity and the "
                        + "overnight rates (SOFR, effective federal funds rate with the Fed's target range).",
                List.of(new DeskTool.Parameter("days", "Published days per rate, default 1; more shows the course.", DeskTool.Kind.NUMBER, false)),
                arguments -> DeskToolResult.text(rates(context, number(arguments, "days", 1)))));
        toolbox.register(new DeskTool("data_article",
                "Open one article at its publisher and return its readable text, to learn what stands behind a "
                        + "headline. Only for a link a data_news or data_filings answer gave or the user named. A link "
                        + "to a filing at the SEC returns the filed text with the attached press release. Paywalls and blocks are "
                        + "not got around; when a publisher excludes automatic reading you get the reason instead of "
                        + "the text and work with headline and link.",
                List.of(text("url", "The full https address of the article.", true)),
                arguments -> DeskToolResult.text(article(context, string(arguments, "url")))));
    }

    static String sources(MarketContext context) {
        StringBuilder text = new StringBuilder();
        for (MarketContext.Source source : context.sources()) {
            String state;
            try {
                state = source.state().get();
            } catch (RuntimeException failure) {
                state = failure.getMessage();
            }
            text.append(source.label()).append(" [").append(source.id()).append("]: ").append(source.delivers())
                    .append(" | Bedingungen: ").append(source.terms())
                    .append(" | Stand: ").append(state == null || state.isBlank() ? "bereit" : state).append('\n');
        }
        return text.length() == 0 ? "keine Quellen eingerichtet" : text.toString().stripTrailing();
    }

    static String news(MarketContext context, String symbol, int limit) {
        List<MarketContext.Answer<ExternalNewsItem>> answers = context.news(symbol);
        if (answers.isEmpty()) return "Keine Nachrichtenquelle eingeschaltet.";
        List<ExternalNewsItem> items = MarketContext.merged(answers);
        Map<String, String> labels = new LinkedHashMap<>();
        StringBuilder text = new StringBuilder();
        text.append(symbol.isBlank() ? "Allgemeine Meldungen" : "Meldungen zu " + symbol.strip().toUpperCase(java.util.Locale.ROOT)).append('\n');
        for (MarketContext.Answer<ExternalNewsItem> answer : answers) {
            labels.put(answer.provider(), answer.label());
            text.append("Quelle ").append(answer.label()).append(": ")
                    .append(answer.failed() ? "nichts, weil: " + answer.failure() : answer.items().size() + " Meldungen").append('\n');
        }
        int shown = Math.max(1, Math.min(limit, MAX_ITEMS));
        int count = 0;
        for (ExternalNewsItem item : items) {
            if (count++ == shown) break;
            text.append(line(item, labels.getOrDefault(item.provider(), item.provider()))).append('\n');
        }
        if (items.size() > shown) text.append("(").append(items.size() - shown).append(" weitere nicht gezeigt)\n");
        return text.toString().stripTrailing();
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

    static String company(MarketContext context, String symbol) {
        if (symbol.isBlank()) return "Nenne das US-Symbol des Unternehmens.";
        List<MarketContext.Answer<CompanyFactsPort.Part>> answers = context.facts(symbol);
        if (answers.isEmpty()) return "Keine Quelle für Unternehmenskennzahlen eingerichtet.";
        StringBuilder text = new StringBuilder(symbol.strip().toUpperCase(java.util.Locale.ROOT) + "\n");
        for (MarketContext.Answer<CompanyFactsPort.Part> answer : answers) {
            if (answer.failed()) {
                text.append(answer.label()).append(": nichts, weil: ").append(answer.failure()).append('\n');
                continue;
            }
            for (CompanyFactsPort.Part part : answer.items()) {
                text.append(part.title()).append(" (").append(answer.label()).append(")\n");
                if (!part.failure().isEmpty()) text.append("  fehlt: ").append(part.failure()).append('\n');
                else if (part.lines().isEmpty()) text.append("  keine Angaben\n");
                for (String line : part.lines()) text.append("  ").append(line).append('\n');
            }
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

    static String article(MarketContext context, String url) {
        ArticleReader.Article article = context.article(url);
        return (article.title().isEmpty() ? "" : article.title() + "\n") + article.url() + "\n"
                + (article.note().isEmpty() ? "" : "Hinweis: " + article.note() + "\n") + "\n" + article.text();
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
