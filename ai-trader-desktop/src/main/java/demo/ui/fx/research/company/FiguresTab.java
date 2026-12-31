package demo.ui.fx.research.company;

import com.aresstack.aitrader.application.briefing.BriefingFacts;
import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.briefing.PageCurrency;
import com.aresstack.aitrader.application.briefing.PriceSpans;
import com.aresstack.aitrader.application.briefing.SecurityForm;
import com.aresstack.aitrader.application.briefing.StockBriefing;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.research.statistics.SecurityStatistics;
import com.aresstack.aitrader.application.workspace.CompanyTab;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.statistics.MarketBeta;
import com.aresstack.aitrader.domain.statistics.SpanRisk;
import demo.ui.fx.informer.FundamentalChartView;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.research.briefing.Bits;
import demo.ui.fx.ui.RangeBar;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * What the price has done over six spans, next to the index of its market, and how strongly it fluctuates; below it the
 * company's own figures over the years as a chart. Works for everything that has a price, also for an index.
 */
final class FiguresTab extends TabContent {
    private static final double ROW = 27, HEAD = 24, BESIDE = 900, CHART = 360, MOST = 640;
    /** How many pieces are traded a day; an index has none. */
    private static final ColumnPlan.Column TRADED = ColumnPlan.Column.numbers(1, 56, 120);
    private static final List<ColumnPlan.Column> MEANS = List.of(ColumnPlan.Column.words(0, 58, 130), ColumnPlan.Column.numbers(0, 56, 120), ColumnPlan.Column.numbers(0, 50, 120), TRADED);

    /** One span in words; an empty text is not known. */
    private record Row(PriceSpans.Span span, boolean known, String change, int way, String lead, String low, String high, double place, String fluctuation, String together,
                       String beta, boolean telling, List<String> story) {
    }

    private record Mean(int days, String price, String distance, String volume) {
    }

    private final class Spans implements FoldList.Look<Row> {
        @Override public Object key(Row row) {
            return row.span();
        }

        @Override public Region line(Row row) {
            return new Line(plan, ROW, cells(row));
        }

        @Override public void fill(Region line, Row row) {
            ((Line) line).cells(List.of(cells(row)));
        }

        @Override public Region details(Row row) {
            VBox told = new VBox(5);
            refill(told, row);
            return told;
        }

        @Override public void refill(Region details, Row row) {
            ((VBox) details).getChildren().setAll(row.story().stream().map(text -> Bits.wrapped(text, "second")).toList());
        }

        @Override public void fit(double width, List<Region> lines) {
            FiguresTab.fit(plan, head, width, lines);
        }
    }

    private final class Means implements FoldList.Look<Mean> {
        @Override public Object key(Mean mean) {
            return mean.days();
        }

        @Override public Region line(Mean mean) {
            return new Line(meanPlan, ROW, cells(mean));
        }

        @Override public void fill(Region line, Mean mean) {
            ((Line) line).cells(List.of(cells(mean)));
        }

        @Override public boolean opens(Mean mean) {
            return false;
        }

        @Override public String style(Mean mean) {
            return "plain";
        }

        @Override public Region details(Mean mean) {
            return new Region();
        }

        @Override public void fit(double width, List<Region> lines) {
            FiguresTab.fit(meanPlan, meanHead, width, lines);
        }
    }

