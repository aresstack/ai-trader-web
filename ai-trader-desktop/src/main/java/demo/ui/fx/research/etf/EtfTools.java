package demo.ui.fx.research.etf;

import com.aresstack.aitrader.analysis.research.etf.FundCourse.Span;
import com.aresstack.aitrader.analysis.research.etf.SharedPositions;
import com.aresstack.aitrader.application.research.etf.EtfPositions;
import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.ToolTopic;
import com.aresstack.aitrader.domain.research.etf.EtfArea;
import com.aresstack.aitrader.domain.research.etf.EtfFund;
import com.aresstack.aitrader.domain.research.etf.EtfProduct.Distribution;
import com.aresstack.aitrader.domain.research.etf.EtfProduct.Replication;
import demo.ui.fx.research.etf.EtfDesk.Compared;
import demo.ui.fx.research.etf.EtfDesk.Comparison;
import demo.ui.fx.research.etf.EtfDesk.Fund;
import demo.ui.fx.research.screener.Change;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/** What the advisors can ask about exchange-traded funds without any window: which there are, and how several of them compare. */
final class EtfTools {
    static final ToolTopic TOPIC = ToolTopic.of("etf", "exchange-traded funds: which ETFs there are on a region, an industry, a theme or an index, what they cost, how large they are, "
                    + "whether they pay dividends, what they earned, and several of them side by side with their distance to the index and the companies inside",
            "", "etf", "etfs", "=fonds", "indexfonds", "sparplan", "geld anlegen", "altersvorsorge", "ausschüttend", "thesaurierend");
    /** Prices nobody has looked at yet are read from disk or from the broker within this time; what is missing then is left out. */
    private static final Duration PATIENCE = Duration.ofSeconds(8);
    private static final int MOST = 20, LARGEST = 5;

    private EtfTools() {
    }

    static DeskTool search(EtfDesk desk) {
        return new DeskTool("etf_search", "Findet ETFs zu einem Bereich, einem Index, einem Anbieter oder einer ISIN und sagt zu jedem Kosten, Größe, Veränderung in einem Jahr und ob er "
                + "Dividenden ausschüttet. Der größte ETF steht zuerst. Ohne Suchtext kommt eine Übersicht aller Bereiche mit ihrer Veränderung in einem Jahr.",
                List.of(new DeskTool.Parameter("query", "Wonach gesucht wird, z. B. Welt, Halbleiter, Gold, MSCI World, der Name eines Anbieters oder eine ISIN", DeskTool.Kind.TEXT, false),
                        new DeskTool.Parameter("distribution", "ausschüttend oder thesaurierend, ohne Angabe beide", DeskTool.Kind.TEXT, false)),
                arguments -> DeskToolResult.text(found(desk, text(arguments, "query"), text(arguments, "distribution"))));
    }

    static DeskTool compare(EtfDesk desk) {
        return new DeskTool("etf_compare", "Vergleicht bis zu vier ETFs: Kosten, Größe, Veränderung über ein, drei und fünf Jahre, größter Rückgang, Abweichung vom Index, "
                + "größte Positionen und wie viele davon sie gemeinsam haben.",
                List.of(new DeskTool.Parameter("funds", "Die ETFs mit ISIN oder Namen, durch Komma getrennt. Zum Namen eines Index wird der größte ETF darauf genommen", DeskTool.Kind.TEXT, true)),
                arguments -> DeskToolResult.text(compared(desk, text(arguments, "funds"))));
    }

    private static String text(Map<String, Object> arguments, String name) {
        return arguments.get(name) == null ? "" : arguments.get(name).toString().strip();
    }

    // ── Finding ─────────────────────────────────────────────────

    static String found(EtfDesk desk, String query, String distribution) {
        if (query.isEmpty()) return overview(desk);
        List<Fund> funds = funds(desk, query);
        String wanted = distribution.toLowerCase(Locale.GERMAN);
        Distribution paying = wanted.startsWith("aus") ? Distribution.DISTRIBUTING : wanted.startsWith("thes") ? Distribution.ACCUMULATING : Distribution.UNKNOWN;
        List<Fund> fitting = funds.stream().filter(FundFilter.NONE.paying(paying)::fits).toList();
        if (fitting.isEmpty()) {
            return funds.isEmpty() ? "Zu „" + query + "“ gibt es keinen ETF. Bereiche mit ETFs sind: " + desk.areas().stream().map(EtfArea::label).collect(Collectors.joining(", ")) + "."
                    : "Zu „" + query + "“ gibt es " + (funds.size() == 1 ? "einen ETF" : funds.size() + " ETFs") + ", aber keinen, der " + (paying == Distribution.DISTRIBUTING ? "ausschüttet." : "thesauriert.");
        }
        List<Fund> first = fitting.stream().limit(MOST).toList();
        desk.prices(first, PATIENCE);
        List<String> lines = new ArrayList<>();
        lines.add(fitting.size() + (fitting.size() == 1 ? " ETF" : " ETFs") + " zu „" + query + "“" + (fitting.size() > MOST ? ", hier die ersten " + MOST : "")
                + ". Die Veränderung ist die des Kurses ohne Ausschüttungen.");
        for (Fund fund : first) lines.add(line(desk.find(fund.isin()).orElse(fund)));
        return String.join("\n", lines);
    }

