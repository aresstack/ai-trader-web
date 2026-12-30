package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.ideas.IdeaResults;
import com.aresstack.aitrader.application.ideas.IdeaText;
import com.aresstack.aitrader.application.ideas.SourceChoice;
import com.aresstack.aitrader.application.ideas.TradeIdeas;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.ui.Facts;
import demo.ui.fx.ui.TableColumns;
import javafx.beans.property.SimpleObjectProperty;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/**
 * What the ideas of the book were worth: how many reached their target, what they brought compared with the market,
 * and which source, which author and which product was right. How much a source counts is decided here as well.
 */
final class BalanceView extends BorderPane {
    /** What went into each idea in the course below the figures, in euros. */
    private static final double STAKE = 1_000;

    private final Supplier<LocalDate> today;
    private final Supplier<TraderProfile> profile;
    private final BiConsumer<String, SourceChoice> choices;
    private final Label name = IdeaList.sentence("", "title-large"), what = IdeaList.sentence("", "muted"), sentence = IdeaList.sentence("", "idea-summary");
    private final CourseChart chart = new CourseChart("Verlauf der Ideen");
    private final ShortTable<TradeIdeas.SourceInfo> sources = new ShortTable<>("ideas-sources", "Quellen", 30, TradeIdeas.SourceInfo::description);
    private final ShortTable<IdeaResults.Line> authors = new ShortTable<>("ideas-authors", "Regeln und Berater", 24, line -> "");
    private final ShortTable<IdeaResults.ProductLine> products = new ShortTable<>("ideas-ways", "Aktie oder Schein", 24, line -> "");
    private final VBox body = new VBox(8);
    private final ScrollPane scroll = new ScrollPane(body);

    /** @param choices the user decides how much a source counts */
    BalanceView(Supplier<LocalDate> today, Supplier<TraderProfile> profile, BiConsumer<String, SourceChoice> choices) {
        this.today = today;
        this.profile = profile;
        this.choices = choices;
        getStyleClass().add("idea-detail");
        name.setId("balance-name");
        sentence.setId("balance-sentence");
        sourceColumns();
        authorColumns();
        productColumns();
        body.getStyleClass().add("idea-body");
        body.setFillWidth(true);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("idea-scroll");
        setCenter(scroll);
    }

    CourseChart chart() {
        return chart;
    }

    // ---- the tables

    private void sourceColumns() {
        TableColumn<TradeIdeas.SourceInfo, String> name = ShortTable.column("Quelle", 170, TradeIdeas.SourceInfo::name);
        TableColumn<TradeIdeas.SourceInfo, String> ideas = ShortTable.column("Ideen", 50, info -> closed(info.results()));
        TableColumn<TradeIdeas.SourceInfo, String> gains = ShortTable.column("Mit Gewinn", 78, info -> gains(info.results()));
        TableColumn<TradeIdeas.SourceInfo, Double> mean = ShortTable.result("Im Mittel", 70, info -> info.results() == null ? Double.NaN : info.results().mean());
        TableColumn<TradeIdeas.SourceInfo, Double> market = ShortTable.result("Index", 60, info -> info.results() == null ? Double.NaN : info.results().market());
        TableColumn<TradeIdeas.SourceInfo, Double> measured = ShortTable.result("Alte Kurse", 74,
                info -> info.measured() == null || !info.measured().enough() ? Double.NaN : info.measured().mean());
        TableColumn<TradeIdeas.SourceInfo, TradeIdeas.SourceInfo> counts = new TableColumn<>("Zählt");
        counts.setCellValueFactory(cell -> new SimpleObjectProperty<>(cell.getValue()));
        counts.setCellFactory(cells -> new Weight());
        counts.setPrefWidth(150);
        counts.setSortable(false);
        sources.getColumns().addAll(List.of(name, ideas, gains, mean, market, measured, counts));
        TableColumns.of(sources, "ideas-sources").always(name, mean, counts).fills(name, 170).optional(ideas, gains, market, measured).numbers(ideas, gains, mean, market, measured)
                .explain(ideas, "So viele Ideen dieser Quelle sind zu Ende.")
                .explain(gains, "Anteil der beendeten Ideen, die nach Kosten im Plus lagen.")
                .explain(mean, "Was eine Idee im Mittel brachte, nach Kosten.")
                .explain(market, "Was der Index im Mittel in derselben Zeit brachte.")
                .explain(measured, "Was dieselbe Regel in den gespeicherten Kursen der letzten Jahre im Mittel je Fall brachte, nach Kosten.")
                .explain(counts, "Eine Quelle, deren Ideen Geld kosten und schlechter laufen als der Index, zählt nach 15 beendeten Ideen halb und nach 30 gar nicht mehr. Du kannst anders entscheiden.")
                .install();
    }

