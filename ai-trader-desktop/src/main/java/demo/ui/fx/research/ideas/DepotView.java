package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.ideas.IdeaText;
import com.aresstack.aitrader.application.ideas.depots.AdvisorDepot;
import com.aresstack.aitrader.application.ideas.depots.AdvisorDepots;
import com.aresstack.aitrader.application.ideas.depots.DepotPoint;
import com.aresstack.aitrader.application.ideas.depots.DepotText;
import com.aresstack.aitrader.application.ideas.depots.DepotTrade;
import com.aresstack.aitrader.domain.ideas.IdeaDebate.Speech;
import demo.ui.fx.assistant.Staff;
import demo.ui.fx.ui.Facts;
import demo.ui.fx.ui.TableColumns;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableColumn;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The play money of one advisor: how it stands beside that of the other two and beside the index, what it holds and why, and
 * what it has sold. The advisor says a few words about it, which can be read aloud.
 */
final class DepotView extends BorderPane {
    private static final String INDEX = "index";

    private final Supplier<LocalDate> today;
    private final ReadAloud voice;
    private final Consumer<DepotTrade> chosen;
    private final CourseChart chart = new CourseChart("Verlauf der Beraterdepots", id -> id.equals(INDEX) ? null : IdeaList.portrait(id, CourseChart.SIGN));
    private final ShortTable<DepotTrade> sold = new ShortTable<>("depot-sold", "Verkauft", 24, trade -> trade.why().text());
    private final Label problem = IdeaList.sentence("", "idea-critical");
    private final VBox body = new VBox(8);
    private final ScrollPane scroll = new ScrollPane(body);
    private Speaker speaker;
    private AdvisorDepots all;
    private AdvisorDepot shown;

