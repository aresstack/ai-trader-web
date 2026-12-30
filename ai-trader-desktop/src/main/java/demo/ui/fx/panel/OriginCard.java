package demo.ui.fx.panel;

import com.aresstack.aitrader.application.chart.ShortName;
import com.aresstack.aitrader.application.exchanges.KnownPrice;
import com.aresstack.aitrader.application.exchanges.PriceOrigin;
import com.aresstack.aitrader.application.exchanges.QuoteText;
import com.aresstack.aitrader.application.exchanges.VenueText;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.FitColumn;
import demo.ui.fx.ui.FitRow;
import demo.ui.fx.ui.PriceGlow;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;

/**
 * The price on screen and what there is to ask about it: who makes it, how old it is, why the program takes the one of this
 * venue, and whether it is right. For a warrant also what the share behind it is worth. Where it gets low the answers that the
 * table below gives as well leave first.
 */
final class OriginCard extends StackPane {
    private static final double AIR = 3;

    private final Label price = new Label(), venue = new Label(), direct = new Label("direkt");
    private final PriceGlow light = new PriceGlow(price);
    private final Label from = answer("origin-from"), age = answer("origin-age"), agreement = answer("origin-agreement");
    private final Hyperlink settings = new Hyperlink("Ändern"), share = new Hyperlink();
    private final Text why = words("origin-why"), behind = words("origin-behind");
    private final Tooltip more = new Tooltip();
    private final Node doubt = Icons.of(Icons.INFO, 13);
    private final HBox fromLine, ageLine, agreementLine, behindLine;
    private boolean adjustable;

    /**
     * @param change the user wants another venue as his preferred one; null where nothing can be set
     * @param follow the user wants to know the same about what the warrant follows
     */
    OriginCard(Runnable change, Runnable follow) {
        getStyleClass().add("origin-card");
        setMinSize(0, 0);
        price.setId("origin-price");
        price.getStyleClass().add("quote-price");
        price.setMinWidth(USE_PREF_SIZE);
        venue.setId("origin-venue");
        venue.getStyleClass().add("origin-venue");
        venue.setMinWidth(0);
        direct.getStyleClass().add("venue-direct");
        direct.setMinWidth(USE_PREF_SIZE);
        direct.setTooltip(new Tooltip("Du handelst dort direkt mit dem Emittenten oder einem Partner deiner Bank, nicht an einer Börse."));
        direct.managedProperty().bind(direct.visibleProperty());
        FitRow head = new FitRow(9);
        head.getChildren().addAll(light, venue, direct);
        head.shrinks(venue);
        head.setAlignment(Pos.CENTER_LEFT);
        head.getStyleClass().add("origin-head");

        adjustable = change != null;
        settings.setId("origin-settings");
        settings.setTooltip(new Tooltip("Einstellen, an welchem Handelsplatz sich ein Wert öffnet"));
        link(settings, change);
        doubt.setId("origin-doubt");
        doubt.managedProperty().bind(doubt.visibleProperty());
        share.setId("origin-share");
        share.setTooltip(new Tooltip("Zeigt, woher dieser Kurs kommt"));
        link(share, follow);
        Tooltip.install(behind, more);

        fromLine = line("Woher?", from);
        ageLine = line("Wie alt?", age);
        HBox whyLine = line("Warum hier?", new TextFlow(why, settings));
        agreementLine = line("Stimmt er?", agreement);
        agreementLine.getChildren().add(1, doubt);
        behindLine = line("Basiswert", new TextFlow(share, behind));
        getChildren().add(new FitColumn(AIR).add(head).add(fromLine, 2).add(ageLine, 1).add(whyLine, 3).add(agreementLine, 5).add(behindLine, 4));
    }

    void show(PriceOrigin origin) {
        KnownPrice shown = origin.shown();
        price.setText(shown.price().map(value -> shown.currency().isBlank() ? QuoteText.price(value) : VenueText.each(value, shown.currency()))
                .orElse(shown.remark().equals(KnownPrice.LOADING) ? KnownPrice.LOADING : "Kein Kurs"));
        light.price(shown.listing().orElseThrow().id(), shown.price().orElse(null), shown.at().orElse(null));
        venue.setText(shown.source());
        direct.setVisible(shown.direct());
        say(fromLine, from, origin.from());
        say(ageLine, age, origin.age());
        why.setText(unbroken(origin.why().words()) + " ");
        settings.setVisible(adjustable && origin.why().settings());
        say(agreementLine, agreement, origin.agreement());
        doubt.setVisible(origin.doubtful());
        shown(behindLine, origin.behind().isPresent());
        origin.behind().ifPresent(now -> {
            share.setText(ShortName.of(now.share()));
            behind.setText(" " + unbroken(now.words()));
            more.setText(now.more().isEmpty() ? now.share().name() : String.join("\n", now.more()));
        });
    }

    private static void say(HBox line, Label answer, String words) {
        answer.setText(unbroken(words));
        shown(line, !words.isEmpty());
    }

    /** Where a line ends, a figure keeps its unit. */
    private static String unbroken(String words) {
        return words.replaceAll("(?<=\\d) (?=[€$£%])", "\u00a0");
    }

    private static void shown(Node line, boolean on) {
        line.setManaged(on);
        line.setVisible(on);
    }

    private static Label answer(String id) {
        Label answer = new Label();
        answer.setId(id);
        answer.getStyleClass().add("origin-words");
        answer.setWrapText(true);
        answer.setMinHeight(USE_PREF_SIZE);
        return answer;
    }

    /** An answer with a link in it. */
    private static Text words(String id) {
        Text words = new Text();
        words.setId(id);
        words.getStyleClass().add("origin-words");
        return words;
    }

    private static void link(Hyperlink link, Runnable action) {
        link.getStyleClass().add("link-button");
        link.setMinWidth(USE_PREF_SIZE);
        link.setFocusTraversable(false);
        link.managedProperty().bind(link.visibleProperty());
        link.setOnAction(event -> {
            link.setVisited(false);
            if (action != null) action.run();
        });
        AdvisorMay.press(link);
    }

    private static HBox line(String question, Region answer) {
        Label asked = new Label(question);
        asked.getStyleClass().addAll("caption", "origin-question");
        HBox line = new HBox(asked, answer);
        line.getStyleClass().add("origin-line");
        line.setAlignment(Pos.TOP_LEFT);
        answer.setMinWidth(0);
        answer.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(answer, Priority.ALWAYS);
        return line;
    }
}