    // In a narrow window the comparison leaves before the range does, and beta before the fluctuation.
    private final ColumnPlan plan = new ColumnPlan(ColumnPlan.Column.words(0, 58, 110), ColumnPlan.Column.numbers(0, 56, 100), ColumnPlan.Column.numbers(2, 50, 110),
            ColumnPlan.Column.numbers(1, 50, 100), ColumnPlan.Column.words(6, 60, 130), ColumnPlan.Column.numbers(1, 50, 100), ColumnPlan.Column.numbers(3, 50, 100),
            ColumnPlan.Column.numbers(5, 50, 100), ColumnPlan.Column.numbers(4, 40, 80));
    private final Label prices = Bits.text("", "column-name"), against = Bits.whole("", "column-name");
    private final Line head = new Line(plan, HEAD);
    private final FoldList<Row> spans = new FoldList<>(new Spans());
    private final ColumnPlan meanPlan = new ColumnPlan(MEANS.toArray(ColumnPlan.Column[]::new));
    private final Line meanHead = new Line(meanPlan, HEAD, name("Durchschnitt", "Durchschnitt der letzten Handelstage"), name("Ø Kurs", "Der Kurs im Schnitt dieser Tage"),
            name("Abstand", "So weit steht der Kurs heute über oder unter diesem Schnitt. Über dem Schnitt der letzten 250 Tage gilt er als im Aufwärtstrend."),
            name("Ø Stück am Tag", "So viele Stücke wurden im Schnitt an einem Tag gehandelt. Bei wenigen lässt sich eine größere Zahl schwerer verkaufen."));
    private final FoldList<Mean> means = new FoldList<>(new Means());
    private final Label answer = Bits.wrapped("", "card-answer");
    private final Label form = Bits.wrapped("", "second");
    private final Hyperlink instead = new Hyperlink();
    private final FlowPane other = new FlowPane(8, 0, form, instead);
    private final VBox top = new VBox(3, answer, other);
    private final VBox averages = new VBox(meanHead, means);
    private final VBox chart = new VBox();
    private final ScrollPane root = sheet(new VBox(top, new Beside(BESIDE, 0.63, 28, new VBox(head, spans), averages), chart));

    private FundamentalChartView figures;
    /** The years of the chart, for an advisor. */
    private Presentable years;
    private Instrument drawn;
    private CompanyAnswers shown;
    private List<SpanRisk> risks = List.of();
    /** What the risks were asked for: the security and its newest trading day. */
    private Object measured, isin;
    private boolean closed;

    FiguresTab(CompanyPage page) {
        super(CompanyTab.FIGURES, page);
        root.setId("company-figures");
        // The chart takes what is left of a high window.
        root.setFitToHeight(true);
        VBox.setVgrow(chart, Priority.ALWAYS);
        spans.setId("company-spans-table");
        means.setId("company-averages-table");
        means.setFocusTraversable(false);
        top.getStyleClass().add("tab-top");
        head.getStyleClass().add("list-head");
        meanHead.getStyleClass().add("list-head");
        chart.getStyleClass().add("tab-chart");
        head.cells(List.of(prices, name("Veränderung", "So viel hat sich der Kurs seitdem bewegt. Heißt auch Performance."), against, name("Tief", "Der tiefste Kurs in dieser Zeit"),
                Bits.text("", "column-name"), name("Hoch", "Der höchste Kurs in dieser Zeit"),
                name("Schwankung", "Wie stark der Kurs schwankt, auf ein Jahr gerechnet. Heißt auch Volatilität."),
                name("Gleichlauf", "Wie ähnlich sich Kurs und Index bewegen: 1 ist genau gleich, 0 ganz unabhängig. Heißt auch Korrelation."),
                name("Beta", "Um wie viel Prozent sich der Kurs im Schnitt bewegt, wenn sich der Index um 1 % bewegt.")));
    }

    private static Label name(String text, String explanation) {
        return Bits.tip(Bits.whole(text, "column-name"), explanation);
    }

    private static void fit(ColumnPlan plan, Line head, double width, List<Region> lines) {
        List<Line> all = new ArrayList<>(List.of(head));
        lines.forEach(line -> all.add((Line) line));
        int before = plan.layout();
        plan.measure(all);
        plan.fit(width);
        if (plan.layout() != before) Platform.runLater(head::requestLayout);
    }

    @Override Region node() {
        return root;
    }

    // ── The answers ───────────────────────────────────────────