    /** What is on the list, and only when that has nothing the broker's search, first the quick one. */
    private static List<Fund> funds(EtfDesk desk, String query) {
        EtfArea area = EtfArea.of(query).orElse(null);
        List<Fund> funds = area == null ? desk.search(query) : desk.funds(area);
        for (boolean thorough : new boolean[] {false, true}) {
            if (!funds.isEmpty() || thorough && !desk.bench().pages()) break;
            try {
                funds = desk.ask(query, thorough).stream().map(desk::find).flatMap(Optional::stream).toList();
            } catch (RuntimeException unreachable) {
                funds = List.of();
            }
        }
        return funds;
    }

    private static String overview(EtfDesk desk) {
        List<String> lines = new ArrayList<>(List.of("Bereiche mit ETFs und die Veränderung ihres größten ETF in einem Jahr:"));
        for (EtfArea.Kind kind : EtfArea.Kind.values()) {
            List<EtfArea> inside = desk.areas().stream().filter(area -> area.kind() == kind).toList();
            if (inside.isEmpty()) continue;
            lines.add(kind.label() + ": " + inside.stream().map(area -> {
                AreaEntry.Year year = desk.year(area);
                return area.label() + (year == null ? "" : " " + Change.percent(year.change(), 0));
            }).collect(Collectors.joining(", ")));
        }
        return String.join("\n", lines);
    }

    private static String line(Fund fund) {
        EtfFund about = fund.about();
        List<String> facts = new ArrayList<>();
        facts.add("ISIN " + about.isin());
        if (!about.index().isEmpty()) facts.add("Index " + about.index());
        facts.addAll(figures(fund));
        double year = fund.change(Span.YEAR);
        if (!Double.isNaN(year)) facts.add(Change.percent(year, 1) + " in einem Jahr");
        return about.shortName() + ": " + String.join(", ", facts);
    }

    private static List<String> figures(Fund fund) {
        EtfFund about = fund.about();
        List<String> facts = new ArrayList<>();
        if (about.charges() != null) facts.add("Kosten " + EtfText.charges(about.charges()) + " im Jahr");
        if (about.size() != null) facts.add("Größe " + EtfText.size(about.size()));
        if (about.distribution() != Distribution.UNKNOWN) facts.add(about.distribution() == Distribution.DISTRIBUTING ? "ausschüttend" : "thesaurierend");
        if (about.replication() == Replication.SYNTHETIC) facts.add("mit Swap");
        return facts;
    }

    // ── Comparing ───────────────────────────────────────────────

    static String compared(EtfDesk desk, String names) {
        List<String> isins = new ArrayList<>(), missing = new ArrayList<>();
        for (String name : Arrays.stream(names.split("[,;\\n]")).map(String::strip).filter(one -> !one.isEmpty()).toList()) {
            Fund fund = desk.find(name).or(() -> funds(desk, name).stream().findFirst()).orElse(null);
            if (fund == null) missing.add("„" + name + "“");
            else if (!isins.contains(fund.isin())) isins.add(fund.isin());
        }
        if (isins.isEmpty()) return missing.isEmpty() ? "Welche ETFs sollen verglichen werden? Es braucht ISINs oder Namen." : "Kein ETF gefunden zu " + String.join(", ", missing) + ".";
        List<String> few = isins.stream().limit(Lineup.MOST).toList();
        Comparison comparison = desk.await(few, PATIENCE);
        List<String> parts = new ArrayList<>();
        for (Compared one : comparison.funds()) parts.add(whole(one));
        SharedPositions positions = comparison.positions();
        if (positions.known() > 1) {
            parts.add(positions.shared() == 0 ? "Unter den zehn größten Positionen ist kein Unternehmen, das alle gemeinsam haben."
                    : "Von den zehn größten Positionen haben alle gemeinsam: " + positions.shared() + ".");
        }
        parts.add("Veränderungen sind die des Kurses ohne Ausschüttungen.");
        if (isins.size() > few.size()) parts.add("Mehr als " + Lineup.MOST + " ETFs auf einmal gehen nicht, die übrigen fehlen hier.");
        if (!missing.isEmpty()) parts.add("Nicht gefunden: " + String.join(", ", missing) + ".");
        return String.join("\n\n", parts);
    }

    private static String whole(Compared one) {
        Fund fund = one.fund();
        EtfFund about = fund.about();
        List<String> lines = new ArrayList<>();
        lines.add(about.name() + ", ISIN " + about.isin() + (about.index().isEmpty() ? "" : ", Index " + about.index()));
        List<String> figures = figures(fund);
        if (!figures.isEmpty()) lines.add(String.join(", ", figures));
        List<String> changes = new ArrayList<>();
        for (Span span : new Span[] {Span.YEAR, Span.THREE_YEARS, Span.FIVE_YEARS}) {
            double change = one.course().change(span);
            if (!Double.isNaN(change)) changes.add(span.label() + " " + Change.percent(change, 1));
        }
        double fall = one.course().deepestFall(Span.YEAR);
        if (!Double.isNaN(fall)) changes.add("größter Rückgang im letzten Jahr " + Change.percent(fall, 0));
        lines.add(changes.isEmpty() ? "Kurse sind noch nicht da." : String.join(", ", changes));
        lines.add(FundCompare.gap(one).tip().replace("\n", " "));
        EtfPositions.Holdings inside = one.inside();
        if (inside != null) {
            lines.add("Größte Positionen, zusammen " + EtfText.share(inside.share()) + ": " + inside.largest().stream().limit(LARGEST)
                    .map(position -> position.name() + " " + EtfText.share(position.weight())).collect(Collectors.joining(", ")));
        }
        return String.join("\n", lines);
    }
}
