package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.ideas.IdeaText;
import com.aresstack.aitrader.application.ideas.depots.DepotText;
import com.aresstack.aitrader.application.ideas.depots.DepotTrade;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand.PickInstrument.Chart;
import com.aresstack.aitrader.domain.ideas.Dislike;
import com.aresstack.aitrader.domain.ideas.HeldPosition;
import com.aresstack.aitrader.domain.ideas.IdeaDate;
import com.aresstack.aitrader.domain.ideas.IdeaDebate.Speech;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.IdeaOutcome;
import com.aresstack.aitrader.domain.ideas.IdeaProduct;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;
import com.aresstack.aitrader.domain.ideas.PriceLevels;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;
import com.aresstack.aitrader.domain.ideas.ScoreLine;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import com.aresstack.aitrader.domain.ideas.WatchIdea;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.research.product.ProductView;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.Facts;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.KeyPage;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Everything about the chosen idea, position or condition: its chart with the marks, what to follow it with, what
 * speaks for it and what against it, and on request how it came to its place.
 */
final class IdeaDetail extends BorderPane implements AutoCloseable {
    /** From this width on reasons and objections stand beside each other. */
    private static final double SIDE_BY_SIDE = 500;

    /** Something the user presses, with the reason why it cannot be pressed at the moment. */
    static final class Action extends HBox {
        final ButtonBase button;
        private final Tooltip tip = IdeaList.tip("");
        private String said = "";

        Action(ButtonBase button) {
            super(button);
            this.button = button;
            button.setMinWidth(Region.USE_PREF_SIZE);
            // A disabled button shows no tooltip, so the reason sits on what holds it.
            Tooltip.install(this, tip);
        }

        void allow(boolean shown, String gap, String what) {
            setVisible(shown);
            setManaged(shown);
            button.setDisable(!gap.isEmpty());
            tip.setText(gap.isEmpty() ? what : gap);
            if (gap.isEmpty()) said = what;
        }

        /** What pressing it does, as it was said last. */
        String said() {
            return said;
        }
    }

    private final ResearchServices services;
    private final IdeaActions actions;
    private final Courses courses;
    private final Supplier<LocalDate> today;
    private final Supplier<TraderProfile> profile;
    private final Function<String, Double> euros;
    private final Function<HeldPosition, Optional<HeldPositions.Paper>> held;
    private final Function<PositionAdvice, String> atStop;
    private final MarketProducts market;
    private final DebateDesk debates;
    private final DebateView debate;
    private final ReadAloud voice;

    private final Label name = IdeaList.sentence("", "title-large");
    private final Label what = IdeaList.sentence("", "muted");
    private final Label sentence = IdeaList.sentence("", "idea-summary");
    private final Button practice = new Button("Üben"), order = new Button("Order"), sell = new Button("Verkaufen"), alarm = new Button("Alarm");
    private final Action mayPractice = new Action(practice), mayOrder = new Action(order), maySell = new Action(sell), mayAlarm = new Action(alarm);
    private final IconButton chartButton = new IconButton(Icons.CANDLES, "Im Chart ansehen");
    private final MenuButton aside = new MenuButton();
    private final FlowPane buttons = new FlowPane(6, 4);
    private final IdeaChart chart = new IdeaChart(false);
    private final ProductTable products = new ProductTable();
    private final Label paper = IdeaList.sentence("", "muted"), calm = IdeaList.sentence("");
    private final Hyperlink search = new Hyperlink();
    private final VBox body = new VBox(8);
    private final ScrollPane scroll = new ScrollPane(body);
    private final Hyperlink why = new Hyperlink("Warum steht das hier?");
    private final VBox reasons = new VBox(8);
    private final EmptyState nothing = new EmptyState(Icons.BULB, "Heute drängt sich nichts auf.");
    private ProductView situation;
    private List<IdeaReason> pro = List.of(), contra = List.of();
    private Node dafuer, dagegen, problem;
    private BoardLine shown;
    /** The purchases of the advisors the idea was chosen by; none when it was chosen as an idea. */
    private List<DepotTrade> bought = List.of();
    private final List<Speaker> speakers = new ArrayList<>();
    private TraderProfile seen;
    private boolean explained;
    private BiConsumer<TradeIdea, Dislike> onAside = (idea, dislike) -> { };

