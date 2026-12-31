package com.aresstack.aitrader.application.pullback;

import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.ToolTopic;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackSpan;
import com.aresstack.aitrader.domain.pullback.PullbackUniverse;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * The radar as tools of the desk, so that an advisor answers "why has it fallen so much today?" with figures,
 * a source and earlier cases, whether or not its window is open. The tools only read.
 */
public final class PullbackTools {
    private static final Duration PATIENCE = Duration.ofSeconds(40);
    private static final int ROWS = 15, MOST_ROWS = 40;

    /** Finds the share somebody names; for a warrant or certificate the share behind it. Blocking. */
    @FunctionalInterface
    public interface Finder {
        /**
         * @param text name, WKN, ISIN or symbol; empty for the security the user is looking at
         * @throws IllegalArgumentException with a sentence that helps to ask better when none or several fit
         */
        Found find(String text);
    }

    /** @param note what the asker should know about the way it was found, e.g. that a warrant was named; may be empty */
    public record Found(Instrument share, String note) {
        public Found {
            note = note == null ? "" : note;
        }
    }

    private PullbackTools() {
    }

    /**
     * @param universe the market the window would open with
     * @param product  what the user usually buys, as the subject of a sentence, e.g. "Ein Optionsschein"; empty for shares
     */
    public static void register(DeskToolbox toolbox, PullbackRadar radar, Finder finder, Supplier<PullbackUniverse> universe, Supplier<String> product) {
        toolbox.topic(ToolTopic.of("pullback", "shares that have fallen: why, what became of similar falls, and whether it looks like a chance", "",
                "rücksetzer", "gefallen", "fällt", "fallen", "absturz", "abgestürzt", "eingebrochen", "einbruch", "kurssturz", "kursrutsch", "erhol",
                "verlierer", "abverkauf", "korrektur", "schnäppchen", "nachkauf", "günstig geworden", "günstiger geworden", "billig geworden", "billiger geworden"));
        toolbox.register(new DeskTool("pullback_list",
                "Stocks that have fallen, the largest fall first, each with the reason and its source, whether it fell alone or with the market, what became "
                        + "of similar falls after 20 trading days, and an assessment. Use it for 'which setback is the most interesting today?' and for any "
                        + "question about fallen stocks; look at the first ones with pullback_explain before you recommend one. Works without an open window.",
                List.of(text("market", "mine (watchlists and holdings), us, de, eu or a single index: sp500, ndx, dji, dax, mdax, sdax, tecdax. Default: the market that is open now.", false),
                        text("span", "today, 3d, 1w, 1m or high (since the 52-week high). Default today.", false),
                        new DeskTool.Parameter("min_drop", "Only falls of at least this many percent, e.g. 5.", DeskTool.Kind.NUMBER, false),
                        new DeskTool.Parameter("limit", "How many, 1 to " + MOST_ROWS + ". Default " + ROWS + ".", DeskTool.Kind.NUMBER, false)),
                arguments -> DeskToolResult.text(list(radar, universe.get(), arguments))));
        toolbox.register(new DeskTool("pullback_explain",
                "Why one stock has fallen, with all evidence: size of the fall, how much of it came from the market, the sector and the company itself, dividend "
                        + "or split, reasons with source and time, what became of similar falls after 5, 20 and 60 trading days next to the usual course, what speaks "
                        + "for and against it, entry zone and stop. Ask this for 'why is it falling?' and 'is this a falling knife?'. Name only reasons it gives, with "
                        + "source and time; when it finds none, say that none was found and do not guess.",
                List.of(text("security", "Name, WKN, ISIN or symbol; a warrant is answered for the share behind it. Leave out for the security the user is looking at.", false),
                        text("span", "today, 3d, 1w, 1m or high (since the 52-week high). Leave out for the span over which it fell noticeably.", false)),
                arguments -> DeskToolResult.text(explain(radar, finder, product.get(), arguments))));
        toolbox.register(DeskTool.of("pullback_review",
                "What became of the setbacks the user looked at, watched or dismissed, 20 trading days later next to the market. Use it when the user asks how "
                        + "well their choices or your assessments turned out.",
                arguments -> DeskToolResult.text(PullbackReport.of(radar.reviews()))));
    }

    private static String list(PullbackRadar radar, PullbackUniverse usual, Map<String, Object> arguments) {
        String market = string(arguments, "market");
        PullbackUniverse universe = market.isEmpty() ? usual : PullbackUniverse.of(market).orElseThrow(() -> new IllegalArgumentException("Den Markt „" + market
                + "“ gibt es nicht. Es gibt: " + String.join(", ", PullbackUniverse.all().stream().map(PullbackUniverse::id).toList()) + "."));
        double smallest = Math.abs(number(arguments, "min_drop", 0));
        int limit = (int) Math.max(1, Math.min(MOST_ROWS, number(arguments, "limit", ROWS)));
        PullbackList list = radar.await(universe, span(arguments, PullbackSpan.TODAY), limit, PATIENCE);
        List<Pullback> rows = list.rows().stream().filter(row -> row.drop().percent() <= -smallest).toList();
        String text = PullbackReport.of(list.with(rows));
        return smallest > 0 && rows.isEmpty() ? text + "\nKein Wert ist um mindestens " + PullbackText.percent(smallest).replace("+", "") + " gefallen." : text;
    }

    private static String explain(PullbackRadar radar, Finder finder, String product, Map<String, Object> arguments) {
        Found found = finder.find(string(arguments, "security"));
        Instrument share = found.share();
        PullbackSpan span = string(arguments, "span").isEmpty() ? PullbackSpan.notable(radar.changes(share)) : span(arguments, PullbackSpan.TODAY);
        String text = radar.explain(share, span).map(fall -> PullbackReport.of(fall, product))
                .orElseThrow(() -> new IllegalArgumentException("Zu " + share.name() + " gibt es keine Tageskurse, deshalb lässt sich der Rückgang nicht erklären."));
        return found.note().isEmpty() ? text : found.note() + "\n" + text;
    }

    // ---- reading the arguments

    private static PullbackSpan span(Map<String, Object> arguments, PullbackSpan otherwise) {
        String text = string(arguments, "span");
        return text.isEmpty() ? otherwise : PullbackSpan.of(text).orElseThrow(() -> new IllegalArgumentException("Den Zeitraum „" + text + "“ gibt es nicht. Es gibt: "
                + String.join(", ", List.of(PullbackSpan.values()).stream().map(PullbackSpan::id).toList()) + "."));
    }

    private static DeskTool.Parameter text(String name, String description, boolean required) {
        return new DeskTool.Parameter(name, description, DeskTool.Kind.TEXT, required);
    }

    private static String string(Map<String, Object> arguments, String name) {
        Object value = arguments.get(name);
        return value == null ? "" : value.toString().strip();
    }

    private static double number(Map<String, Object> arguments, String name, double otherwise) {
        String value = string(arguments, name).replace("%", "").replace(',', '.').replace('−', '-').strip();
        if (value.isEmpty()) return otherwise;
        try {
            return Double.parseDouble(value);
        } catch (NumberFormatException noNumber) {
            throw new IllegalArgumentException(name + " muss eine Zahl sein, nicht „" + value + "“.");
        }
    }
}
