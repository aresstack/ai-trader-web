package demo.ui.fx.research.school;

import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.evidence.EvidenceText;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.domain.evidence.EvidenceReport;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;
import com.aresstack.aitrader.domain.evidence.Situation;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.research.evidence.EvidenceCard;
import demo.ui.fx.ui.Ui;
import javafx.application.Platform;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * "Gemessen" on the page of a term: how often every pattern or signal it stands for was right, each in one line and in the
 * words the rest of the program uses. A click on the figures opens the card with all of them.
 */
final class MeasuredBox extends VBox {
    private final ResearchServices services;
    private final Evidence evidence;
    private final List<Line> lines = new ArrayList<>();
    private Subscription following;

    /** The name of the page; a signal that is called the same needs no name of its own. */
    private final String term;

    /** @param signals ids of the signals, see {@link com.aresstack.aitrader.application.evidence.EvidenceIds} */
    MeasuredBox(ResearchServices services, String term, List<String> signals) {
        this.services = services;
        this.term = term;
        evidence = services.findOr(Evidence.class, Evidence.none());
        getStyleClass().addAll("article-box", "measured");
        getChildren().add(Article.words("Gemessen", "box-heading"));
        for (String signal : signals) lines.add(new Line(signal));
        getChildren().addAll(lines);
        // A page is made anew with every entry and nobody says goodbye to it: it follows the measurement only while it is shown.
        sceneProperty().addListener((observable, before, scene) -> follow(scene != null));
    }

    private void follow(boolean shown) {
        if (shown == (following != null)) return;
        if (shown) {
            following = evidence.observe(() -> Platform.runLater(this::refresh));
            refresh();
        } else {
            following.close();
            following = null;
        }
    }

    private void refresh() {
        lines.forEach(Line::refresh);
    }

    private final class Line extends VBox {
        private final String signal;
        private final Label name = Article.words("", "article-text");
        private final Hyperlink figures = new Hyperlink();
        private final Tooltip more = new Tooltip();

        Line(String signal) {
            this.signal = signal;
            figures.setWrapText(true);
            figures.setMinWidth(0);
            figures.setMinHeight(Region.USE_PREF_SIZE);
            more.setWrapText(true);
            more.setMaxWidth(420);
            figures.setTooltip(more);
            figures.setOnAction(event -> {
                figures.setVisited(false);
                EvidenceCard.open(services, figures, signal, null);
            });
            AdvisorMay.press(figures);
            getChildren().addAll(name, figures);
            refresh();
        }

        void refresh() {
            Optional<EvidenceReport> report = evidence.closest(signal, Situation.ANY);
            name.setText(evidence.subject(signal).map(EvidenceSubject::label).orElse(signal));
            name.setVisible(!name.getText().equals(term));
            name.setManaged(name.isVisible());
            figures.setText(report.map(MeasuredBox::inShort).orElse("Noch nicht gemessen."));
            more.setText(report.map(MeasuredBox.this::inFull).orElse("Zeigt, wie weit die Messung ist"));
        }
    }

    private static String inShort(EvidenceReport report) {
        return Ui.unitsKept(EvidenceText.brief(report) + "." + (report.headline().enough() ? " " + EvidenceText.verdict(report, report.headline()) : ""));
    }

    private String inFull(EvidenceReport report) {
        String warrant = EvidenceCard.warrants(services) ? EvidenceText.warrant(report, report.headline()) : "";
        return Ui.unitsKept((evidence.current() ? "" : "Noch nach den bisherigen Regeln gemessen.\n") + EvidenceText.sentence(report) + "\n"
                + (warrant.isEmpty() ? "" : warrant + "\n") + EvidenceText.basisLine(report));
    }
}
