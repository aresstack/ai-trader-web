package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.ideas.IdeaResults;
import com.aresstack.aitrader.application.ideas.IdeaText;
import com.aresstack.aitrader.application.ideas.depots.AdvisorDepot;
import com.aresstack.aitrader.application.ideas.depots.DepotText;
import com.aresstack.aitrader.application.ideas.depots.DepotTrade;
import com.aresstack.aitrader.domain.ideas.IdeaDirection;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.IdeaOutcome;
import com.aresstack.aitrader.domain.ideas.IdeaProduct;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import com.aresstack.aitrader.domain.ideas.WatchIdea;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import demo.ui.fx.assistant.AdvisorPortrait;
import demo.ui.fx.assistant.Staff;
import demo.ui.fx.setup.report.Confidential;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.event.EventTarget;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * What to buy, what to do with what one has and what to watch, below each other; a card for every idea. The idea book
 * uses the same list: its balance first, then the ideas that still run and those that have ended. So do the practice depots
 * of the advisors: a card for each of the three, then what they bought and sold.
 */
final class IdeaList extends ListView<BoardLine> {
    /** Left and right of a card, and the room a scroll bar may take. */
    private static final double AROUND = 16;
    /** The space between a number and its unit, or between a day and its month. */
    private static final Pattern UNIT = Pattern.compile("(?<=\\d) (?=[%€$£]|Mio\\.|Mrd\\.)|(?<=\\d\\.) (?=Jan|Feb|März|Apr|Mai|Jun|Jul|Aug|Sep|Okt|Nov|Dez)|(?<=Mio\\.|Mrd\\.) (?=[€$£])");

    /** What a card can ask the window for. */
    interface Actions {
        void showAgain(IdeaEntry entry);

        void watch(WatchIdea watch);

        /** Whether an alarm waits for this condition. */
        boolean watched(WatchIdea watch);

        /** What the user calls an idea source. */
        String source(String id);

        /** Opens the menu of what can be done with the security of a line, at this place of the screen. */
        void menu(BoardLine line, double x, double y);
    }

    private final Courses courses;
    private final Supplier<LocalDate> today;
    private final Supplier<TraderProfile> profile;
    private final Actions actions;
    private final ReadOnlyObjectWrapper<BoardLine> chosen = new ReadOnlyObjectWrapper<>();
    private boolean filling;
    /** Whether the user chose the line, or whoever showed it to them; else a better one may take its place. */
    private boolean meant;

    IdeaList(Courses courses, Supplier<LocalDate> today, Supplier<TraderProfile> profile, Actions actions) {
        this.courses = courses;
        this.today = today;
        this.profile = profile;
        this.actions = actions;
        setId("ideas-list");
        setAccessibleText("Ideen");
        getStyleClass().add("idea-list");
        setCellFactory(list -> new Cell());
        getSelectionModel().selectedIndexProperty().addListener((observable, before, after) -> {
            if (!filling) chosen(before.intValue(), after.intValue());
        });
        // The key for menus is about the line that is marked, the mouse about the one below it.
        setOnContextMenuRequested(event -> (event.isKeyboardTrigger() ? Optional.ofNullable(chosen.get()) : under(event.getTarget()))
                .filter(line -> line.security() != null).ifPresent(line -> {
                    actions.menu(line, event.getScreenX(), event.getScreenY());
                    event.consume();
                }));
    }

    /** The line a node of the list belongs to, e.g. the one the mouse is on. */
    Optional<BoardLine> under(EventTarget part) {
        for (Node node = part instanceof Node hit ? hit : null; node != null && node != this; node = node.getParent()) {
            if (node instanceof Cell cell) return Optional.ofNullable(cell.getItem());
        }
        return Optional.empty();
    }

    /** What the user looks at; it stays when only figures change. */
    ReadOnlyObjectProperty<BoardLine> chosenProperty() {
        return chosen.getReadOnlyProperty();
    }

