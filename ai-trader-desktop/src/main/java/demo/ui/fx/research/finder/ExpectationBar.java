package demo.ui.fx.research.finder;

import com.aresstack.aitrader.application.finder.AnswerText;
import com.aresstack.aitrader.application.finder.FittingProducts;
import com.aresstack.aitrader.application.finder.Opinion;
import com.aresstack.aitrader.application.finder.Opinion.Level;
import com.aresstack.aitrader.application.finder.OpinionText;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.derivative.Expectation;
import com.aresstack.aitrader.domain.trading.derivative.Expectation.View;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.research.trader.TraderProfilePane;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.TextWidths;
import demo.ui.fx.ui.Ui;
import demo.ui.fx.ui.ValueChip;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.text.Font;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * What the user expects of a share, as one sentence: it rises to 212 $ within 3 months, the stop stands at 178 $, that
 * much money goes in, and this is what is looked for. Every part is filled in from the start and can be typed over.
 */
final class ExpectationBar extends HBox {
    private static final Set<String> NO_STOP = Set.of("ohne", "ohne stopp", "kein", "keiner", "keinen", "-", "–", "0");
    private static final String ALL_ISSUERS = "";
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMANY), DAY_AND_TIME = DateTimeFormatter.ofPattern("dd.MM. HH:mm", Locale.GERMANY);
    private static final double VIEW_WIDTH = 104, LEVEL_WIDTH = 112, TERM_WIDTH = 96, KINDS_WIDTH = 190, ISSUER_WIDTH = 142;
    /** Room for "8 von 9" with the turning wheel, also while only the time stands there. */
    private static final double STATE_WIDTH = 68;
    /** The font of the dropdowns, and what stands around their text: the arrow and the edges. */
    private static final Font CHOICE_FONT = Font.font("Segoe UI", 12);
    private static final double AROUND = 34;

    /** What the user does here. */
    interface Wishes {
        void expect(Opinion opinion);

        default void look(Kinds kinds) {
        }

        default void issuer(String name) {
        }

        /** The limits the window was opened with are no longer wanted. */
        void everything();

        /** The chart in which the target can be dragged is wanted; it opens below the node. */
        default void chart(Node below) {
        }
    }

    private final FinderDesk desk;
    private final Wishes wishes;
    private final CompactComboBox<View> view = new CompactComboBox<>(ExpectationBar::label);
    private final SayField target, term, stop;
    private final Label to = word("auf");
    private final IconButton chart = new IconButton(Icons.LINE_CHART, "Kursziel im Chart ziehen");
    private final ValueChip money = new ValueChip("Einsatz und höchster Verlust je Handel, aus „Mein Handel“");
    private final KindBox kinds;
    private final Button errand = new Button();
    private final CompactComboBox<String> issuer = new CompactComboBox<>(name -> name.isEmpty() ? "Alle Emittenten" : name);
    private final ProgressIndicator turning = new ProgressIndicator();
    private final Label status = new Label();
    private Opinion opinion = Opinion.usual(View.RISES);
    private BigDecimal now;
    private String currency = "";
    private boolean filling;

    /** @param window whose kinds of products are offered; null for a window that shows what is chosen elsewhere: then neither kind nor issuer is asked for */
    ExpectationBar(FinderKind window, FinderDesk desk, Wishes wishes) {
        this.desk = desk;
        this.wishes = wishes;
        getStyleClass().add("expectation");
        view.setId("finder-view");
        view.setAccessibleText("Ich erwarte: Die Aktie");
        view.setPrefWidth(VIEW_WIDTH);
        view.setTooltip(new Tooltip("Was die Aktie deiner Meinung nach macht"));
        view.getItems().setAll(View.values());
        view.valueProperty().addListener((observable, before, chosen) -> {
            if (!filling && chosen != null) wishes.expect(opinion.withView(chosen));
        });
        target = new SayField("finder-target", "Kursziel", "Wohin der Kurs geht: „212“ oder „+10 %“. Leer: so weit, wie er in dieser Zeit oft kommt.", LEVEL_WIDTH, this::takeTarget);
        term = new SayField("finder-term", "Bis wann", "Bis wann: „3 Monate“, „Ende Juni“ oder „30.3.“. Leer: so lange, wie du in „Mein Handel“ meist hältst.", TERM_WIDTH, this::takeTerm);
        stop = new SayField("finder-stop", "Stopp", "Bei diesem Kurs der Aktie verkaufst du, wenn es anders kommt. Danach richtet sich die Stückzahl. „ohne“ für keinen Stopp, leer: der übliche.", LEVEL_WIDTH, this::takeStop);
        chart.setId("finder-chart");
        chart.setOnAction(event -> wishes.chart(chart));
        AdvisorMay.press(chart);
        money.setId("finder-money");
        money.setOnAction(event -> desk.context().research().find(TraderProfiles.class).ifPresent(profiles -> TraderProfilePane.open(money, profiles)));
        kinds = new KindBox(window == null ? FinderKind.WARRANTS : window, wishes::look);
        kinds.setPrefWidth(KINDS_WIDTH);
        issuer.setId("finder-issuer");
        issuer.setAccessibleText("Emittent");
        issuer.setPrefWidth(ISSUER_WIDTH);
        issuer.setTooltip(new Tooltip("Der Herausgeber des Produkts. Die Wahl gilt für alle Vorschläge im Programm."));
        issuer.valueProperty().addListener((observable, before, chosen) -> {
            if (!filling && chosen != null) wishes.issuer(chosen);
        });
        errand.setId("finder-errand");
        errand.getStyleClass().addAll("value-chip", "errand");
        errand.setGraphic(Icons.of(Icons.CLOSE, 9));
        errand.setContentDisplay(ContentDisplay.RIGHT);
        errand.setFocusTraversable(false);
        errand.setMinHeight(Ui.CONTROL_HEIGHT);
        errand.setPrefHeight(Ui.CONTROL_HEIGHT);
        errand.setMaxHeight(Ui.CONTROL_HEIGHT);
        errand.setOnAction(event -> wishes.everything());
        AdvisorMay.press(errand);
        turning.setPrefSize(14, 14);
        turning.setMaxSize(14, 14);
        status.setId("finder-status");
        status.getStyleClass().add("caption");
        status.setMinWidth(Region.USE_PREF_SIZE);

        List<Node> parts = new ArrayList<>(List.of(group(view, to, target, chart), termBox(), group(word("Stopp"), stop), money, errand));
        if (window != null) parts.add(group(kinds, issuer));
        HBox state = group(turning, status);
        state.setMinHeight(Ui.CONTROL_HEIGHT);
        state.setMaxHeight(Ui.CONTROL_HEIGHT);
        SentencePane sentence = new SentencePane(state, STATE_WIDTH, parts);
        HBox.setHgrow(sentence, Priority.ALWAYS);
        setAlignment(Pos.TOP_LEFT);
        getChildren().add(sentence);
        busy(false);
        errand(null);
    }

    private static HBox group(Node... nodes) {
        HBox group = new HBox(4, nodes);
        group.setAlignment(Pos.CENTER_LEFT);
        return group;
    }

    private static Label word(String text) {
        Label word = new Label(text);
        word.getStyleClass().add("muted");
        word.setMinWidth(Region.USE_PREF_SIZE);
        return word;
    }

    /** The time can be typed and is also chosen from the ones people usually think in. */
    private Node termBox() {
        ContextMenu menu = new ContextMenu();
        for (String each : OpinionText.TERMS) {
            MenuItem item = new MenuItem(each);
            item.setOnAction(event -> wishes.expect(opinion.withDays(OpinionText.days(each, desk.today()))));
            menu.getItems().add(item);
        }
        MenuItem usual = new MenuItem("Wie ich meist halte");
        usual.setOnAction(event -> wishes.expect(opinion.withDays(0)));
        menu.getItems().add(usual);
        IconButton open = new IconButton(Icons.CHEVRON_DOWN, "Zeit wählen");
        open.setId("finder-terms");
        open.setOnAction(event -> menu.show(term, Side.BOTTOM, 0, 2));
        AdvisorMay.open(open, menu);
        HBox box = group(term, open);
        box.setSpacing(0);
        return box;
    }

    static String label(View view) {
        return switch (view) {
            case RISES -> "steigt";
            case FALLS -> "fällt";
            case SIDEWAYS -> "bleibt gleich";
        };
    }

    // ── What the user types ─────────────────────────────────────

    private void takeTarget(String typed) {
        if (typed.isEmpty()) {
            wishes.expect(opinion.aimingUsually());
            return;
        }
        Level level = OpinionText.level(typed, opinion.view() == View.FALLS ? -1 : 1, "Das Kursziel");
        if (now != null) wishes.expect(opinion.aimingAt(level, now));
        // Without a price a distance still says which way it goes.
        else if (level.percent() != null) wishes.expect(opinion.aimingAt(level, BigDecimal.valueOf(100)));
        else wishes.expect(new Opinion(opinion.view(), level, opinion.days(), opinion.stop(), opinion.stake(), opinion.maxLoss()));
    }

    private void takeTerm(String typed) {
        wishes.expect(opinion.withDays(typed.isEmpty() ? 0 : OpinionText.days(typed, desk.today())));
    }

    private void takeStop(String typed) {
        if (typed.isEmpty()) wishes.expect(opinion.withStop(null));
        else if (NO_STOP.contains(typed.toLowerCase(Locale.GERMANY))) wishes.expect(opinion.withStop(Level.NONE));
        else {
            Level level = OpinionText.level(typed, opinion.view() == View.FALLS ? 1 : -1, "Der Stopp");
            BigDecimal from = now == null ? BigDecimal.valueOf(100) : now;
            boolean above = level.from(from).compareTo(from) >= 0;
            if ((now != null || level.percent() != null) && above != (opinion.view() == View.FALLS)) {
                throw new IllegalArgumentException("Der Stopp gehört auf die andere Seite, " + (above ? "unter" : "über") + (now == null ? " den Kurs." : " " + OpinionText.price(now, currency) + "."));
            }
            wishes.expect(opinion.withStop(level));
        }
    }

    // ── What it shows ───────────────────────────────────────────

    /**
     * @param next        what the user said
     * @param expectation what it came to; null while the price is not known
     * @param price       the price of the underlying in {@code unit}; null while unknown
     */
    void show(Opinion next, Expectation expectation, BigDecimal price, String unit) {
        filling = true;
        opinion = next;
        now = price;
        // A level of an index is a bare number, as one types it.
        currency = unit = bare(unit);
        view.setValue(next.view());
        boolean moves = next.view() != View.SIDEWAYS;
        to.setText(moves ? "auf" : "bei");
        boolean aimed = next.target() != null && (expectation == null || price == null || next.target().from(price).compareTo(expectation.target()) == 0);
        target.show(expectation == null || price == null ? said(next.target()) : OpinionText.level(expectation.target(), price, unit), aimed);
        int days = next.days() > 0 ? next.days() : expectation == null ? 0 : expectation.days();
        term.show(days == 0 ? "" : OpinionText.within(next.days() > 0 ? OpinionText.term(days, desk.today()) : OpinionText.about(days)), next.days() > 0);
        boolean stopped = next.stop() != null && (expectation == null || expectation.stop() == null || price == null || next.stop().from(price) == null
                || next.stop().from(price).compareTo(expectation.stop()) == 0);
        stop.show(Level.NONE.equals(next.stop()) || expectation != null && expectation.stop() == null ? "ohne"
                : expectation == null || price == null ? said(next.stop()) : OpinionText.level(expectation.stop(), price, unit), stopped);
        TraderProfile profile = desk.profile();
        money.setValue(AnswerText.amount(profile.stakePerTrade()) + " · Risiko " + AnswerText.amount(profile.lossPerTrade()));
        filling = false;
    }

    /** The target while it is being dragged. */
    void dragging(Opinion aimed, BigDecimal price, String unit, java.time.LocalDate today) {
        filling = true;
        unit = bare(unit);
        view.setValue(aimed.view());
        to.setText(aimed.view() == View.SIDEWAYS ? "bei" : "auf");
        target.show(OpinionText.level(aimed.target() == null ? price : aimed.target().from(price), price, unit), true);
        term.show(OpinionText.within(OpinionText.term(Math.max(1, aimed.days()), today)), true);
        if (aimed.stop() != null && aimed.stop().from(price) != null) stop.show(OpinionText.level(aimed.stop().from(price), price, unit), true);
        filling = false;
    }

    /** Chooses a kind of product as if the user had. */
    void pick(Kinds wanted) {
        wishes.look(wanted);
    }

    private static String bare(String unit) {
        return FittingProducts.POINTS.equals(unit) ? "" : unit;
    }

    private String said(Level level) {
        if (level == null || Level.NONE.equals(level)) return "";
        return level.percent() == null ? OpinionText.price(level.price(), currency) : (level.percent().signum() < 0 ? "−" : "+") + AlertText.number(level.percent().abs()) + " %";
    }

    void look(Kinds chosen, View expected, boolean index) {
        filling = true;
        kinds.show(chosen, expected, index);
        fit(kinds, chosen.label(), KINDS_WIDTH);
        filling = false;
    }

    /** A dropdown is as wide as what is chosen in it: in a narrow window the sentence then needs a line less. */
    private static void fit(CompactComboBox<?> choice, String text, double most) {
        choice.setPrefWidth(Math.min(most, TextWidths.of(text, CHOICE_FONT) + AROUND));
    }

    /** What the window was opened for elsewhere, with the way back to everything; null for nothing. */
    void errand(FinderDesk.Errand asked) {
        String limits = asked == null ? "" : asked.text();
        boolean shown = asked != null && (asked.replaced() != null || !limits.isEmpty());
        errand.setVisible(shown);
        errand.setManaged(shown);
        if (!shown) return;
        errand.setText(asked.replaced() == null ? limits : "Nachfolger für " + asked.replaced().label());
        errand.setTooltip(new Tooltip((limits.isEmpty() ? "" : "Es werden nur Produkte gesucht, die passen: " + limits + ".\n") + "Ein Klick zeigt wieder alle."));
    }

    void issuers(List<String> offered, String chosen) {
        List<String> names = new ArrayList<>(List.of(ALL_ISSUERS));
        names.addAll(offered);
        if (!names.contains(chosen)) names.add(1, chosen);
        filling = true;
        if (!names.equals(issuer.getItems())) issuer.getItems().setAll(names);
        issuer.setValue(chosen);
        fit(issuer, issuer.getConverter().toString(chosen), ISSUER_WIDTH);
        filling = false;
    }

    /** Whether the chart is offered in a popup, because the window has no room for it. */
    void offerChart(boolean offered) {
        chart.setVisible(offered);
        chart.setManaged(offered);
    }

    /** In a low window the list counts more than what "Mein Handel" says, which stands in the menu of the window as well. */
    void low(boolean value) {
        money.setVisible(!value);
        money.setManaged(!value);
    }

    /** What is going on, in two or three words, with more in the tooltip. */
    void state(boolean working, String text, String tip) {
        busy(working);
        status.setText(text);
        status.setTooltip(tip.isEmpty() ? null : new Tooltip(tip));
    }

    /** How far a search is, or how old its prices are. */
    void state(FittingProducts.Result answer) {
        if (!answer.finished()) {
            state(true, answer.total() > 0 ? answer.done() + " von " + answer.total() : "", answer.message().isEmpty() ? "Passende Produkte werden gesucht" : answer.message());
            return;
        }
        if (answer.state() == FittingProducts.State.FAILED) {
            state(false, "Nicht aktuell", answer.message());
            return;
        }
        state(answer.at() == null ? desk.clock().instant() : answer.at(), answer.message());
    }

    /** Nothing is going on; the prices are of this moment. */
    void state(Instant prices, String message) {
        ZonedDateTime at = prices.atZone(desk.clock().getZone());
        state(false, (at.toLocalDate().equals(desk.today()) ? TIME : DAY_AND_TIME).format(at),
                "Stand der Preise. Sie werden von selbst neu geholt, sobald sie älter als fünf Minuten sind." + (message.isEmpty() ? "" : "\n" + message));
    }

    private void busy(boolean working) {
        turning.setVisible(working);
        turning.setManaged(working);
    }

    String stateText() {
        return status.getText();
    }
}