    /** @param chosen the user wants to see everything about a purchase */
    DepotView(Supplier<LocalDate> today, ReadAloud voice, Consumer<DepotTrade> chosen) {
        this.today = today;
        this.voice = voice;
        this.chosen = chosen;
        getStyleClass().add("idea-detail");
        columns();
        problem.setId("depot-voice-problem");
        voice.watch(this::spoken);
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

    private void columns() {
        TableColumn<DepotTrade, String> name = ShortTable.column("Aktie", 150, trade -> trade.security().name());
        TableColumn<DepotTrade, String> paper = ShortTable.column("Papier", 150, trade -> IdeaList.glue(DepotText.paper(trade)));
        TableColumn<DepotTrade, String> end = ShortTable.column("Ende", 100, trade -> trade.entry().outcome().state().label());
        TableColumn<DepotTrade, String> day = ShortTable.column("Verkauft am", 90, trade -> IdeaList.glue(IdeaText.day(trade.day(), today.get())));
        TableColumn<DepotTrade, Double> percent = ShortTable.result("In Prozent", 74, DepotTrade::percent);
        TableColumn<DepotTrade, Double> euros = ShortTable.amount("Ergebnis", 74, DepotTrade::result, value -> IdeaList.glue(DepotText.gain(value)));
        sold.getColumns().addAll(List.of(name, paper, end, day, percent, euros));
        TableColumns.of(sold, "ideas-depot-sold").always(name, euros).fills(name, 150).optional(paper, end, percent, day).numbers(percent, euros)
                .explain(euros, "Gewinn oder Verlust nach Gebühren.").install();
        sold.setOnMouseClicked(event -> open());
        sold.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER) open();
        });
    }

    private void open() {
        DepotTrade trade = sold.getSelectionModel().getSelectedItem();
        if (trade != null) chosen.accept(trade);
    }

    // ---- what is shown

    void show(AdvisorDepots all, AdvisorDepot depot) {
        if (depot.equals(shown) && all.equals(this.all)) return;
        boolean other = shown == null || !shown.advisor().equals(depot.advisor());
        this.all = all;
        shown = depot;
        double at = scroll.getVvalue();
        List<Node> parts = new ArrayList<>(List.of(head(), speech()));
        if (!depot.trades().isEmpty()) {
            chart.show(courses(), AdvisorDepots.START, value -> IdeaList.glue(DepotText.euros(value)));
            parts.add(new VBox(3, IdeaList.label("Verlauf", "heading"), IdeaList.label(DepotText.euros(AdvisorDepots.START) + " für jeden, nach Gebühren", "caption"), chart));
            parts.add(figures());
        }
        if (!depot.open().isEmpty()) {
            VBox held = new VBox(8, IdeaList.label("Im Depot", "heading"));
            depot.open().forEach(trade -> held.getChildren().add(position(trade)));
            parts.add(held);
        }
        if (!depot.sold().isEmpty()) {
            sold.fill(depot.sold());
            parts.add(new VBox(3, IdeaList.label("Verkauft", "heading"), sold));
        }
        body.getChildren().setAll(parts);
        scroll.setVvalue(other ? 0 : at);
    }

    private Node head() {
        Label name = IdeaList.sentence(Staff.desk().advisor(shown.advisor()).map(Advisor::title).orElse(shown.advisor()), "title-large");
        name.setId("depot-name");
        String place = DepotText.place(all, shown), begun = all.since() == null ? "" : "begonnen am " + IdeaText.day(all.since(), today.get());
        Label what = IdeaList.sentence(place.isEmpty() ? IdeaDetail.sentenceCase(begun) : place + ", " + begun, "muted");
        what.setId("depot-place");
        VBox who = new VBox(0, name, what);
        HBox.setHgrow(who, Priority.ALWAYS);
        Label value = IdeaList.figure(DepotText.euros(shown.value()), "title-large");
        value.setId("depot-value");
        VBox money = new VBox(0, value, IdeaList.figure(IdeaText.percent(shown.percent()), IdeaList.tone(shown.percent())));
        money.setAlignment(Pos.TOP_RIGHT);
        HBox head = new HBox(10, IdeaList.portrait(shown.advisor(), 44), who, money);
        head.setAlignment(Pos.CENTER_LEFT);
        return head;
    }

    /** What the advisor itself says about it. */
    private Node speech() {
        String text = DepotText.says(all, shown);
        Label words = IdeaList.sentence(text);
        words.setId("depot-speech");
        words.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(words, Priority.ALWAYS);
        speaker = new Speaker(voice, place(), List.of(new Speech(shown.advisor(), List.of(text))));
        speaker.setId("depot-read");
        HBox line = new HBox(6, words, speaker);
        line.setAlignment(Pos.TOP_LEFT);
        spoken();
        return new SpeechCard(line, problem);
    }

    private String place() {
        return "depot:" + shown.advisor();
    }

    /** A reading has begun, ended or failed. */
    private void spoken() {
        if (speaker == null) return;
        speaker.look();
        problem.setText(voice.problem(place()));
        problem.setVisible(!problem.getText().isEmpty());
        problem.setManaged(problem.isVisible());
    }

    /** The other advisors and the index behind, the one in front of the user last. */
    private List<CourseChart.Course> courses() {
        List<CourseChart.Course> lines = new ArrayList<>();
        if (!all.market().isEmpty()) lines.add(course(INDEX, all.marketName(), "third", all.market()));
        for (AdvisorDepot depot : all.depots().reversed()) {
            if (!depot.advisor().equals(shown.advisor()) && !depot.trades().isEmpty()) lines.add(course(depot.advisor(), IdeaAuthors.name(depot.advisor()), "second", depot.course()));
        }
        lines.add(course(shown.advisor(), IdeaAuthors.name(shown.advisor()), "first", shown.course()));
        return lines;
    }

    private static CourseChart.Course course(String id, String name, String style, List<DepotPoint> points) {
        return new CourseChart.Course(id, name, style, points.stream().map(point -> new CourseChart.Step(point.day(), point.value())).toList());
    }

    private Facts figures() {
        Facts facts = new Facts();
        facts.add("Guthaben").setText(IdeaList.glue(DepotText.euros(shown.cash())));
        facts.add("Im Depot").setText(IdeaText.number(shown.open().size(), 0));
        facts.add("Verkauft").setText(IdeaText.number(shown.sold().size(), 0));
        facts.add("Mit Gewinn").setText(shown.sold().isEmpty() ? "–" : IdeaText.number(shown.gains(), 0) + " von " + IdeaText.number(shown.sold().size(), 0));
        return facts;
    }

    /** What the advisor holds, with the reason it was bought for. */
    private Node position(DepotTrade trade) {
        Hyperlink name = new Hyperlink(trade.security().name());
        name.getStyleClass().add("idea-link");
        name.setOnAction(action -> chosen.accept(trade));
        name.setMinWidth(0);
        name.setMaxWidth(Double.MAX_VALUE);
        name.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(name, Priority.ALWAYS);
        String tone = IdeaList.tone(trade.percent());
        HBox head = new HBox(10, name, IdeaList.figure(IdeaText.percent(trade.percent()), tone), IdeaList.figure(DepotText.gain(trade.result()), tone));
        head.setAlignment(Pos.BASELINE_LEFT);
        Label why = IdeaList.sentence(trade.why().text());
        if (!trade.why().basis().isBlank()) why.setTooltip(IdeaList.tip(trade.why().basis()));
        return new VBox(1, head, IdeaList.sentence(DepotText.paper(trade) + ", " + DepotText.bought(trade, today.get()), "muted"), why);
    }
}
