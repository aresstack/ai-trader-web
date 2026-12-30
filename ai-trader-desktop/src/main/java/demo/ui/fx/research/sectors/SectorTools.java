package demo.ui.fx.research.sectors;

import com.aresstack.aitrader.analysis.research.screener.MarketFacts;
import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.analysis.research.sectors.Period;
import com.aresstack.aitrader.analysis.research.sectors.SectorTree;
import com.aresstack.aitrader.analysis.research.sectors.SectorTree.Level;
import com.aresstack.aitrader.analysis.research.sectors.SectorTree.Row;
import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.research.sectors.SectorFunds;
import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.ToolTopic;
import demo.ui.fx.research.screener.Change;
import demo.ui.fx.research.screener.StockMarkets;
import demo.ui.fx.research.screener.ViewMemory;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * What the advisors can ask about sectors without any window: a whole market taken apart, one sector with its strongest and
 * weakest shares, or one share beside its industry, its sector and the market.
 */
final class SectorTools {
    static final ToolTopic TOPIC = ToolTopic.of("sector", "how the industries of a market do against the whole market over a day, a week, a month and three months, "
                    + "which shares lead them and which lag behind, and whether a share falls alone or with its industry",
            "Fällt oder steigt eine Aktie, sagst du dazu, ob ihre Branche dasselbe tut.",
            "branche", "sektor", "marktkarte", "marktbreite", "einzelfall", "ganze markt", "ganzen markt");
    /** A market nobody has looked at yet is read from the stored prices within a few seconds. */
    private static final Duration PATIENCE = Duration.ofSeconds(8);
    private static final int MOST = 8;

    private SectorTools() {
    }

    static DeskTool read(SectorDesk desk, ViewMemory memory) {
        return new DeskTool("sector_read", "Vergleicht Branchen mit dem ganzen Markt über einen Tag, eine Woche, einen Monat und drei Monate. Ohne Namen kommen "
                + "alle Branchen eines Markts, mit dem Namen einer Branche ihre Teilbranchen, ihr ETF und ihre stärksten und schwächsten Aktien, mit einer Aktie "
                + "der Vergleich mit Teilbranche, Branche und Markt. Damit lässt sich sagen, ob eine Aktie allein fällt oder mit ihrer Branche.",
                List.of(new DeskTool.Parameter("market", "Der Markt, wie er in den Fenstern heißt, z. B. S&P 500, DAX oder der Name einer Watchlist. "
                                + "Ohne Angabe der Markt der Aktie, sonst der zuletzt gewählte", DeskTool.Kind.TEXT, false),
                        new DeskTool.Parameter("name", "Eine Branche oder Teilbranche, z. B. Technologie oder Halbleiter, oder eine Aktie mit Name, Kürzel oder ISIN. "
                                + "Ohne Angabe alle Branchen", DeskTool.Kind.TEXT, false)),
                arguments -> DeskToolResult.text(answer(desk, memory, text(arguments, "market"), text(arguments, "name"))));
    }

    private static String text(Map<String, Object> arguments, String name) {
        return arguments.get(name) == null ? "" : arguments.get(name).toString().strip();
    }

    static String answer(SectorDesk desk, ViewMemory memory, String market, String name) {
        StockMarkets markets = desk.stocks().markets();
        List<StockMarkets.Market> all = markets.all();
        if (all.isEmpty()) return "Es ist noch kein Markt bekannt.";
        StockMarkets.Market wanted;
        if (market.isEmpty()) {
            wanted = markets.of(name).or(() -> desk.stocks().byTicker(name).flatMap(place -> markets.find(place.market().code())))
                    .or(() -> memory.get("market").flatMap(markets::find)).orElse(all.getFirst());
        } else {
            wanted = markets.named(market).orElse(null);
            if (wanted == null) return "Den Markt „" + market + "“ gibt es hier nicht. Es gibt: " + all.stream().map(StockMarkets.Market::label).collect(Collectors.joining(", ")) + ".";
        }
        SectorTree tree = desk.await(wanted.id(), PATIENCE).orElse(null);
        if (tree == null || tree.facts().stocks().isEmpty()) return wanted.label() + ": Die Tageskurse sind noch nicht da. Nach der Anmeldung bei comdirect kommen sie von selbst.";
        String head = tree.facts().label() + ", " + (tree.facts().dayOver() ? "Schluss " : "Stand ") + BriefingText.session(tree.facts().session(), tree.facts().today())
                + ". Veränderung in Prozent, in Klammern der Abstand zum ganzen Markt in Prozentpunkten.\n";
        if (name.isEmpty()) return head + overview(tree);
        Row row = tree.named(name).or(() -> share(tree, name)).orElse(null);
        if (row == null) {
            return "„" + name + "“ ist in " + tree.facts().label() + " keine Branche und keine Aktie. Branchen: "
                    + tree.sectors().stream().map(Row::name).collect(Collectors.joining(", ")) + ".";
        }
        return head + (row.level() == Level.STOCK ? share(tree, row) : group(desk, tree, row));
    }

