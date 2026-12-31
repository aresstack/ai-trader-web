package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.application.briefing.BriefingCard;
import com.aresstack.aitrader.application.briefing.BriefingFacts;
import com.aresstack.aitrader.application.briefing.SecurityForm;
import com.aresstack.aitrader.application.briefing.StockBriefing;
import com.aresstack.aitrader.application.workspace.PanelKind;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import javafx.animation.PauseTransition;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * One card of the page: a question, its answer in bold, and below it what the answer stands on. Whoever reads only
 * the bold lines of all cards knows the most important things about the security.
 *
 * <p>What was shown stays while something is read again. A card without an answer shrinks to one quiet line that
 * says so, with the reason as its tooltip.
 */
abstract class Card extends VBox {
    private static final Logger LOG = Logger.getLogger(Card.class.getName());
    /** Reading that is over faster than this shows no sign, so the page does not flicker. */
    private static final Duration PATIENCE = Duration.millis(400);
    private static final PseudoClass QUIET = PseudoClass.getPseudoClass("quiet");

    /**
     * What a card has to say.
     *
     * @param known   false when there is nothing to show
     * @param text    the answer; without one the sentence that says so
     * @param tooltip the numbers behind it, or why there is no answer; may be empty
     */
    record Answer(boolean known, String text, String tooltip) {
        static Answer of(String text) {
            return new Answer(true, text, "");
        }

        static Answer of(String text, String tooltip) {
            return new Answer(true, text, tooltip);
        }

        static Answer none(String sentence, String reason) {
            return new Answer(false, sentence, reason == null ? "" : reason);
        }
    }

    private final BriefingCard kind;
    private final PageActions page;
    private final Label title = new Label();
    private final HBox head = new HBox(4);
    private final ProgressIndicator busy = new ProgressIndicator();
    private final Label trouble = new Label();
    private final HBox tools = new HBox();
    private final Label answer = new Label();
    private final VBox body = new VBox(8);
    private final VBox waiting = new VBox(9);
    private final PauseTransition patience = new PauseTransition(PATIENCE);
    private ContextMenu menu;
    private boolean loading, quiet;

    Card(BriefingCard kind, PageActions page) {
        this.kind = kind;
        this.page = page;
        getStyleClass().add("card");
        setId("briefing-card-" + kind.name().toLowerCase(java.util.Locale.ROOT));
        title.getStyleClass().add("card-title");
        title.setText(kind.title());
        title.setMinWidth(0);
        busy.getStyleClass().add("card-busy");
        busy.setMinSize(12, 12);
        busy.setPrefSize(12, 12);
        busy.setMaxSize(12, 12);
        busy.setVisible(false);
        trouble.setGraphic(Icons.of(Icons.ALERT, 12));
        trouble.getStyleClass().add("card-trouble");
        trouble.setVisible(false);
        trouble.setManaged(false);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        tools.setAlignment(Pos.CENTER_RIGHT);
        tools.getStyleClass().add("card-tools");
        head.getStyleClass().add("card-head");
        head.setAlignment(Pos.CENTER_LEFT);
        head.getChildren().addAll(title, busy, trouble, gap, tools);
        answer.getStyleClass().add("card-answer");
        answer.setWrapText(true);
        answer.setMinHeight(Region.USE_PREF_SIZE);
        body.getStyleClass().add("card-body");
        body.setFillWidth(true);
        VBox.setVgrow(body, Priority.ALWAYS);
        for (double part : new double[]{0.55, 0.9, 0.75}) waiting.getChildren().add(greyLine(part));
        waiting.getStyleClass().add("card-waiting");
        getChildren().addAll(head, answer, body, waiting);
        show(answer, false);
        show(body, false);
        patience.setOnFinished(done -> busy.setVisible(loading));
        setOnContextMenuRequested(event -> {
            menu().show(this, event.getScreenX(), event.getScreenY());
            event.consume();
        });
    }

    private Region greyLine(double part) {
        Region line = new Region();
        line.getStyleClass().add("grey-line");
        line.setMinHeight(10);
        line.setPrefHeight(10);
        line.maxWidthProperty().bind(waiting.widthProperty().multiply(part));
        return line;
    }

    final BriefingCard kind() {
        return kind;
    }

    final PageActions page() {
        return page;
    }

    /** The title, by which the card is moved. */
    final Node handle() {
        return head;
    }

    // ── For the cards themselves ──────────────────────────────

    /** What the card reads; it counts as loading while one of these is being asked for. */
    abstract BriefingFacts.Part<?>[] parts();

    /** Puts the state of the security into the card's own nodes. */
    abstract Answer fill(StockBriefing briefing);

    /** Room the card needs in the usual case; the page shares out its columns by it, so cards do not jump while loading. */
    abstract double usualHeight();

    /** Room the card needs side by side with others: the page has fewer columns rather than narrower ones. */
    double leastWidth() {
        return 0;
    }

    /** Whether the card waits for something the page does not read for it. */
    boolean waiting() {
        return false;
    }