    private void authorColumns() {
        TableColumn<IdeaResults.Line, String> name = ShortTable.column("Wer", 170, IdeaResults.Line::name);
        TableColumn<IdeaResults.Line, String> ideas = ShortTable.column("Ideen", 50, BalanceView::closed);
        TableColumn<IdeaResults.Line, String> gains = ShortTable.column("Mit Gewinn", 78, BalanceView::gains);
        TableColumn<IdeaResults.Line, Double> mean = ShortTable.result("Im Mittel", 70, IdeaResults.Line::mean);
        TableColumn<IdeaResults.Line, Double> market = ShortTable.result("Index", 60, IdeaResults.Line::market);
        authors.getColumns().addAll(List.of(name, ideas, gains, mean, market));
        TableColumns.of(authors, "ideas-authors").always(name, mean).fills(name, 170).optional(ideas, gains, market).numbers(ideas, gains, mean, market)
                .explain(name, "Wer die Idee aufgeschrieben hat.").install();
    }

    private void productColumns() {
        TableColumn<IdeaResults.ProductLine, String> name = ShortTable.column("Womit", 170, line -> line.product().label());
        TableColumn<IdeaResults.ProductLine, String> ideas = ShortTable.column("Ideen", 50, line -> IdeaText.number(line.closed(), 0));
        TableColumn<IdeaResults.ProductLine, String> gains = ShortTable.column("Mit Gewinn", 78, line -> Math.round(line.gainRate()) + " %");
        TableColumn<IdeaResults.ProductLine, Double> mean = ShortTable.result("Im Mittel", 70, IdeaResults.ProductLine::mean);
        TableColumn<IdeaResults.ProductLine, Double> worst = ShortTable.result("Schlechteste", 84, IdeaResults.ProductLine::worst);
        products.getColumns().addAll(List.of(name, ideas, gains, mean, worst));
        TableColumns.of(products, "ideas-ways").always(name, mean).fills(name, 170).optional(ideas, gains, worst).numbers(ideas, gains, mean, worst)
                .explain(name, "Was dieselben Ideen gebracht hätten, wenn du ihnen mit diesem Papier gefolgt wärst.")
                .explain(worst, "Das schlechteste einzelne Ergebnis.")
                .install();
    }

    private static String closed(IdeaResults.Line line) {
        return line == null ? "0" : IdeaText.number(line.closed(), 0);
    }

    private static String gains(IdeaResults.Line line) {
        return line == null || line.closed() == 0 ? "–" : Math.round(line.gainRate()) + " %";
    }

    /** How much a source counts, with the reason as its tooltip. */
    private final class Weight extends TableCell<TradeIdeas.SourceInfo, TradeIdeas.SourceInfo> {
        @Override protected void updateItem(TradeIdeas.SourceInfo info, boolean empty) {
            super.updateItem(info, empty);
            if (empty || info == null) {
                setGraphic(null);
                return;
            }
            ChoiceMenu<SourceChoice> menu = new ChoiceMenu<>("Wie viel „" + info.name() + "“ zählt" + (info.weight().why().isEmpty() ? "" : "\n" + info.weight().why()));
            for (SourceChoice choice : SourceChoice.values()) menu.add(choice, choice == SourceChoice.AUTOMATIC ? automatic(info) : choice.label());
            menu.setWanted(info.choice());
            menu.setId("ideas-weight-" + info.id());
            menu.getStyleClass().add("idea-weight");
            menu.setOnChosen(choice -> choices.accept(info.id(), choice));
            setGraphic(menu);
            menu.applyCss();
        }

        private static String automatic(TradeIdeas.SourceInfo info) {
            String label = SourceChoice.AUTOMATIC.label();
            if (info.choice() != SourceChoice.AUTOMATIC || info.weight().factor() == 1) return label;
            return label + (info.weight().off() ? ": aus" : ": halb");
        }
    }

    // ---- what is shown