    @Override boolean show(CompanyAnswers answers) {
        shown = answers;
        boolean company = answers.form() == SecurityForm.STOCK;
        PriceSpans known = answers.spans();
        if (known.isEmpty() && answers.balance().isEmpty()) return false;
        measure(answers);
        StockBriefing briefing = answers.briefing();
        PageCurrency money = page.currency();
        String index = index(answers), sentence = known.sentence(index);
        answer.setText(sentence.isEmpty() ? "" : sentence + ".");
        Bits.show(answer, !sentence.isEmpty());
        explain(answers.form());
        Bits.show(top, !sentence.isEmpty() || other.isManaged());
        String currency = briefing.currency(), shownIn = money.shown(BigDecimal.ONE, currency).currency();
        prices.setText(answers.form() == SecurityForm.INDEX || shownIn.isBlank() ? "" : "Kurse in " + BriefingText.sign(shownIn));
        against.setText(index.isEmpty() ? "" : "gegen " + index);
        Bits.tip(against, index.isEmpty() ? "" : "Um so viele Prozentpunkte lief der Kurs besser oder schlechter als der " + index + ".");
        columns(!index.isEmpty(), risks.stream().anyMatch(risk -> risk.market() != null), !risks.isEmpty());
        spans.show(rows(answers));
        meanPlan.columns(known.averages().stream().anyMatch(mean -> mean.volume() != null) ? MEANS : MEANS.stream().map(column -> column == TRADED ? ColumnPlan.Column.NONE : column).toList());
        means.show(means(answers));
        Bits.show(averages, !known.averages().isEmpty());
        Bits.show(head, !known.isEmpty());
        Bits.show(spans, !known.isEmpty());
        // A single year is no course of time, and the chart knows no quarters.
        chart(company && answers.balance().years().stream().filter(year -> !year.running()).count() > 1 && !answers.balance().quarters() ? briefing.subject().company() : null);
        return true;
    }

    /** The name of the index the price is compared with; empty without one. */
    private static String index(CompanyAnswers answers) {
        return answers.spans().compared() ? answers.briefing().facts().value(BriefingFacts.MARKET).map(BriefingFacts.Compared::name).orElse("") : "";
    }

    private List<Row> rows(CompanyAnswers answers) {
        if (answers.spans().isEmpty()) return List.of();
        String index = index(answers);
        return answers.spans().moves().stream().map(move -> row(move, answers.briefing(), page.currency(), index)).toList();
    }

    private List<Mean> means(CompanyAnswers answers) {
        return answers.spans().averages().stream().map(mean -> mean(mean, page.currency(), answers.briefing().currency())).toList();
    }

    @Override List<Mark> marks(CompanyAnswers answers) {
        List<Mark> marks = new ArrayList<>();
        for (Row row : rows(answers)) marks.add(Mark.row(row.span().label(), row.span().label() + ": " + String.join(" ", row.story()), spans, row.span()));
        for (Mean mean : means(answers)) {
            marks.add(Mark.row("Schnitt " + mean.days() + " Tage", "Schnitt der letzten " + mean.days() + " Handelstage: " + mean.price() + ", der Kurs steht " + mean.distance() + " dazu"
                    + (mean.volume().isEmpty() ? "" : ", gehandelt " + mean.volume() + " Stück am Tag"), means, mean.days()));
        }
        if (figures != null && chart.isManaged()) for (Presentable.Item year : years.items()) {
            marks.add(new Mark("Jahr " + year.id(), year.text(), () -> {
                reveal(chart);
                return years.show(year.id());
            }));
        }
        return marks;
    }

    @Override void release() {
        if (years != null) years.release();
    }

    /** Columns without a single value would only take room. */
    private void columns(boolean compared, boolean beta, boolean measuredAny) {
        plan.columns(List.of(ColumnPlan.Column.words(0, 58, 110), ColumnPlan.Column.numbers(0, 56, 100), compared ? ColumnPlan.Column.numbers(2, 50, 110) : ColumnPlan.Column.NONE,
                ColumnPlan.Column.numbers(1, 50, 100), ColumnPlan.Column.words(6, 60, 130), ColumnPlan.Column.numbers(1, 50, 100),
                measuredAny ? ColumnPlan.Column.numbers(3, 50, 100) : ColumnPlan.Column.NONE, beta ? ColumnPlan.Column.numbers(5, 50, 100) : ColumnPlan.Column.NONE,
                beta ? ColumnPlan.Column.numbers(4, 40, 80) : ColumnPlan.Column.NONE));
    }