    /**
     * @param euros  what one unit of a currency is worth in euros; {@code null} when unknown
     * @param held   what stands behind a position, the share itself or the warrant on it
     * @param atStop what that warrant is worth with the share at the suggested stop, as a sentence
     * @param market the products an idea can be followed with now
     * @param debates the two advisors who weigh up what is in front when the user asks for it
     * @param voice  reads aloud what advisors say
     */
    IdeaDetail(ResearchServices services, IdeaActions actions, Courses courses, Supplier<LocalDate> today, Supplier<TraderProfile> profile,
               Function<String, Double> euros, Function<HeldPosition, Optional<HeldPositions.Paper>> held, Function<PositionAdvice, String> atStop,
               MarketProducts market, DebateDesk debates, ReadAloud voice) {
        this.services = services;
        this.actions = actions;
        this.courses = courses;
        this.today = today;
        this.profile = profile;
        this.euros = euros;
        this.held = held;
        this.atStop = atStop;
        this.market = market;
        this.debates = debates;
        this.voice = voice;
        debate = new DebateView(debates, voice, today, this::weigh, this::reveal);
        voice.watch(() -> speakers.forEach(Speaker::look));
        getStyleClass().add("idea-detail");
        name.setId("idea-name");
        sentence.setId("idea-sentence");
        paper.setId("idea-paper");
        calm.setId("idea-calm");
        practice.setId("idea-practice");
        practice.getStyleClass().add("primary");
        practice.setOnAction(action -> idea().ifPresent(idea -> way().ifPresent(way -> actions.practise(idea, way))));
        order.setId("idea-order");
        order.setOnAction(action -> idea().ifPresent(idea -> way().ifPresent(way -> actions.order(idea, way))));
        sell.setId("idea-sell");
        sell.setOnAction(action -> {
            if (shown instanceof BoardLine.Held position) actions.sell(position.advice());
        });
        alarm.setId("idea-alarm");
        alarm.setOnAction(action -> setAlarm());
        search.setId("idea-search");
        search.getStyleClass().add("idea-link");
        search.setOnAction(action -> idea().ifPresent(idea -> products.wanted().ifPresent(kind -> actions.search(idea.security(), kind))));
        chartButton.setId("idea-chart-open");
        chartButton.setOnAction(action -> {
            if (shown != null && shown.security() != null) actions.pick(shown.security(), Chart.IN_FRONT);
        });
        aside.setId("idea-aside");
        aside.setText("Ausblenden");
        aside.setMinWidth(Region.USE_PREF_SIZE);
        for (Dislike dislike : Dislike.values()) {
            MenuItem item = new MenuItem(dislike.label());
            item.setOnAction(action -> idea().ifPresent(idea -> onAside.accept(idea, dislike)));
            aside.getItems().add(item);
        }
        buttons.setAlignment(Pos.CENTER_LEFT);
        buttons.getChildren().addAll(mayPractice, mayOrder, maySell, mayAlarm, debate.button(), chartButton, aside);
        products.chosenProperty().addListener(observable -> chosen());
        products.setOnMenu((way, event) -> idea().ifPresent(idea -> actions.product(idea, way.product(), instrument -> InstrumentActions.show(services,
                new InstrumentActions.Target(instrument, null, null, PanelKind.IDEAS, products), event.getScreenX(), event.getScreenY()))));
        chart.setMinHeight(170);
        chart.setPrefHeight(210);
        why.setId("idea-why");
        why.getStyleClass().add("idea-link");
        why.setOnAction(action -> {
            explained = !explained;
            render(false);
        });
        for (ButtonBase harmless : List.of(chartButton, search, why)) AdvisorMay.press(harmless);
        body.getStyleClass().add("idea-body");
        body.setFillWidth(true);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("idea-scroll");
        reasons.setId("idea-reasons");
        reasons.widthProperty().addListener(observable -> arrange());
        setCenter(nothing);
    }

