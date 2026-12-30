package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.ideas.IdeaText;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.ideas.Dislike;
import com.aresstack.aitrader.domain.ideas.IdeaDate;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;
import com.aresstack.aitrader.domain.ideas.ScoreLine;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import com.aresstack.aitrader.domain.ideas.WatchIdea;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.research.product.ProductView;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.Facts;
import demo.ui.fx.ui.IconButton;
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
    private static final class Action extends HBox {
        final ButtonBase button;
        private final Tooltip tip = IdeaList.tip("");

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
        }
    }

    private final ResearchServices services;
    private final IdeaActions actions;
    private final Courses courses;
    private final Supplier<LocalDate> today;
    private final Supplier<TraderProfile> profile;
    private final Function<String, Double> euros;
    private final Function<IdeaSecurity, Optional<Instrument>> held;

    private final Label name = IdeaList.sentence("", "title-large");
    private final Label what = IdeaList.sentence("", "muted");
    private final Label sentence = IdeaList.sentence("", "idea-summary");
    private final Button practice = new Button("Üben"), order = new Button("Order"), alarm = new Button("Alarm"), search = new Button("Suchen");
    private final Action mayPractice = new Action(practice), mayOrder = new Action(order), mayAlarm = new Action(alarm), maySearch = new Action(search);
    private final IconButton chartButton = new IconButton(Icons.CANDLES, "Im Chart ansehen");
    private final MenuButton aside = new MenuButton();
    private final FlowPane buttons = new FlowPane(6, 4);
    private final IdeaChart chart = new IdeaChart(false);
    private final ProductTable products = new ProductTable();
    private final VBox body = new VBox(8);
    private final ScrollPane scroll = new ScrollPane(body);
    private final Hyperlink why = new Hyperlink("Warum steht das hier?");
    private final VBox reasons = new VBox(8);
    private final EmptyState nothing = new EmptyState(Icons.BULB, "Heute drängt sich nichts auf.");
    private ProductView situation;
    private Node dafuer, dagegen;
    private BoardLine shown;
    private TraderProfile seen;
    private boolean explained;
    private BiConsumer<TradeIdea, Dislike> onAside = (idea, dislike) -> { };

    /**
     * @param euros what one unit of a currency is worth in euros; {@code null} when unknown
     * @param held  the warrant behind a position, asked with the share; empty for a share itself
     */
    IdeaDetail(ResearchServices services, IdeaActions actions, Courses courses, Supplier<LocalDate> today, Supplier<TraderProfile> profile,
               Function<String, Double> euros, Function<IdeaSecurity, Optional<Instrument>> held) {
        this.services = services;
        this.actions = actions;
        this.courses = courses;
        this.today = today;
        this.profile = profile;
        this.euros = euros;
        this.held = held;
        getStyleClass().add("idea-detail");
        name.setId("idea-name");
        sentence.setId("idea-sentence");
        practice.setId("idea-practice");
        practice.getStyleClass().add("primary");
        order.setId("idea-order");
        order.setOnAction(action -> idea().ifPresent(idea -> way().ifPresent(way -> actions.order(idea, way.quantity()))));
        alarm.setId("idea-alarm");
        alarm.setOnAction(action -> setAlarm());
        search.setId("idea-search");
        search.setOnAction(action -> idea().ifPresent(idea -> way().ifPresent(way -> actions.search(idea.security(), way.kind()))));
        chartButton.setId("idea-chart-open");
        chartButton.setOnAction(action -> {
            if (shown != null && shown.security() != null) actions.chart(shown.security());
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
        buttons.getChildren().addAll(mayPractice, mayOrder, maySearch, mayAlarm, chartButton, aside);
        products.chosenProperty().addListener(observable -> refreshActions());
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
        TraderProfile now = profile.get();
        if (Objects.equals(line, shown) && Objects.equals(now, seen)) {
            refreshActions();
            return;
        }
        boolean other = line == null || shown == null || !line.key().equals(shown.key());
        shown = line;
        seen = now;
        render(other);
    }

    private void render(boolean fromTop) {
        if (shown == null || shown.security() == null) {
            setCenter(nothing);
            return;
        }
        double at = scroll.getVvalue();
        IdeaSecurity security = shown.security();
        name.setText(security.name());
        body.getChildren().clear();
        body.getChildren().addAll(new VBox(0, name, what), sentence, buttons, chart);
        switch (shown) {
            case BoardLine.Buy buy -> idea(buy.entry());
            case BoardLine.Held position -> position(position.advice());
            case BoardLine.Watched watched -> watch(watched.watch());
            default -> { }
        }
        courses.ask(security, series -> {
            if (shown == null || shown.security() != security) return;
            chart.show(series == null ? List.of() : series.bars(), marks());
            show(chart, !chart.empty());
        });
        refreshActions();
        if (getCenter() != scroll) setCenter(scroll);
        scroll.setVvalue(fromTop ? 0 : at);
    }

    private IdeaChart.Marks marks() {
        return switch (shown) {
            case BoardLine.Buy buy -> IdeaChart.Marks.of(buy.entry().idea());
            case BoardLine.Held position -> IdeaChart.Marks.of(position.advice());
            case BoardLine.Watched watched -> IdeaChart.Marks.of(watched.watch());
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
        sentence.setText(idea.summary());
        products.show(ProductTable.ways(idea, profile.get(), euros.apply(idea.security().currency())));

        Facts facts = new Facts();
        facts.add("Risiko").setText(IdeaText.share(idea.levels().riskPercent()));
        facts.add("Chance").setText(IdeaText.share(idea.levels().chancePercent()) + ", " + IdeaText.ratio(idea.levels()));
        facts.add("Haltedauer").setText(idea.horizon().label() + ", bis " + IdeaText.day(IdeaText.ends(idea), today.get()));
        Label measured = facts.add("Bisher");
        measured.setText(IdeaText.brief(idea.record()));
        measured.setTooltip(IdeaList.tip(IdeaText.sentence(idea.record())));
        if (entry.outcome().sessions() > 0) facts.add("Seitdem").setText(IdeaText.outcome(entry.outcome(), today.get()));

        body.getChildren().addAll(products, facts, reasons(idea.reasons(), idea.objections()));
        dates(idea.dates());
        if (!idea.lapses().isEmpty()) body.getChildren().add(IdeaList.sentence(idea.lapses(), "muted"));
        body.getChildren().add(why);
        if (explained) body.getChildren().add(explanation(idea));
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
        sentence.setText(advice.action().label() + ": " + advice.sentence());
        if (advice.position().derivative()) {
            if (situation == null) situation = ProductView.of(services, ProductView.Size.SMALL);
            held.apply(security).ifPresent(situation::show);
            body.getChildren().add(situation);
        }
        body.getChildren().add(reasons(advice.reasons(), advice.objections()));
        dates(advice.dates());
    }

    // ---- a condition

    private void watch(WatchIdea watch) {
        what.setText(about(watch.security()));
        show(what, !what.getText().isEmpty());
        sentence.setText(watch.summary());
        Facts facts = new Facts();
        facts.add("Bedingung").setText(IdeaText.condition(watch));
        facts.add("Abstand").setText(IdeaText.share(watch.distancePercent()));
        watch.then().ifPresent(levels -> {
            facts.add("Risiko").setText(IdeaText.share(levels.riskPercent()));
            facts.add("Chance").setText(IdeaText.share(levels.chancePercent()) + ", " + IdeaText.ratio(levels));
        });
        body.getChildren().addAll(facts, reasons(watch.reasons(), List.of()));
    }

    // ---- building blocks

    private static void show(Node node, boolean shown) {
        node.setVisible(shown);
        node.setManaged(shown);
    }

    private Node reasons(List<IdeaReason> pro, List<IdeaReason> contra) {
        dafuer = pro.isEmpty() ? null : side("Dafür", pro);
        dagegen = contra.isEmpty() ? null : side("Dagegen", contra);
        reasons.getProperties().remove("arranged");
        arrange();
        return reasons;
    }

    /** Beside each other where there is room, else one below the other. */
    private void arrange() {
        boolean beside = reasons.getWidth() >= SIDE_BY_SIDE;
        if (Objects.equals(reasons.getProperties().get("arranged"), beside)) return;
        reasons.getProperties().put("arranged", beside);
        List<Node> sides = new java.util.ArrayList<>();
        if (dafuer != null) sides.add(dafuer);
        if (dagegen != null) sides.add(dagegen);
        for (Node side : sides) {
            if (side.getParent() instanceof javafx.scene.layout.Pane pane) pane.getChildren().remove(side);
        }
        if (!beside || sides.size() < 2) {
            reasons.getChildren().setAll(sides);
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
        reasons.getChildren().setAll(columns);
    }

    private static Node side(String title, List<IdeaReason> reasons) {
        VBox side = new VBox(3, IdeaList.label(title, "heading"));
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
        return text;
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
        boolean real = way == null || way.real();
        mayPractice.allow(buying, "Das Übungskonto ist noch nicht eingerichtet.", "Im Übungskonto kaufen");
        mayOrder.allow(buying && real, idea.map(one -> way == null ? "" : IdeaActions.orderGap(one, way.quantity())).orElse(""),
                "Füllt die Ordermaske aus. Gesendet wird nichts, das entscheidest du dort.");
        maySearch.allow(buying && !real, "", way == null ? "" : "Zeigt die " + way.kind().label() + ", die es auf diese Aktie gibt");
        boolean set = switch (shown) {
            case BoardLine.Buy buy -> actions.alarmed(buy.entry().idea());
            case BoardLine.Held position -> actions.alarmed(position.advice());
            case BoardLine.Watched watched -> actions.alarmed(watched.watch());
            default -> false;
        };
        boolean mark = !(shown instanceof BoardLine.Held position) || position.advice().stop() != null;
        mayAlarm.allow(true, !actions.canAlarm() ? "Kursalarme sind hier nicht verfügbar." : set ? "Der Alarm ist gesetzt." : !mark ? "Dazu gibt es keine Marke." : "",
                switch (shown) {
                    case BoardLine.Buy buy -> "Meldet sich, wenn das Ziel oder der Stopp erreicht ist";
                    case BoardLine.Held position -> "Meldet sich, wenn der vorgeschlagene Stopp erreicht ist";
                    default -> "Meldet sich, wenn die Bedingung erfüllt ist";
                });
        show(aside, buying);
    }

    @Override public void close() {
        if (situation != null) situation.close();
    }
}