    private Row row(PriceSpans.Move move, StockBriefing briefing, PageCurrency money, String index) {
        SpanRisk risk = risks.stream().filter(one -> one.sessions() == move.span().sessions()).findFirst().orElse(null);
        MarketBeta market = risk == null ? null : risk.market();
        if (!move.known()) return new Row(move.span(), false, "", 0, "", "", "", Double.NaN, "", "", "", false, List.of("So lange wird das Wertpapier hier noch nicht gehandelt."));
        PageCurrency.Amount low = money.shown(move.low(), briefing.currency()), high = money.shown(move.high(), briefing.currency());
        double from = move.low().doubleValue(), to = move.high().doubleValue(), now = briefing.price() == null ? briefing.bars().getLast().close().doubleValue() : briefing.price().doubleValue();
        return new Row(move.span(), true, BriefingText.signed(move.percent()), Math.abs(move.percent()) < 0.05 ? 0 : move.percent() > 0 ? 1 : -1,
                move.lead().isEmpty() ? "" : points(move.lead().getAsDouble()), BriefingText.price(low.value(), ""), BriefingText.price(high.value(), ""),
                to > from ? Math.max(0, Math.min(1, (now - from) / (to - from))) : Double.NaN, risk == null ? "" : BriefingText.number(risk.volatility() * 100, 0) + " %",
                market == null ? "" : decimals(market.correlation(), 2), market == null ? "" : decimals(market.beta(), 1), risk != null && risk.telling(),
                story(move, low, high, risk, index, briefing.today()));
    }

    private static String points(double value) {
        String text = BriefingText.number(Math.abs(value), 1);
        return (text.equals("0") ? "" : value < 0 ? "−" : "+") + text;
    }

    private static String decimals(double value, int decimals) {
        return String.format(java.util.Locale.GERMANY, "%." + decimals + "f", value).replace('-', '−');
    }

    private static List<String> story(PriceSpans.Move move, PageCurrency.Amount low, PageCurrency.Amount high, SpanRisk risk, String index, LocalDate today) {
        List<String> story = new ArrayList<>();
        String change = "Seit dem " + BriefingText.day(move.since(), today) + ": " + BriefingText.signed(move.percent()) + ".";
        if (move.index() != null && !index.isEmpty()) {
            double lead = move.lead().orElse(0);
            change += " Der " + index + " kam in derselben Zeit auf " + BriefingText.signed(move.index()) + (Math.abs(lead) < 0.05 ? "." : ", das sind "
                    + BriefingText.number(Math.abs(lead), 1) + " Prozentpunkte " + (lead > 0 ? "weniger." : "mehr."));
        }
        story.add(change);
        story.add("Der tiefste Kurs war " + low.text() + " am " + BriefingText.day(move.lowOn(), today) + ", der höchste " + high.text() + " am " + BriefingText.day(move.highOn(), today) + ".");
        if (risk == null) return story;
        story.add("Schwankung " + BriefingText.number(risk.volatility() * 100, 0) + " %: So stark schwankte der Kurs, auf ein Jahr gerechnet. "
                + (risk.telling() ? "Unter 20 % gilt als ruhig, über 40 % als wild." : "Aus so wenigen Tagen sagt das noch nicht viel."));
        MarketBeta market = risk.market();
        if (market == null) return story;
        String name = market.index().isBlank() ? index.isBlank() ? "Index" : index : market.index();
        story.add("Beta " + decimals(market.beta(), 1) + ": Bewegt sich der " + name + " um 1 %, bewegt sich dieser Kurs im Schnitt um " + decimals(market.beta(), 1) + " %. Gleichlauf "
                + decimals(market.correlation(), 2) + ": " + (market.correlation() >= 0.6 ? "Beide laufen meist in dieselbe Richtung." : market.correlation() >= 0.3
                ? "Beide laufen oft in dieselbe Richtung." : "Der Kurs läuft weitgehend unabhängig, Beta sagt deshalb wenig."));
        return story;
    }

    private static Mean mean(PriceSpans.Average average, PageCurrency money, String currency) {
        return new Mean(average.sessions(), BriefingText.price(money.shown(average.price(), currency).value(), ""), BriefingText.signed(average.percent()),
                average.volume() == null ? "" : BriefingText.money(BigDecimal.valueOf(Math.round(average.volume())), ""));
    }

    // ── Rows ──────────────────────────────────────────────────

    private static Node[] cells(Row row) {
        Label change = Bits.whole(row.known() ? row.change() : "–", row.known() ? "figure-strong" : "missing");
        if (row.way() != 0) change.getStyleClass().add(row.way() > 0 ? "price-up" : "price-down");
        RangeBar range = new RangeBar();
        boolean known = !Double.isNaN(row.place());
        if (known) range.set(0, row.place(), 1);
        Bits.tip(range, "Hier steht der Kurs heute zwischen Tief und Hoch.");
        String style = row.telling() ? "list-figure" : "missing";
        return new Node[]{Bits.whole(row.span().label(), "list-name"), change, value(row.lead(), "list-figure"), value(row.low(), "list-figure"), known ? range : new Region(), value(row.high(), "list-figure"),
                value(row.fluctuation(), style), value(row.together(), style), value(row.beta(), style)};
    }