    void setOnAside(BiConsumer<TradeIdea, Dislike> handler) {
        onAside = handler;
    }

    IdeaChart chart() {
        return chart;
    }

    private Optional<TradeIdea> idea() {
        return shown instanceof BoardLine.Buy buy ? Optional.of(buy.entry().idea()) : Optional.empty();
    }

    private Optional<ProductTable.Way> way() {
        return Optional.ofNullable(products.chosenProperty().get());
    }

    /** Shows a line of the list; the same one again changes nothing the user could notice. */
    void show(BoardLine line) {
        show(line, List.of());
    }

    /** @param by the purchases of advisors that lead here; what they have to say about them stands above the idea */
    void show(BoardLine line, List<DepotTrade> by) {
        TraderProfile now = profile.get();
        if (Objects.equals(line, shown) && by.equals(bought) && Objects.equals(now, seen)) {
            refreshActions();
            return;
        }
        boolean other = line == null || shown == null || !line.key().equals(shown.key());
        shown = line;
        bought = by;
        seen = now;
        render(other);
    }

    private void render(boolean fromTop) {
        if (shown == null || shown.security() == null) {
            setCenter(nothing);
            return;
        }
        double at = scroll.getVvalue();
        debate.show(switch (shown) {
            case BoardLine.Buy buy -> debates.about(buy.entry());
            case BoardLine.Past past -> debates.about(past.entry());
            case BoardLine.Held position -> debates.about(position.advice());
            default -> null;
        }, !(shown instanceof BoardLine.Past));
        IdeaSecurity security = shown.security();
        name.setText(security.name());
        body.getChildren().clear();
        body.getChildren().addAll(new VBox(0, name, what), sentence, buttons, chart);
        switch (shown) {
            case BoardLine.Buy buy -> idea(buy.entry());
            case BoardLine.Held position -> position(position.advice());
            case BoardLine.Watched watched -> watch(watched.watch());
            case BoardLine.Past past -> past(past.entry());
            default -> { }
        }
        speakers.clear();
        for (int i = 0; i < bought.size(); i++) body.getChildren().add(1 + i, purchase(bought.get(i)));
        courses.ask(security, series -> {
            if (shown == null || shown.security() != security) return;
            chart.show(series == null ? List.of() : series.bars(), marks());
            show(chart, !chart.empty());
        });
        look();
        chosen();
        if (getCenter() != scroll) setCenter(scroll);
        scroll.setVvalue(fromTop ? 0 : at);
    }

    private IdeaChart.Marks marks() {
        return switch (shown) {
            case BoardLine.Buy buy -> IdeaChart.Marks.of(buy.entry().idea());
            case BoardLine.Held position -> IdeaChart.Marks.of(position.advice());
            case BoardLine.Watched watched -> IdeaChart.Marks.of(watched.watch());
            case BoardLine.Past past -> IdeaChart.Marks.of(past.entry());
            default -> IdeaChart.Marks.NONE;
        };
    }

    private static String about(IdeaSecurity security) {
        return security.sector().isEmpty() ? "" : security.sector();
    }

    // ---- an idea to buy

    private void idea(IdeaEntry entry) {
        TradeIdea idea = entry.idea();
        what.setText(about(idea.security()));
        show(what, !what.getText().isEmpty());
        sentence.setText(IdeaList.glue(idea.summary()));
        offer(idea);

        body.getChildren().addAll(new VBox(3, products, paper, calm, search), facts(idea.levels(), idea.security().currency(), IdeaText.ends(idea)));
        if (entry.outcome().sessions() > 0) body.getChildren().add(IdeaList.sentence("Seit dem Vorschlag: " + IdeaText.outcome(entry.outcome(), today.get())));
        grounds(idea);
    }

