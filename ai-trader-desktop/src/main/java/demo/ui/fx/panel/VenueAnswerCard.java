package demo.ui.fx.panel;

import com.aresstack.aitrader.application.exchanges.VenueAnswer;
import com.aresstack.aitrader.application.exchanges.VenueOffer;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.setup.report.Confidential;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.Ui;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.List;

/**
 * Question and answer of the venue window in one place, to be read as one sentence: "Kaufen 2.000 € – am günstigsten bei
 * Musterbank, 1.956,62 €". Below it stands what belongs to the amount and what to know before acting. A click on the venue
 * takes it over, the button beside the amount fills in the order. A wide window needs one line for all of it.
 */
final class VenueAnswerCard extends VBox {
    private final Label lead = new Label(), direct = new Label("direkt"), amount = new Label(), facts = new Label(), hint = new Label();
    private final Hyperlink venue = new Hyperlink();
    private final Button order = new Button("Order", Icons.of(Icons.TICKET, 12));
    private final Hyperlink way = new Hyperlink();
    private final HBox question, answer, beside = new HBox(10), second, hints;
    private boolean wide;

    /**
     * The click that helps where the answer lacks something.
     *
     * @param text where it leads, e.g. "Gebühren deiner Bank"
     * @param tip  what is there
     */
    record Way(String text, String tip, Runnable open) {
    }

    /**
     * @param take     the user wants the named venue in chart and order
     * @param prepare  the user wants the order filled in
     * @param controls side and amount, the question that is answered here
     */
    VenueAnswerCard(Runnable take, Runnable prepare, Node... controls) {
        getStyleClass().add("venue-answer");
        lead.setId("venue-answer-lead");
        lead.getStyleClass().add("venue-answer-lead");
        venue.setId("venue-answer-venue");
        venue.getStyleClass().add("venue-answer-venue");
        venue.setFocusTraversable(false);
        venue.setMinWidth(40);
        venue.setOnAction(event -> {
            venue.setVisited(false);
            take.run();
        });
        AdvisorMay.press(venue);
        direct.getStyleClass().add("venue-direct");
        direct.setMinWidth(Region.USE_PREF_SIZE);
        direct.setTooltip(new Tooltip("Du handelst dort direkt mit dem Emittenten oder einem Partner deiner Bank, nicht an einer Börse."));
        amount.setId("venue-answer-amount");
        Confidential.stake(amount);
        amount.getStyleClass().add("value-large");
        amount.setMinWidth(Region.USE_PREF_SIZE);
        order.setId("venue-answer-order");
        order.getStyleClass().add("venue-answer-order");
        order.setMinWidth(Region.USE_PREF_SIZE);
        order.setFocusTraversable(false);
        order.setTooltip(new Tooltip("Order mit diesem Platz, diesem Kurs als Limit und dieser Stückzahl vorbereiten. Gesendet wird nichts."));
        order.setOnAction(event -> prepare.run());
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        question = new HBox(Ui.GAP, controls);
        question.getChildren().add(lead);
        question.setAlignment(Pos.CENTER_LEFT);
        question.setMinHeight(Ui.CONTROL_HEIGHT);
        question.setMinWidth(Region.USE_PREF_SIZE);
        HBox.setMargin(lead, new javafx.geometry.Insets(0, 0, 0, 4));
        answer = new HBox(Ui.GAP, venue, direct, gap, amount, order);
        answer.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(answer, Priority.ALWAYS);
        facts.setId("venue-answer-facts");
        facts.getStyleClass().add("venue-answer-facts");
        facts.setWrapText(true);
        facts.setMinHeight(Region.USE_PREF_SIZE);
        facts.setMaxWidth(Double.MAX_VALUE);
        way.setId("venue-answer-way");
        way.getStyleClass().add("venue-answer-way");
        way.setMinWidth(Region.USE_PREF_SIZE);
        way.setFocusTraversable(false);
        way.setTooltip(new Tooltip());
        AdvisorMay.press(way);
        second = new HBox(6, facts, way);
        second.setAlignment(Pos.TOP_LEFT);
        hint.setId("venue-answer-hint");
        hint.setWrapText(true);
        hint.setMinHeight(Region.USE_PREF_SIZE);
        hint.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(hint, Priority.ALWAYS);
        hints = new HBox(5, Icons.of(Icons.INFO, 13), hint);
        hints.getStyleClass().add("venue-answer-hint");
        hints.setAlignment(Pos.TOP_LEFT);
        getChildren().setAll(question, answer, second, hints);
        for (Node part : List.of(answer, direct, second, hints, way)) part.managedProperty().bind(part.visibleProperty());
        widthProperty().addListener((observable, before, width) -> arrange());
        clear();
    }

    /** Nothing to say yet: only the question stays. */
    void clear() {
        lead.setText("");
        for (Node part : List.of(answer, second, hints)) part.setVisible(false);
    }

    /**
     * @param taken whether the other windows show the named venue already
     * @param next  what helps here, or null
     */
    void show(VenueAnswer said, boolean taken, Way next) {
        boolean named = said.offer().isPresent();
        // A whole sentence needs the width of the window; the beginning of one stands before the venue.
        lead.setText(named ? said.lead() : "");
        // Where the line ends, a new one begins with a fact, not with the dot between two.
        facts.setText(named ? String.join("\u00a0\u00a0·  ", said.facts()) : said.lead());
        // What helps stands at the edge below the amount, or right behind the sentence that asks for it.
        HBox.setHgrow(facts, named ? Priority.ALWAYS : Priority.NEVER);
        answer.setVisible(named);
        venue.setText(said.offer().map(offer -> offer.listing().venue()).orElse(""));
        venue.setTooltip(new Tooltip(taken ? "Chart und Order zeigen diesen Handelsplatz schon." : "Diesen Handelsplatz in Chart und Order übernehmen"));
        direct.setVisible(said.offer().filter(VenueOffer::direct).isPresent());
        amount.setText(said.amount());
        second.setVisible(!facts.getText().isEmpty());
        way.setVisible(next != null);
        if (next != null) {
            way.setText(next.text());
            way.getTooltip().setText(next.tip());
            way.setOnAction(event -> {
                way.setVisited(false);
                next.open().run();
            });
        }
        hint.setText(said.hint());
        hints.setVisible(!said.hint().isEmpty());
        arrange();
    }

    /** One line where there is room for question and answer, else two. */
    private void arrange() {
        double room = getWidth() - snappedLeftInset() - snappedRightInset();
        if (room <= 0 || !answer.isVisible()) return;
        // Not to and fro while an amount grows by a digit.
        boolean fits = question.prefWidth(-1) + beside.getSpacing() + answer.prefWidth(-1) + (wide ? 0 : 24) <= room;
        if (fits == wide) return;
        wide = fits;
        if (wide) {
            getChildren().removeAll(question, answer);
            beside.setAlignment(Pos.CENTER_LEFT);
            beside.getChildren().setAll(question, answer);
            getChildren().addFirst(beside);
        } else {
            getChildren().remove(beside);
            beside.getChildren().clear();
            getChildren().addAll(0, List.of(question, answer));
        }
    }
}