    private static Node[] cells(Mean mean) {
        return new Node[]{Bits.whole(mean.days() + " Tage", "list-name"), Bits.whole(mean.price(), "figure-strong"), Bits.whole(mean.distance(), "list-figure"), value(mean.volume(), "list-figure")};
    }

    private static Label value(String text, String style) {
        return text.isEmpty() ? Bits.whole("–", "missing") : Bits.whole(text, style);
    }

    /** Why there is no balance sheet here, and where to go instead. */
    private void explain(SecurityForm kind) {
        String text = kind == null ? "" : switch (kind) {
            case INDEX -> "Ein Index ist keine Firma. Bilanz, Dividende und Analysten gibt es bei den Aktien darin.";
            case FUND -> "Ein Fonds ist keine Firma. Bilanz, Dividende und Analysten gibt es bei den Aktien darin.";
            case OTHER -> "Das ist keine Firma, deshalb gibt es keine Bilanz und keine Analysten.";
            default -> "";
        };
        form.setText(text);
        instead.setText(kind == SecurityForm.INDEX ? "Aktien ansehen" : "Was er enthält");
        instead.setOnAction(event -> page.open(kind == SecurityForm.INDEX ? PanelKind.INDICES : PanelKind.STOCK_BRIEFING));
        Bits.show(instead, kind == SecurityForm.INDEX || kind == SecurityForm.FUND);
        Bits.show(other, !text.isEmpty());
    }

    // ── The figures over the years ────────────────────────────

    private void chart(Instrument company) {
        Bits.show(chart, company != null);
        if (company == null) return;
        if (figures == null) {
            figures = new FundamentalChartView(page.desk().context(), page.desk().clock());
            years = figures.presentation();
            figures.setPrefHeight(CHART);
            figures.setMinHeight(CHART);
            figures.setMaxHeight(MOST);
            VBox.setVgrow(figures, Priority.ALWAYS);
            chart.getChildren().setAll(figures);
        }
        // It hears of new figures itself; asked again it would read the prices anew.
        if (company.equals(drawn)) return;
        drawn = company;
        figures.show(company, null);
    }

    // ── Fluctuation and beta ──────────────────────────────────

    /** They read the index over years the first time, so they come a moment after the rest. */
    private void measure(CompanyAnswers answers) {
        Instrument company = answers.briefing().subject().company();
        List<DailyBar> bars = answers.briefing().bars();
        if (company == null || company.isin().isBlank() || bars.isEmpty()) return;
        String wanted = company.isin().strip();
        Object of = List.of(wanted, bars.getLast().session());
        if (of.equals(measured)) return;
        if (!wanted.equals(isin)) risks = List.of();
        measured = of;
        isin = wanted;
        HomeMarket home = answers.briefing().subject().home();
        SecurityStatistics statistics = page.desk().context().research().find(SecurityStatistics.class).orElse(null);
        if (statistics == null) return;
        page.desk().context().worker().execute(() -> {
            List<SpanRisk> found;
            try {
                found = statistics.risks(wanted, home);
            } catch (RuntimeException unavailable) {
                found = List.of();
            }
            List<SpanRisk> next = List.copyOf(found);
            Platform.runLater(() -> {
                if (closed || !Objects.equals(of, measured) || next.equals(risks)) return;
                risks = next;
                if (shown != null) show(shown);
            });
        });
    }

    // ── The tab ───────────────────────────────────────────────

    @Override void refresh() {
        measured = null;
        if (figures != null && chart.isManaged()) figures.refresh();
    }

    @Override String what() {
        return "Kurse";
    }

    @Override String none(CompanyAnswers answers) {
        return "Zu diesem Wertpapier sind keine Tageskurse bekannt.";
    }

    @Override BriefingFacts.Part<?> part() {
        return BriefingFacts.PRICES;
    }

    @Override Origin origin(CompanyAnswers answers) {
        Instant at = answers.briefing().facts().fact(BriefingFacts.PRICES).at();
        return answers.spans().isEmpty() ? answers.figuresFrom() : new Origin(at, "Tageskurse vom Broker", "");
    }

    @Override void close() {
        closed = true;
        if (figures != null) figures.close();
    }
}