    /** What the idea rests on: the measurement of its rule, reasons and objections, dates, and how it came to its place. */
    private void grounds(TradeIdea idea) {
        Label share = IdeaList.sentence(IdeaText.brief(idea.record()), "muted"), warrant = IdeaList.sentence("", "muted");
        share.setTooltip(IdeaList.tip(IdeaText.sentence(idea.record())));
        warrant.setId("idea-measured-warrant");
        say(warrant, profile.get().preferred() == TraderProfile.Product.WARRANT ? IdeaText.warrant(idea.record()) : "", IdeaList.tip(IdeaText.WARRANT));
        body.getChildren().addAll(new VBox(1, share, warrant), reasons(idea.reasons(), idea.objections()));
        dates(idea.dates());
        if (!idea.lapses().isEmpty()) body.getChildren().add(IdeaList.sentence(idea.lapses(), "muted"));
        body.getChildren().add(why);
        if (explained) body.getChildren().add(explanation(idea));
    }

    /** What an advisor who bought it says about it. */
    private Node purchase(DepotTrade trade) {
        String text = DepotText.tells(trade, today.get());
        Speaker speaker = new Speaker(voice, "deal:" + trade.advisor(), List.of(new Speech(trade.advisor(), List.of(text))));
        speaker.setId("deal-read-" + trade.advisor());
        speakers.add(speaker);
        Label words = IdeaList.sentence(text);
        words.setId("deal-speech-" + trade.advisor());
        return new SpeechCard(SpeechCard.head(trade.advisor(), "Übungsdepot", speaker), words);
    }

    // ---- an idea of the book

    /** What was proposed and what became of it, with the share and with each product. */
    private void past(IdeaEntry entry) {
        TradeIdea idea = entry.idea();
        IdeaOutcome outcome = entry.outcome();
        what.setText((idea.byAdvisor() ? "Vorschlag vom Berater " + IdeaAuthors.name(idea.author()) : actions.source(idea.leadSource()))
                + " vom " + IdeaText.day(LocalDate.ofInstant(idea.createdAt(), IdeasView.ZONE), today.get()));
        show(what, true);
        sentence.setText(IdeaList.glue(idea.summary()));
        Label end = IdeaList.sentence(IdeaText.ended(outcome) + (outcome.closed() ? ", am " + IdeaText.day(outcome.day(), today.get()) : ""), "idea-strong");
        end.setId("idea-end");
        Facts brought = new Facts();
        brought.setId("idea-outcome");
        result(brought, "Aktie", outcome.closed() ? outcome.afterCosts() : outcome.percent(), false);
        for (IdeaProduct product : idea.products()) {
            outcome.products().stream().filter(one -> one.product() == product.kind() && one.isin().equals(product.terms().product().isin())).findFirst()
                    .ifPresent(one -> result(brought, IdeaText.shortly(product), one.percent(), true));
        }
        if (outcome.market() != null) result(brought, "Index", outcome.market(), false);
        VBox became = new VBox(3, end, brought);
        entry.disliked().ifPresent(reason -> became.getChildren().add(IdeaList.sentence("Von dir ausgeblendet: " + reason.label(), "muted")));
        String absence = actions.absence(entry);
        if (!absence.isEmpty()) {
            Label missing = IdeaList.sentence("Wird gerade nicht vorgeschlagen: " + absence + ".", "muted");
            missing.setId("idea-absence");
            became.getChildren().add(missing);
        }
        body.getChildren().add(body.getChildren().indexOf(chart), became);
        body.getChildren().add(facts(idea.levels(), idea.security().currency(), outcome.closed() ? null : IdeaText.ends(idea)));
        grounds(idea);
    }

    private static void result(Facts facts, String name, double percent, boolean rough) {
        Label value = facts.add(name);
        value.setText(IdeaList.glue(rough ? IdeaText.whole(percent) : IdeaText.percent(percent)));
        value.getStyleClass().add(IdeaList.tone(percent));
    }

    /** What the idea can be followed with; an idea that is still open is followed at the prices of now. */
    private void offer(TradeIdea idea) {
        products.show(ProductTable.ways(idea, market.of(idea), profile.get(), euros.apply(idea.security().currency()), today.get()));
    }

    /** Looks for the products of the idea in front, and for no others. */
    private void look() {
        if (!(shown instanceof BoardLine.Buy buy) || !buy.entry().open()) {
            market.stop();
            return;
        }
        String id = buy.entry().idea().id();
        market.look(buy.entry().idea(), () -> idea().filter(idea -> idea.id().equals(id)).ifPresent(idea -> {
            offer(idea);
            chosen();
        }));
    }