    /** Headings are passed over, in the direction the user came from. */
    private void chosen(int before, int after) {
        if (after < 0 || after >= getItems().size()) return;
        if (getItems().get(after).selectable()) {
            meant = true;
            chosen.set(getItems().get(after));
            return;
        }
        int step = before >= 0 && before < after ? 1 : before > after ? -1 : 1;
        int next = after;
        while (next >= 0 && next < getItems().size() && !getItems().get(next).selectable()) next += step;
        int target = next < 0 || next >= getItems().size() ? before : next;
        javafx.application.Platform.runLater(() -> {
            if (target >= 0 && target < getItems().size() && getItems().get(target).selectable()) getSelectionModel().select(target);
            else getSelectionModel().clearSelection();
        });
    }

    /** @param wanted what to choose; empty keeps what is chosen, or takes the first line there is */
    void show(List<BoardLine> lines, Optional<Predicate<BoardLine>> wanted) {
        BoardLine kept = meant ? chosen.get() : null;
        int index = wanted.map(test -> first(lines, test)).orElse(-1);
        if (index >= 0) meant = true;
        if (index < 0 && kept != null) index = first(lines, line -> line.key().equals(kept.key()));
        // An idea that was bought is a position now, and one that was watched may have become an idea.
        if (index < 0 && kept != null && kept.security() != null) index = first(lines, line -> line.security() != null && line.security().same(kept.security()));
        if (index < 0) {
            meant = false;
            index = first(lines, line -> true);
        }
        filling = true;
        try {
            if (!getItems().equals(lines)) getItems().setAll(lines);
            if (index < 0) getSelectionModel().clearSelection();
            else if (getSelectionModel().getSelectedIndex() != index) getSelectionModel().clearAndSelect(index);
        } finally {
            filling = false;
        }
        chosen.set(index < 0 ? null : lines.get(index));
        if (wanted.isPresent() && index > 0) scrollTo(Math.max(0, index - 1));
    }

    /** Chooses the line with this key as if the user had clicked it. */
    void choose(String key) {
        int index = first(getItems(), line -> line.key().equals(key));
        if (index < 0) return;
        getSelectionModel().clearAndSelect(index);
        scrollTo(Math.max(0, index - 1));
    }