    private static Optional<Row> share(SectorTree tree, String name) {
        List<StockFacts> stocks = List.copyOf(tree.facts().stocks());
        return stocks.stream().filter(stock -> name.equalsIgnoreCase(stock.isin()) || name.equalsIgnoreCase(stock.symbol()) || name.equalsIgnoreCase(stock.wkn())).findFirst()
                .or(() -> stocks.stream().filter(stock -> stock.name().toLowerCase(java.util.Locale.GERMAN).contains(name.toLowerCase(java.util.Locale.GERMAN)))
                        .max(Comparator.comparingDouble(stock -> Double.isNaN(tree.facts().size(stock)) ? 0 : tree.facts().size(stock))))
                .flatMap(stock -> tree.find(stock.isin()));
    }

    private static String overview(SectorTree tree) {
        List<String> lines = new ArrayList<>(List.of(line(tree.market())));
        tree.sectors().stream().sorted(Comparator.comparingDouble((Row row) -> Double.isNaN(row.lead(Period.MONTH)) ? Double.NEGATIVE_INFINITY : row.lead(Period.MONTH)).reversed())
                .forEach(row -> lines.add(line(row)));
        return String.join("\n", lines);
    }

    private static String group(SectorDesk desk, SectorTree tree, Row row) {
        List<String> lines = new ArrayList<>(List.of(line(row)));
        tree.parent(row).ifPresent(parent -> lines.add("Gehört zu " + line(parent)));
        lines.add(line(tree.market()));
        desk.fund(row).ifPresent(fund -> lines.add("ETF auf die Branche " + fund.sector().label() + " (" + place(fund) + "): " + fund.name() + ", ISIN " + fund.isin()));
        List<Row> industries = row.rows().stream().filter(inside -> inside.level() == Level.INDUSTRY).toList();
        if (!industries.isEmpty()) lines.add("Teilbranchen:\n" + industries.stream().map(SectorTools::line).collect(Collectors.joining("\n")));
        List<Row> shares = shares(row).stream().filter(share -> !Double.isNaN(share.lead(Period.MONTH)))
                .sorted(Comparator.comparingDouble((Row share) -> share.lead(Period.MONTH)).reversed()).toList();
        if (shares.size() <= 2 * MOST) lines.add("Aktien, die stärkste des letzten Monats zuerst:\n" + lines(shares));
        else lines.add("Die stärksten Aktien des letzten Monats:\n" + lines(shares.subList(0, MOST))
                + "\nDie schwächsten Aktien des letzten Monats:\n" + lines(shares.reversed().subList(0, MOST)));
        return String.join("\n", lines);
    }

    private static String share(SectorTree tree, Row row) {
        MarketFacts facts = tree.facts();
        List<String> lines = new ArrayList<>(List.of(line(row)));
        for (Row above = tree.parent(row).orElse(null); above != null; above = tree.parent(above).orElse(null)) lines.add(line(above));
        lines.add(line(tree.market()));
        row.stock().flatMap(facts::reports).ifPresent(day -> lines.add("Nächste Quartalszahlen " + BriefingText.until(day, facts.today())));
        return String.join("\n", lines);
    }

    private static String place(SectorFunds.Fund fund) {
        return fund.region().label();
    }

    private static List<Row> shares(Row row) {
        return row.rows().stream().flatMap(inside -> inside.level() == Level.STOCK ? java.util.stream.Stream.of(inside) : shares(inside).stream()).toList();
    }

    private static String lines(List<Row> rows) {
        return rows.stream().map(SectorTools::line).collect(Collectors.joining("\n"));
    }

    /** One line, e.g. "Technologie: heute +1,2 % (+0,9), eine Woche …; 41 von 71 Aktien gestiegen". */
    private static String line(Row row) {
        String what = switch (row.level()) {
            case MARKET -> "Ganzer Markt " + row.name();
            case SECTOR, INDUSTRY -> row.name();
            case STOCK -> row.name() + row.stock().map(StockFacts::symbol).filter(symbol -> !symbol.isBlank()).map(symbol -> " (" + symbol + ")").orElse("");
        };
        String changes = Arrays.stream(Period.values()).map(period -> period.label() + " " + Change.percent(row.change(period), 1)
                + (row.level() == Level.MARKET || Double.isNaN(row.lead(period)) ? "" : " (" + Change.signed(row.lead(period), 1) + ")")).collect(Collectors.joining(", "));
        return what + ": " + changes + (row.level() == Level.STOCK || row.counted() == 0 ? "" : "; " + row.rising() + " von " + row.counted() + " Aktien am letzten Tag gestiegen");
    }
}
