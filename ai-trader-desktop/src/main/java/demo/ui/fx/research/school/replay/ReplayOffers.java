package demo.ui.fx.research.school.replay;

import com.aresstack.aitrader.domain.finder.ProductRules.Rule;
import com.aresstack.aitrader.domain.replay.OfferCourse;
import com.aresstack.aitrader.domain.replay.ReplaySnapshot;
import com.aresstack.aitrader.domain.replay.ReplayWords;
import com.aresstack.aitrader.domain.replay.SeenWarrant;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.Terms;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The warrants to choose from the way an issuer lists them, a column for each. A click anywhere on a column takes that
 * warrant. Once the case is over the figures that spoke against one stand out, and a tick marks the one that fits.
 */
final class ReplayOffers extends HBox {
    private static final PseudoClass OPEN = PseudoClass.getPseudoClass("open"), CHOSEN = PseudoClass.getPseudoClass("chosen"),
            FLAW = PseudoClass.getPseudoClass("flaw");

    /**
     * @param term  what the lexicon explains it under; null where the tip says it all
     * @param rules what this figure is measured by
     */
    private record Figure(String name, String term, String tip, Function<SeenWarrant, String> text, Set<Rule> rules) {
        /** What it is, in the words of the lexicon, and what to look for. */
        String explanation() {
            return Terms.of(term).map(meaning -> meaning + "\n" + tip).orElse(tip);
        }
    }

    private static final List<Figure> FIGURES = List.of(
            new Figure("Basispreis", null, "Zu diesem Kurs gibt der Schein das Recht auf die Aktie. Sie selbst steht gerade bei 100.",
                    warrant -> String.valueOf(Math.round(warrant.strike())), Set.of(Rule.DELTA)),
            new Figure("Restlaufzeit", "Restlaufzeit", Rule.TERM.reason(), warrant -> warrant.weeks() + " Wo.", Set.of(Rule.TERM)),
            new Figure("Preis", null, Rule.PRICE.reason(), warrant -> ReplayWords.piece(warrant.ask()), Set.of(Rule.PRICE)),
            new Figure("Spanne", null, Rule.SPREAD.reason(), warrant -> ReplayWords.percent(warrant.spread()), Set.of(Rule.SPREAD)),
            new Figure("Delta", "Delta", Rule.DELTA.reason(), warrant -> String.format(Locale.GERMANY, "%.2f", warrant.delta()), Set.of(Rule.DELTA)),
            new Figure("Omega", null, "Um so viel Prozent bewegt sich der Schein, wenn die Aktie ein Prozent macht. Ein großer Hebel wirkt in beide Richtungen.",
                    warrant -> ReplayWords.price(warrant.omega()), Set.of()),
            new Figure("Schwankung", "Implizite Volatilität", Rule.VOLATILITY.reason(), warrant -> Math.round(warrant.fluctuation()) + " %", Set.of(Rule.VOLATILITY)));

    /** @param cells in the order of {@link #FIGURES} */
    private record Column(String id, Button button, Label name, List<Label> cells) {
    }

    private final Consumer<String> taken;
    private final VBox names = new VBox();
    private final List<Column> columns = new ArrayList<>();
    private List<SeenWarrant> offered = List.of();

    /** @param taken hears the id of the warrant the user takes */
    ReplayOffers(Consumer<String> taken) {
        this.taken = taken;
        getStyleClass().add("replay-offers");
        names.getStyleClass().add("replay-offer-names");
        names.setMinWidth(Region.USE_PREF_SIZE);
        for (Figure figure : FIGURES) {
            Label name = cell("replay-name", figure.name());
            name.setTooltip(ReplaySide.tip(figure.explanation()));
            names.getChildren().add(name);
        }
        getChildren().add(names);
    }

    private static Label cell(String style, String text) {
        Label cell = ReplaySide.label(style);
        cell.setText(text);
        cell.getStyleClass().add("replay-offer-row");
        return cell;
    }

    /** @param told whether the picture has come to the end and everything may be said */
    void show(ReplaySnapshot seen, boolean told) {
        if (!seen.offers().equals(offered)) {
            offered = seen.offers();
            columns.clear();
            for (SeenWarrant offer : offered) columns.add(column(offer));
            getChildren().setAll(names);
            columns.forEach(column -> getChildren().add(column.button()));
        }
        boolean open = seen.chosen().isEmpty();
        for (Column column : columns) {
            column.button().pseudoClassStateChanged(OPEN, open);
            column.button().pseudoClassStateChanged(CHOSEN, column.id().equals(seen.chosen()));
            column.button().setMouseTransparent(!open);
            List<Rule> broken = told ? seen.reveal().offer(column.id()).map(OfferCourse::broken).orElse(List.of()) : List.of();
            column.name().setGraphic(told && broken.isEmpty() ? tick() : null);
            for (int i = 0; i < FIGURES.size(); i++) {
                column.cells().get(i).pseudoClassStateChanged(FLAW, FIGURES.get(i).rules().stream().anyMatch(broken::contains));
            }
        }
    }

    private Column column(SeenWarrant offer) {
        Label name = ReplaySide.label("replay-offer-name");
        name.setText(offer.name());
        name.setContentDisplay(ContentDisplay.RIGHT);
        name.setMaxWidth(Double.MAX_VALUE);
        VBox lines = new VBox(name);
        lines.setAlignment(Pos.TOP_CENTER);
        lines.getStyleClass().add("replay-offer-lines");
        List<Label> cells = new ArrayList<>();
        for (Figure figure : FIGURES) {
            Label cell = cell("replay-offer-figure", figure.text().apply(offer));
            cell.setAlignment(Pos.CENTER);
            cell.setMaxWidth(Double.MAX_VALUE);
            cells.add(cell);
            lines.getChildren().add(cell);
        }
        Button button = new Button("Schein " + offer.name(), lines);
        button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        button.getStyleClass().add("replay-offer");
        button.setTooltip(new Tooltip("Schein " + offer.name() + " nehmen  (" + offer.name() + ")"));
        button.setFocusTraversable(false);
        // All columns are equally wide, whatever stands in them.
        button.setPrefWidth(52);
        button.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(button, Priority.ALWAYS);
        button.setOnAction(event -> taken.accept(offer.id()));
        return new Column(offer.id(), button, name, cells);
    }

    private static StackPane tick() {
        StackPane mark = new StackPane(Icons.of(Icons.CHECK, 9));
        mark.getStyleClass().addAll("replay-mark", "small", "right");
        return mark;
    }

    // ---- for tests

    Button column(String id) {
        return columns.stream().filter(column -> column.id().equals(id)).findFirst().orElseThrow().button();
    }
}