    /** Another line of the table is chosen, or the same one has other figures. */
    private void chosen() {
        Tooltip basis = way().map(ProductTable.Way::basis).filter(text -> !text.isEmpty()).map(IdeaList::tip).orElse(null);
        say(paper, way().map(ProductTable.Way::paper).orElse(""), basis);
        say(calm, way().map(ProductTable.Way::calm).orElse(""), basis);
        refreshActions();
    }

    private static void say(Label label, String text, Tooltip tip) {
        label.setText(IdeaList.glue(text));
        label.setTooltip(tip);
        show(label, !text.isEmpty());
    }

    private Node explanation(TradeIdea idea) {
        GridPane lines = new GridPane();
        lines.getStyleClass().add("idea-score");
        ColumnConstraints words = new ColumnConstraints(), points = new ColumnConstraints();
        words.setHgrow(Priority.ALWAYS);
        points.setHalignment(javafx.geometry.HPos.RIGHT);
        lines.getColumnConstraints().setAll(words, points);
        int row = 0;
        for (ScoreLine line : idea.score()) lines.addRow(row++, IdeaList.sentence(line.text()), IdeaList.figure(signed(line.points())));
        lines.addRow(row, IdeaList.sentence("Zusammen", "idea-strong"), IdeaList.figure(signed(idea.points()), "idea-strong"));
        VBox all = new VBox(6, lines, IdeaList.sentence(IdeaText.sentence(idea.record())));
        if (!idea.checks().isEmpty()) all.getChildren().add(IdeaList.sentence("Geprüft: " + String.join(", ", idea.checks()) + ".", "muted"));
        all.setId("idea-explanation");
        return all;
    }

    private static String signed(int points) {
        return points == 0 ? "0" : (points > 0 ? "+" : "−") + Math.abs(points);
    }

    // ---- a position

    private void position(PositionAdvice advice) {
        IdeaSecurity security = advice.position().security();
        name.setText(advice.position().label());
        String on = advice.position().derivative() && !security.name().equals(advice.position().label()) ? "auf " + security.name() : about(security);
        what.setText(advice.position().depot().isEmpty() ? on : on.isEmpty() ? advice.position().depot() : on + ", " + advice.position().depot());
        show(what, !what.getText().isEmpty());
        sentence.setText(IdeaList.glue(advice.title() + ": " + advice.sentence()));
        held.apply(advice.position()).filter(paper -> advice.position().derivative()).ifPresent(paper -> {
            String worth = atStop.apply(advice);
            if (!worth.isEmpty()) body.getChildren().add(IdeaList.sentence(worth, "muted"));
            if (situation == null) situation = ProductView.of(services, ProductView.Size.SMALL);
            situation.show(paper.instrument());
            body.getChildren().add(situation);
        });
        body.getChildren().add(reasons(advice.reasons(), advice.objections()));
        dates(advice.dates());
    }

    // ---- a condition

    private void watch(WatchIdea watch) {
        what.setText(about(watch.security()));
        show(what, !what.getText().isEmpty());
        sentence.setText(IdeaList.glue(watch.summary()));
        body.getChildren().add(IdeaList.sentence(sentenceCase(IdeaText.condition(watch)) + ", noch " + IdeaText.share(watch.distancePercent()) + " entfernt.", "idea-strong"));
        watch.then().ifPresent(levels -> body.getChildren().add(facts(levels, watch.security().currency(), null)));
        body.getChildren().add(reasons(watch.reasons(), List.of()));
    }