    private static int first(List<BoardLine> lines, Predicate<BoardLine> test) {
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).selectable() && test.test(lines.get(i))) return i;
        }
        return -1;
    }

    /** Draws the cards anew, e.g. after an alarm was set or another kind of product became the preferred one. */
    void redraw() {
        refresh();
    }

    // ---- the cards

    private final class Cell extends ListCell<BoardLine> {
        @Override protected void updateItem(BoardLine line, boolean empty) {
            super.updateItem(line, empty);
            setText(null);
            getStyleClass().removeAll("idea-heading", "idea-quiet");
            setTooltip(null);
            if (empty || line == null) {
                setGraphic(null);
                return;
            }
            if (line instanceof BoardLine.Heading) getStyleClass().add("idea-heading");
            else if (!line.selectable()) getStyleClass().add("idea-quiet");
            Card card = new Card(node(line));
            setGraphic(card);
            // Measured in the middle of a layout pass: a label that does not know its style yet would count as nothing,
            // and the pass would not hear of it any more when it does.
            card.applyCss();
        }

        private Node node(BoardLine line) {
            return switch (line) {
                case BoardLine.Heading heading -> heading(heading);
                case BoardLine.Buy buy -> buy(buy.entry());
                case BoardLine.Held held -> held(held.advice());
                case BoardLine.Watched watched -> watched(watched.watch());
                case BoardLine.PutAside aside -> aside(aside.entry());
                case BoardLine.Balance balance -> balance(balance);
                case BoardLine.Past past -> past(past.entry());
                case BoardLine.Depot depot -> depot(depot);
                case BoardLine.Deal deal -> deal(deal.trades());
                case BoardLine.Nothing nothing -> nothing(nothing);
            };
        }
    }

    /** As wide as the list and as high as its text then needs; a list asks its cells for their height only. */
    private final class Card extends VBox {
        Card(Node content) {
            getChildren().add(content);
            getStyleClass().add("idea-card");
            prefWidthProperty().bind(IdeaList.this.widthProperty().subtract(AROUND));
            setMinWidth(0);
        }

        @Override protected double computePrefHeight(double width) {
            return super.computePrefHeight(width < 0 ? Math.max(120, IdeaList.this.getWidth() - AROUND) : width);
        }

        @Override protected double computeMinHeight(double width) {
            return computePrefHeight(width);
        }
    }

    /** The course of the share with words beside it, or the words alone where they would become a column of syllables. */
    private static final class Pictured extends Region {
        private static final double WIDTH = 116, HEIGHT = 38, GAP = 8, WORDS = 150;
        private final IdeaChart chart;
        private final Region words;

        Pictured(IdeaChart chart, Region words) {
            this.chart = chart;
            this.words = words;
            getChildren().addAll(chart, words);
            setMinWidth(0);
        }

        /** What the chart takes of a width. */
        private static double taken(double width) {
            return width - WIDTH - GAP < WORDS ? 0 : WIDTH + GAP;
        }

        @Override public Orientation getContentBias() {
            return Orientation.HORIZONTAL;
        }

        @Override protected double computePrefWidth(double height) {
            return WIDTH + GAP + words.prefWidth(-1);
        }

        @Override protected double computePrefHeight(double width) {
            double all = width < 0 ? getWidth() : width, taken = taken(all);
            return Math.max(taken > 0 ? HEIGHT : 0, words.prefHeight(Math.max(1, all - taken)));
        }

        @Override protected double computeMinHeight(double width) {
            return computePrefHeight(width);
        }

        @Override protected void layoutChildren() {
            double taken = taken(getWidth()), height = words.prefHeight(Math.max(1, getWidth() - taken));
            chart.setVisible(taken > 0);
            if (taken > 0) chart.resizeRelocate(0, snapPositionY((getHeight() - HEIGHT) / 2), WIDTH, HEIGHT);
            words.resizeRelocate(taken, snapPositionY(Math.max(0, (getHeight() - height) / 2)), getWidth() - taken, height);
        }
    }

    /** Keeps a unit with its number and a month with its day, so that no line ends between them. */
    static String glue(String text) {
        return text == null ? "" : UNIT.matcher(text).replaceAll("\u00a0");
    }

    static Label label(String text, String... styles) {
        Label label = new Label(glue(text));
        label.getStyleClass().addAll(styles);
        label.setMinWidth(0);
        return label;
    }

    /** A sentence that takes the lines it needs. */
    static Label sentence(String text, String... styles) {
        Label label = label(text, styles);
        label.setWrapText(true);
        label.setMinHeight(Region.USE_PREF_SIZE);
        return label;
    }

    /** A figure is never cut; the text beside it gives way. */
    static Label figure(String text, String... styles) {
        Label label = new Label(glue(text));
        label.getStyleClass().addAll(styles);
        label.setMinWidth(Region.USE_PREF_SIZE);
        return label;
    }

    static Tooltip tip(String text) {
        Tooltip tip = new Tooltip(text);
        tip.setWrapText(true);
        tip.setMaxWidth(420);
        return tip;
    }

    private static HBox row(double gap, Node... nodes) {
        HBox row = new HBox(gap, nodes);
        row.setAlignment(Pos.BASELINE_LEFT);
        return row;
    }

    private static Node grows(Region node) {
        node.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(node, Priority.ALWAYS);
        return node;
    }

    private Node heading(BoardLine.Heading heading) {
        Label title = label(heading.title(), "heading");
        title.setTooltip(tip(heading.meaning()));
        return title;
    }

    private static Node nothing(BoardLine.Nothing nothing) {
        Label sentence = sentence(nothing.sentence(), "muted");
        if (!nothing.reason().isEmpty()) sentence.setTooltip(tip(nothing.reason()));
        return sentence;
    }

    private Node aside(IdeaEntry entry) {
        Hyperlink back = new Hyperlink("Zurückholen");
        back.setId("ideas-back");
        back.setMinWidth(Region.USE_PREF_SIZE);
        back.setOnAction(action -> actions.showAgain(entry));
        return row(6, grows(sentence(entry.idea().security().name() + " ist ausgeblendet.", "muted")), back);
    }

    private Node buy(IdeaEntry entry) {
        TradeIdea idea = entry.idea();
        VBox card = new VBox(3);
        HBox head = row(6, grows(sentence(idea.security().name(), "idea-name")));
        if (idea.direction() == IdeaDirection.FALLING) head.getChildren().add(figure("fallend", "muted"));
        if (idea.byAdvisor()) head.getChildren().add(figure("Berater " + IdeaAuthors.name(idea.author()), "muted"));
        head.getChildren().addAll(figure(IdeaText.age(LocalDate.ofInstant(idea.createdAt(), IdeasView.ZONE), today.get()), "muted"),
                figure(IdeaText.price(idea.levels().entry(), idea.security().currency()), "idea-price"));

        IdeaChart chart = chart(idea.security(), IdeaChart.Marks.of(idea));
        FlowPane odds = new FlowPane(12, 0, figure("Risiko " + IdeaText.share(idea.levels().riskPercent())),
                figure("Chance " + IdeaText.share(idea.levels().chancePercent()), "idea-strong"), figure(idea.horizon().label(), "muted"));
        Label record = sentence(IdeaText.brief(idea.record()), "muted");
        record.setTooltip(tip(IdeaText.sentence(idea.record())));

        card.getChildren().addAll(head, sentence(idea.summary()), new Pictured(chart, new VBox(1, odds, record)));
        TraderProfile.Product preferred = profile.get().preferred();
        idea.product(preferred).ifPresent(product -> card.getChildren().add(product(product)));
        return card;
    }

    private IdeaChart chart(IdeaSecurity security, IdeaChart.Marks marks) {
        IdeaChart chart = new IdeaChart(true);
        courses.ask(security, series -> {
            if (series != null) chart.show(series.bars(), marks);
        });
        return chart;
    }

    /** The product to follow an idea with, on one line where there is room, else on two. */
    private static Node product(IdeaProduct product) {
        Label name = figure(IdeaText.shortly(product), "idea-strong");
        Label odds = figure(IdeaText.odds(product));
        FlowPane line = new FlowPane(10, 0, name, odds);
        name.setTooltip(tip(IdeaText.product(product) + "\n" + IdeaText.basis(product)));
        return line;
    }

    // ---- the idea book

    /** The colour of a gain or a loss; a price that did not move has none. */
    static String tone(double percent) {
        return percent > 0.05 ? "price-up" : percent < -0.05 ? "price-down" : "muted";
    }

    private static Node balance(BoardLine.Balance balance) {
        IdeaResults.Line all = balance.results().all();
        VBox card = new VBox(2, sentence(balance.title(), "idea-name"));
        if (all.closed() == 0) {
            card.getChildren().add(sentence(all.open() == 0 ? "Noch keine Idee" : IdeaText.count(all.open(), "Idee läuft", "Ideen laufen") + ", noch keine ist zu Ende"));
            return card;
        }
        card.getChildren().addAll(sentence(IdeaText.count(all.closed(), "beendete Idee", "beendete Ideen") + ", " + Math.round(all.gainRate()) + " % mit Gewinn"),
                sentence("Im Mittel " + IdeaText.percent(all.mean()) + " nach Kosten" + (Double.isNaN(all.market()) ? "" : ", der Index " + IdeaText.percent(all.market())), "muted"));
        return card;
    }

    private Node past(IdeaEntry entry) {
        TradeIdea idea = entry.idea();
        IdeaOutcome outcome = entry.outcome();
        double result = outcome.closed() ? outcome.afterCosts() : outcome.percent();
        HBox head = row(6, grows(sentence(idea.security().name(), "idea-name")));
        if (idea.direction() == IdeaDirection.FALLING) head.getChildren().add(figure("fallend", "muted"));
        if (idea.byAdvisor()) head.getChildren().add(figure("Berater " + IdeaAuthors.name(idea.author()), "muted"));
        head.getChildren().add(figure(IdeaText.percent(result), "idea-price", tone(result)));

        LocalDate written = LocalDate.ofInstant(idea.createdAt(), IdeasView.ZONE);
        VBox words = new VBox(1, sentence(IdeaText.ended(outcome), "idea-strong"),
                sentence((idea.byAdvisor() ? "Vorschlag" : actions.source(idea.leadSource())) + " vom " + IdeaText.day(written, today.get())
                        + (entry.hidden() ? ", ausgeblendet" : ""), "muted"));
        TraderProfile.Product preferred = profile.get().preferred();
        idea.product(preferred).ifPresent(product -> outcome.product(preferred).ifPresent(brought ->
                words.getChildren().add(sentence(IdeaText.shortly(product) + ": " + IdeaText.whole(brought.percent())))));
        return new VBox(3, head, new Pictured(chart(idea.security(), IdeaChart.Marks.of(entry)), words));
    }

    // ---- the advisors' play money

    private static Node depot(BoardLine.Depot line) {
        AdvisorDepot depot = line.depot();
        HBox head = row(6, sentence(IdeaAuthors.name(depot.advisor()), "idea-name"));
        String place = DepotText.place(line.all(), depot);
        head.getChildren().addAll(grows(label(place, "muted")), figure(DepotText.euros(depot.value()), "idea-price"));
        VBox words = new VBox(1, head, row(6, grows(sentence(DepotText.counts(depot), "muted")), figure(IdeaText.percent(depot.percent()), tone(depot.percent()))));
        HBox.setHgrow(words, Priority.ALWAYS);
        HBox card = new HBox(8, portrait(depot.advisor(), 36), words);
        card.setAlignment(Pos.TOP_LEFT);
        return card;
    }

    /** The faces of all who bought it stand behind the name of the share. */
    private Node deal(List<DepotTrade> trades) {
        DepotTrade trade = trades.getFirst();
        HBox head = new HBox(4, sentence(trade.security().name(), "idea-name"));
        for (DepotTrade one : trades) head.getChildren().add(portrait(one.advisor(), 18));
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        head.getChildren().addAll(gap, figure(IdeaText.whole(trade.percent()), "idea-price", tone(trade.percent())));
        head.setAlignment(Pos.CENTER_LEFT);
        VBox card = new VBox(1, head, sentence(DepotText.paper(trade) + ", " + DepotText.standing(trade, today.get()), trade.open() ? "" : "muted"));
        if (trade.open()) card.getChildren().add(sentence(trade.why().text(), "muted"));
        return card;
    }

    /** The face of an advisor, with the name for whoever does not know it yet. */
    static Node portrait(String advisor, double size) {
        Node face = Staff.desk().advisor(advisor).map(one -> AdvisorPortrait.of(one, size)).orElseGet(Region::new);
        Tooltip.install(face, tip(IdeaAuthors.name(advisor)));
        return face;
    }

    // ---- what one has, and what to wait for

    private Node held(PositionAdvice advice) {
        HBox head = row(6, grows(sentence(advice.position().label(), "idea-name")));
        if (advice.position().practice()) head.getChildren().add(figure("Übung", "muted"));
        Double gain = advice.position().gainPercent();
        if (gain != null) {
            Label own = figure(IdeaText.percent(gain), tone(gain));
            Confidential.mark(own);
            head.getChildren().add(own);
        }
        VBox card = new VBox(2, head, label(advice.title(), "idea-strong"), sentence(advice.sentence()));
        advice.warning().ifPresent(warning -> {
            Label against = sentence("Dagegen: " + warning.text(), "muted");
            against.setTooltip(tip(warning.basis()));
            card.getChildren().add(against);
        });
        return card;
    }

    private Node watched(WatchIdea watch) {
        boolean set = actions.watched(watch);
        IconButton bell = new IconButton(Icons.BELL, set ? "Der Alarm ist gesetzt" : "Alarm setzen, der dann Bescheid gibt");
        bell.setId("ideas-watch");
        if (set) bell.getStyleClass().add("drawing-active");
        bell.setOnAction(action -> {
            if (!set) actions.watch(watch);
        });
        HBox head = row(6, grows(sentence(watch.security().name(), "idea-name")), figure(IdeaText.price(watch.price(), watch.security().currency()), "idea-price"));
        VBox words = new VBox(2, head, sentence(IdeaText.condition(watch), "idea-strong"), sentence(watch.summary(), "muted"));
        HBox.setHgrow(words, Priority.ALWAYS);
        HBox card = new HBox(6, words, bell);
        card.setAlignment(Pos.CENTER_LEFT);
        return card;
    }
}