    /**
     * @param title   what is counted, e.g. "Alle Ideen"
     * @param entries the ideas that are counted
     * @param counted their results
     * @param all     every source, or empty when only one of them is counted
     */
    void show(String title, Collection<IdeaEntry> entries, IdeaResults counted, List<TradeIdeas.SourceInfo> all) {
        double at = scroll.getVvalue();
        IdeaResults.Line line = counted.all();
        name.setText(title);
        what.setText(entries.stream().map(entry -> LocalDate.ofInstant(entry.idea().createdAt(), IdeasView.ZONE)).min(Comparator.naturalOrder())
                .map(first -> IdeaText.count(entries.size(), "Idee", "Ideen") + " seit dem " + IdeaText.day(first, today.get())).orElse("Noch keine Idee"));
        sentence.setText(IdeaList.glue(verdict(line)));
        List<Node> parts = new ArrayList<>(List.of(new VBox(0, name, what), sentence));
        if (line.closed() > 0) {
            parts.add(figures(line));
            Label stake = IdeaList.label(IdeaText.number(STAKE, 0) + " € in jede Idee, nach Kosten", "caption");
            chart.show(courses(entries), 0, BalanceView::euros);
            parts.add(new VBox(3, IdeaList.label("Verlauf", "heading"), stake, chart));
        }
        if (!all.isEmpty()) {
            sources.fill(all);
            parts.add(section(sources));
        }
        if (!all.isEmpty() && counted.authors().size() > 1) {
            authors.fill(counted.authors());
            parts.add(section(authors));
        }
        if (!counted.products().isEmpty()) {
            List<IdeaResults.ProductLine> ways = new ArrayList<>(counted.products());
            ways.sort(Comparator.comparing((IdeaResults.ProductLine way) -> way.product() != profile.get().preferred()).thenComparing(IdeaResults.ProductLine::product));
            products.fill(ways);
            parts.add(section(products));
        }
        body.getChildren().setAll(parts);
        scroll.setVvalue(at);
    }

    private static Node section(ShortTable<?> table) {
        return new VBox(3, IdeaList.label(table.getAccessibleText(), "heading"), table);
    }

    /** What the figures mean, in one or two sentences. */
    private static String verdict(IdeaResults.Line line) {
        if (line.closed() == 0) return line.open() == 0 ? "Hier steht, was aus jeder Idee wurde." : "Noch ist keine Idee zu Ende.";
        String text = "Eine Idee brachte im Mittel " + IdeaText.percent(line.mean()) + " nach Kosten"
                + (Double.isNaN(line.market()) ? "." : ", der Index in derselben Zeit " + IdeaText.percent(line.market()) + ".");
        return line.enough() ? text : text + " " + (line.closed() == 1 ? "Eine beendete Idee ist" : IdeaText.number(line.closed(), 0) + " beendete Ideen sind")
                + " aber noch zu wenig für ein Urteil.";
    }

    private static Facts figures(IdeaResults.Line line) {
        Facts facts = new Facts();
        facts.add("Beendet").setText(IdeaText.number(line.closed(), 0));
        facts.add("Laufen noch").setText(IdeaText.number(line.open(), 0));
        facts.add("Ziel erreicht").setText(share(line.targets(), line));
        facts.add("Stopp erreicht").setText(share(line.stops(), line));
        facts.add("Zeit abgelaufen").setText(share(line.expired(), line));
        facts.add("Mit Gewinn").setText(IdeaList.glue(Math.round(line.gainRate()) + " %"));
        return facts;
    }

    private static String share(int part, IdeaResults.Line line) {
        return IdeaList.glue(IdeaText.number(part, 0) + " (" + Math.round(part * 100.0 / line.closed()) + " %)");
    }

    private static String euros(double value) {
        long rounded = Math.round(value);
        return IdeaList.glue((rounded > 0 ? "+" : rounded < 0 ? "−" : "") + IdeaText.number(Math.abs(rounded), 0) + " €");
    }

    /** The market behind, the ideas in front, both from the day the first of the ended ideas was written down. */
    private static List<CourseChart.Course> courses(Collection<IdeaEntry> entries) {
        List<IdeaResults.Point> points = IdeaResults.course(entries);
        LocalDate begin = entries.stream().filter(entry -> !entry.open()).map(entry -> entry.idea().session()).min(Comparator.naturalOrder()).orElseThrow();
        List<CourseChart.Step> ideas = new ArrayList<>(List.of(new CourseChart.Step(begin, 0))), market = new ArrayList<>(ideas);
        for (IdeaResults.Point point : points) {
            ideas.add(new CourseChart.Step(point.day(), point.ideas() / 100 * STAKE));
            if (!Double.isNaN(point.market())) market.add(new CourseChart.Step(point.day(), point.market() / 100 * STAKE));
        }
        List<CourseChart.Course> all = new ArrayList<>();
        if (market.size() > 1) all.add(new CourseChart.Course("market", "Index", "second", market));
        all.add(new CourseChart.Course("ideas", "Ideen", "first", ideas));
        return all;
    }
}
