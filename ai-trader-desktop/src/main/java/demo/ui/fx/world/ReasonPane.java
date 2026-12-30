package demo.ui.fx.world;

import com.aresstack.aitrader.application.impact.Company;
import com.aresstack.aitrader.application.impact.Effect;
import com.aresstack.aitrader.application.impact.Source;
import com.aresstack.aitrader.domain.world.Certainty;
import demo.ui.fx.research.news.MarketIntelUi;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * "Warum?": the way from the event to the chosen share or industry, one step below the other, each with its reason, how
 * sure it is and where it was read.
 */
final class ReasonPane extends BorderPane {
    /**
     * @param company set when the reasons are about one share, which can then be opened in a chart
     * @param priced  what its price did about it, "schon gefallen"; empty while that is not known
     * @param verdict what that means, in a sentence
     */
    record Subject(String key, String name, Effect effect, Certainty certainty, Company company, String priced, String verdict,
                   List<CaseReasons.Step> steps) {
    }

    private final Label name = new Label();
    private final Label effect = new Label();
    private final IconButton chart = new IconButton(Icons.CANDLES, "Chart öffnen");
    private final IconButton more = new IconButton(Icons.MORE, "Alarm, Watchlist, Optionsscheine und mehr");
    private final VBox steps = new VBox();
    private final ScrollPane scroll = new ScrollPane(steps);
    private Subject shown;

    /**
     * @param openChart opens the chart of a share
     * @param openMenu  opens the menu of everything the program can do with a share, at the given control
     */
    ReasonPane(Consumer<Company> openChart, BiConsumer<Company, Node> openMenu) {
        getStyleClass().add("reason-pane");
        setMinSize(0, 0);
        name.getStyleClass().add("heading");
        name.setWrapText(true);
        effect.getStyleClass().add("case-line");
        effect.setWrapText(true);
        chart.setId("world-chart");
        chart.setOnAction(event -> {
            if (shown != null && shown.company() != null) openChart.accept(shown.company());
        });
        more.setId("world-more");
        more.setOnAction(event -> {
            if (shown != null && shown.company() != null) openMenu.accept(shown.company(), more);
        });
        VBox titles = new VBox(1, name, effect);
        titles.setMinWidth(0);
        HBox.setHgrow(titles, Priority.ALWAYS);
        HBox head = new HBox(4, titles, chart, more);
        head.setAlignment(Pos.TOP_LEFT);
        head.getStyleClass().add("reason-head");
        steps.getStyleClass().add("reason-steps");
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setMinSize(0, 0);
        setTop(head);
        setCenter(scroll);
    }

    Subject shown() {
        return shown;
    }

    /** Nothing changed touches nothing; the same subject with new prices stays where it was scrolled to. */
    void show(Subject subject) {
        if (subject.equals(shown)) return;
        boolean other = shown == null || !shown.key().equals(subject.key());
        boolean sameSteps = shown != null && shown.steps().equals(subject.steps());
        shown = subject;
        name.setText(subject.name());
        effect.setText(subject.effect() == null ? "" : CaseText.effect(subject.effect())
                + (subject.certainty() == null ? "" : ", " + subject.certainty().label())
                + (subject.priced().isEmpty() ? "" : " · Kurs: " + subject.priced()));
        effect.setTooltip(subject.effect() == null ? null : tip(CaseReasons.meaning(subject.effect())
                + (subject.certainty() == null ? "" : "\n" + CaseReasons.meaning(subject.certainty()))
                + (subject.verdict().isEmpty() ? "" : "\n" + subject.verdict())));
        effect.setVisible(subject.effect() != null);
        effect.setManaged(subject.effect() != null);
        for (IconButton button : List.of(chart, more)) {
            button.setVisible(subject.company() != null);
            button.setManaged(subject.company() != null);
        }
        if (!sameSteps) {
            List<Node> rows = new ArrayList<>();
            for (int index = 0; index < subject.steps().size(); index++) rows.add(row(subject.steps().get(index), index == subject.steps().size() - 1));
            steps.getChildren().setAll(rows);
        }
        if (other) scroll.setVvalue(0);
    }

    private static Node row(CaseReasons.Step step, boolean last) {
        Label kind = new Label(step.kind());
        kind.getStyleClass().add("reason-kind");
        HBox.setHgrow(kind, Priority.ALWAYS);
        kind.setMaxWidth(Double.MAX_VALUE);
        HBox line = new HBox(6, kind);
        if (step.certainty() != null) {
            Label certainty = new Label(step.certainty().label());
            certainty.getStyleClass().addAll("reason-certainty", step.certainty().name().toLowerCase(java.util.Locale.ROOT));
            certainty.setMinWidth(USE_PREF_SIZE);
            certainty.setTooltip(tip(CaseReasons.meaning(step.certainty())));
            line.getChildren().add(certainty);
        }
        Label title = new Label(step.title());
        title.getStyleClass().add("reason-title");
        title.setWrapText(true);
        VBox box = new VBox(1, line, title);
        for (CaseReasons.Line reason : step.lines()) {
            Label text = new Label(reason.text());
            text.getStyleClass().add("reason-text");
            text.setWrapText(true);
            box.getChildren().add(text);
            for (Source source : reason.sources()) box.getChildren().add(source(source));
        }
        box.getStyleClass().add("reason-step");
        if (last) box.getStyleClass().add("last");
        box.setMinWidth(0);
        box.setMinHeight(USE_PREF_SIZE);
        return box;
    }

    private static Node source(Source source) {
        if (source.url().isEmpty()) {
            Label text = new Label("Quelle: " + source.describe());
            text.getStyleClass().add("reason-source");
            text.setWrapText(true);
            return text;
        }
        Hyperlink link = new Hyperlink("Quelle: " + source.describe());
        link.getStyleClass().add("reason-source");
        link.setWrapText(true);
        link.setFocusTraversable(false);
        link.setTooltip(tip(source.url()));
        link.setOnAction(event -> {
            link.setVisited(false);
            MarketIntelUi.browse(source.url());
        });
        return link;
    }

    private static Tooltip tip(String text) {
        Tooltip tip = new Tooltip(text);
        tip.setWrapText(true);
        tip.setMaxWidth(380);
        return tip;
    }
}