    static String sentenceCase(String text) {
        return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    // ---- building blocks

    /** @param until the last day of the idea; {@code null} for none */
    private Facts facts(PriceLevels levels, String currency, LocalDate until) {
        Facts facts = new Facts();
        facts.add("Einstieg").setText(IdeaList.glue(IdeaText.price(levels.entry(), currency)));
        facts.add("Stopp").setText(IdeaList.glue(IdeaText.price(levels.stop(), currency)));
        facts.add("Ziel").setText(IdeaList.glue(IdeaText.price(levels.target(), currency)));
        facts.add("Risiko").setText(IdeaList.glue(IdeaText.share(levels.riskPercent())));
        facts.add("Chance").setText(IdeaList.glue(IdeaText.share(levels.chancePercent())));
        facts.add("Chance/Risiko").setText(IdeaText.number(levels.ratio(), 1));
        if (until != null) facts.add("Läuft bis").setText(IdeaList.glue(IdeaText.day(until, today.get())));
        return facts;
    }

    private static void show(Node node, boolean shown) {
        node.setVisible(shown);
        node.setManaged(shown);
    }

    private Node reasons(List<IdeaReason> pro, List<IdeaReason> contra) {
        this.pro = pro;
        this.contra = contra;
        weigh();
        return reasons;
    }

    /** What speaks for it and against it: first what the advisors say, if they were asked, then what the rules found. */
    private void weigh() {
        dafuer = side("Dafür", debate.speech(true), pro);
        dagegen = side("Dagegen", debate.speech(false), contra);
        problem = debate.problem();
        reasons.getProperties().remove("arranged");
        arrange();
    }

    /** Brings the reasons to the top of the view. */
    private void reveal() {
        javafx.application.Platform.runLater(() -> {
            if (reasons.getParent() != body) return;
            body.applyCss();
            scroll.layout();
            double room = body.getHeight() - scroll.getViewportBounds().getHeight();
            if (room > 0) scroll.setVvalue(Math.clamp(reasons.getBoundsInParent().getMinY() / room, 0, 1));
        });
    }

    /** Beside each other where there is room, else one below the other. */
    private void arrange() {
        boolean beside = reasons.getWidth() >= SIDE_BY_SIDE;
        if (Objects.equals(reasons.getProperties().get("arranged"), beside)) return;
        reasons.getProperties().put("arranged", beside);
        List<Node> sides = new ArrayList<>();
        if (dafuer != null) sides.add(dafuer);
        if (dagegen != null) sides.add(dagegen);
        for (Node side : sides) {
            if (side.getParent() instanceof javafx.scene.layout.Pane pane) pane.getChildren().remove(side);
        }
        reasons.getChildren().clear();
        if (problem != null) reasons.getChildren().add(problem);
        if (!beside || sides.size() < 2) {
            reasons.getChildren().addAll(sides);
            return;
        }
        GridPane columns = new GridPane();
        columns.setHgap(18);
        for (int i = 0; i < 2; i++) {
            ColumnConstraints half = new ColumnConstraints();
            half.setPercentWidth(50);
            half.setHgrow(Priority.ALWAYS);
            columns.getColumnConstraints().add(half);
            GridPane.setValignment(sides.get(i), javafx.geometry.VPos.TOP);
            columns.add(sides.get(i), i, 0);
        }
        reasons.getChildren().add(columns);
    }

    /** @param speech what an advisor says about it, {@code null} for nothing */
    private static Node side(String title, Node speech, List<IdeaReason> reasons) {
        if (speech == null && reasons.isEmpty()) return null;
        VBox side = new VBox(3, IdeaList.label(title, "heading"));
        if (speech != null) side.getChildren().add(speech);
        Map<ReasonOrigin, VBox> groups = new EnumMap<>(ReasonOrigin.class);
        for (IdeaReason reason : reasons) {
            VBox group = groups.computeIfAbsent(reason.origin(), origin -> new VBox(2, IdeaList.label(origin.label(), "caption")));
            group.getChildren().add(line(reason));
        }
        side.getChildren().addAll(groups.values());
        return side;
    }

    private static Node line(IdeaReason reason) {
        Label text = IdeaList.sentence(reason.text());
        if (reason.basis() != null && !reason.basis().isBlank()) text.setTooltip(IdeaList.tip(reason.basis()));
        if (!opens(reason.link())) return text;
        IconButton source = new IconButton(Icons.WEB, "Quelle im Browser öffnen");
        source.getStyleClass().add("row-button");
        source.setGraphic(Icons.of(Icons.WEB, 12));
        source.setOnAction(event -> KeyPage.open(reason.link()));
        text.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(text, Priority.ALWAYS);
        return new HBox(4, text, source);
    }

    /** The demo's invented reports have an address that nobody answers at. */
    private static boolean opens(String link) {
        return link.startsWith("http") && !link.contains(".invalid/");
    }

    private void dates(List<IdeaDate> dates) {
        if (dates.isEmpty()) return;
        VBox list = new VBox(2, IdeaList.label("Termine", "heading"));
        for (IdeaDate date : dates) {
            Label day = IdeaList.figure(IdeaText.day(date.day(), today.get()));
            day.setPrefWidth(96);
            HBox line = new HBox(8, day, IdeaList.sentence(date.title(), date.critical() ? "idea-critical" : ""));
            line.setAlignment(Pos.BASELINE_LEFT);
            list.getChildren().add(line);
        }
        body.getChildren().add(list);
    }

    // ---- what can be done

    private void setAlarm() {
        switch (shown) {
            case BoardLine.Buy buy -> actions.alarm(buy.entry().idea());
            case BoardLine.Held position -> actions.alarm(position.advice());
            case BoardLine.Watched watched -> actions.alarm(watched.watch());
            case null, default -> { }
        }
    }

    /** What the buttons offer for the chosen line and the chosen product. */
    void refreshActions() {
        if (shown == null || shown.security() == null) return;
        Optional<TradeIdea> idea = idea();
        boolean buying = idea.isPresent();
        ProductTable.Way way = way().orElse(null);
        String what = way == null ? "" : way.product() == null ? "der Aktie" : way.name();
        mayPractice.allow(buying, !actions.canPractise() ? "Das Übungskonto ist hier nicht verfügbar." : idea.map(one -> IdeaActions.gap(one, way)).orElse(""),
                "Füllt die Ordermaske deines Übungskontos mit dem Kauf von " + what + " aus, mit Stopp und Ziel");
        mayOrder.allow(buying, idea.map(one -> IdeaActions.orderGap(one, way)).orElse(""),
                "Füllt die Ordermaske mit dem Kauf von " + what + " aus. Gesendet wird nichts, das entscheidest du dort.");
        PositionAdvice advice = shown instanceof BoardLine.Held position ? position.advice() : null;
        maySell.allow(advice != null, advice == null || held.apply(advice.position()).isPresent() ? "" : "Zu dieser Position ist das Papier nicht bekannt.",
                advice == null ? "" : "Füllt die Ordermaske mit dem Verkauf von " + pieces(advice) + (advice.position().practice() ? " in deinem Übungskonto aus" : " aus")
                        + ". Gesendet wird nichts, das entscheidest du dort.");
        show(search, buying && products.wanted().isPresent());
        products.wanted().ifPresent(kind -> search.setText("Alle " + kind.label() + " auf diese Aktie"));
        boolean set = switch (shown) {
            case BoardLine.Buy buy -> actions.alarmed(buy.entry().idea());
            case BoardLine.Held position -> actions.alarmed(position.advice());
            case BoardLine.Watched watched -> actions.alarmed(watched.watch());
            default -> false;
        };
        boolean mark = !(shown instanceof BoardLine.Held position) || position.advice().stop() != null;
        mayAlarm.allow(!(shown instanceof BoardLine.Past), !actions.canAlarm() ? "Kursalarme sind hier nicht verfügbar." : set ? "Der Alarm ist gesetzt." : !mark ? "Dazu gibt es keine Marke." : "",
                switch (shown) {
                    case BoardLine.Buy buy -> "Meldet sich, wenn das Ziel oder der Stopp erreicht ist";
                    case BoardLine.Held position -> "Meldet sich, wenn der vorgeschlagene Stopp erreicht ist";
                    default -> "Meldet sich, wenn die Bedingung erfüllt ist";
                });
        show(aside, buying);
    }

    private static String pieces(PositionAdvice advice) {
        java.math.BigDecimal pieces = IdeaActions.pieces(advice);
        return pieces == null ? "allem" : IdeaText.number(pieces.doubleValue(), 0) + " Stück";
    }

    @Override public void close() {
        debate.close();
        market.close();
        if (situation != null) situation.close();
    }
}