    /** Entries of the card's menu besides moving and hiding. */
    List<MenuItem> ownMenu() {
        return List.of();
    }

    void close() {
        patience.stop();
    }

    final void content(Node... nodes) {
        body.getChildren().setAll(nodes);
    }

    /** Offers the window with the details: a click on the title or the arrow opens it. */
    final void details(PanelKind target, String tooltip) {
        details(() -> page.open(target), tooltip);
    }

    /** The same for a window that has to be told what to show. */
    final void details(Runnable show, String tooltip) {
        IconButton open = AdvisorMay.press(new IconButton(Icons.ARROW_RIGHT, tooltip));
        open.setId(getId() + "-details");
        open.setOnAction(event -> show.run());
        tools.getChildren().add(open);
        head.getStyleClass().add("linked");
        title.setTooltip(new Tooltip(tooltip));
        title.setOnMouseClicked(event -> {
            if (event.getButton() == javafx.scene.input.MouseButton.PRIMARY && event.isStillSincePress()) show.run();
        });
    }

    /** Lets a click on the answer open what it stands on; null takes that away. */
    final void onAnswer(Runnable run) {
        answer.getStyleClass().remove("linked-answer");
        if (run != null) answer.getStyleClass().add("linked-answer");
        answer.setOnMouseClicked(run == null ? null : event -> {
            if (event.getButton() == javafx.scene.input.MouseButton.PRIMARY && event.isStillSincePress()) run.run();
        });
    }

    /** A small button at the card's right edge, left of the arrow to the details. */
    final IconButton tool(String icon, String tooltip, Runnable run) {
        IconButton button = new IconButton(icon, tooltip);
        button.setOnAction(event -> run.run());
        tools.getChildren().addFirst(button);
        return button;
    }

    // ── Showing ───────────────────────────────────────────────

    final void show(StockBriefing briefing) {
        BriefingFacts facts = briefing.facts();
        title.setText(kind.title(briefing.subject().form()));
        // Until the underlying is known, nothing about it is being asked yet.
        boolean unknown = briefing.subject().form() == SecurityForm.DERIVATIVE && briefing.subject().company() == null
                && facts.fact(BriefingFacts.PRODUCT).loading();
        Answer said;
        try {
            said = fill(briefing);
        } catch (RuntimeException failure) {
            LOG.log(Level.WARNING, "Karte " + kind + " konnte nicht gefüllt werden.", failure);
            said = Answer.none("Das ließ sich gerade nicht berechnen", "");
        }
        busy(facts.loadingAny(parts()) || unknown || waiting());
        boolean wait = !said.known() && loading;
        show(waiting, wait);
        show(body, said.known());
        show(answer, !wait && !said.text().isBlank());
        answer.setText(said.text());
        answer.setTooltip(said.tooltip().isBlank() ? null : tip(said.tooltip()));
        quiet = !said.known() && !wait;
        pseudoClassStateChanged(QUIET, quiet);
        trouble(said.known() ? problem(facts) : "");
    }

    /** Why what is shown may be old; empty when everything was read. */
    private String problem(BriefingFacts facts) {
        List<String> problems = new ArrayList<>();
        for (BriefingFacts.Part<?> part : parts()) {
            String problem = facts.fact(part).problem();
            if (!problem.isBlank() && !problems.contains(problem)) problems.add(problem);
        }
        return String.join("\n", problems);
    }

    private void trouble(String text) {
        show(trouble, !text.isEmpty());
        if (!text.isEmpty()) trouble.setTooltip(tip(text + "\nGezeigt wird der letzte bekannte Stand."));
    }

    private void busy(boolean now) {
        if (now == loading) return;
        loading = now;
        if (now) patience.playFromStart();
        else {
            patience.stop();
            busy.setVisible(false);
        }
    }

    /** True when the card has nothing to show but one line that says so. */
    final boolean quiet() {
        return quiet;
    }

    /** True while the card still fetches something. */
    final boolean loading() {
        return loading;
    }

    /** What the card says in words, for an advisor. */
    String text() {
        return answer.getText();
    }

    static Tooltip tip(String text) {
        Tooltip tooltip = new Tooltip(text);
        tooltip.setWrapText(true);
        tooltip.setMaxWidth(380);
        return tooltip;
    }

    static void show(Node node, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
    }

    // ── Menu ──────────────────────────────────────────────────

    private ContextMenu menu() {
        if (menu == null) menu = new ContextMenu();
        List<MenuItem> entries = new ArrayList<>(ownMenu());
        if (!entries.isEmpty()) entries.add(new SeparatorMenuItem());
        entries.add(entry("Nach vorn", () -> page.step(kind, -1)));
        entries.add(entry("Nach hinten", () -> page.step(kind, 1)));
        entries.add(entry("Ausblenden", () -> page.hide(kind)));
        menu.getItems().setAll(entries);
        return menu;
    }

    static MenuItem entry(String text, Runnable run) {
        MenuItem item = new MenuItem(text);
        item.setOnAction(event -> run.run());
        return item;
    }
}
