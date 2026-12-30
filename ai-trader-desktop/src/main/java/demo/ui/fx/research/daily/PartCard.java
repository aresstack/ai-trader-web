package demo.ui.fx.research.daily;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.briefing.daily.DailySection;
import demo.ui.fx.assistant.AdvisorPortrait;
import demo.ui.fx.setup.report.Confidential;
import javafx.css.PseudoClass;
import javafx.geometry.Bounds;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.util.Locale;

/** One part of a report: the advisor who has the word, the sentences, and beside them what they stand on. */
final class PartCard extends VBox {
    private static final PseudoClass READING = PseudoClass.getPseudoClass("reading");
    private final DailySection section;
    private final Label title;
    private final ReportText text;

    /** @param evidence null when the text says it all */
    PartCard(DailyKind kind, DailySection section, ReportText text, EvidenceRows evidence) {
        this.section = section;
        this.text = text;
        getStyleClass().add("part");
        setId("daily-part-" + section.name().toLowerCase(Locale.ROOT));
        setMinWidth(0);
        Advisor advisor = Advisor.staff().stream().filter(each -> each.id().equals(section.advisor())).findFirst().orElseThrow();
        title = new Label(section.title(kind));
        title.getStyleClass().add("part-title");
        title.setWrapText(true);
        title.setMinWidth(0);
        Label by = new Label(advisor.title());
        by.getStyleClass().add("part-advisor");
        VBox names = new VBox(title, by);
        names.setMinWidth(0);
        HBox head = new HBox(9, AdvisorPortrait.of(advisor, 34), names);
        head.setAlignment(Pos.CENTER_LEFT);
        TextAndEvidence said = new TextAndEvidence(text, evidence);
        // How the depot fares and what to do with it.
        Confidential.mark(section == DailySection.MINE || section == DailySection.WATCH, said);
        getChildren().addAll(head, said);
    }

    DailySection section() {
        return section;
    }

    ReportText text() {
        return text;
    }

    /** @param sentence the one being read; -1 for the heading, -2 when this part is not being read */
    void reading(int sentence) {
        pseudoClassStateChanged(READING, sentence >= -1);
        title.pseudoClassStateChanged(READING, sentence == -1);
        text.mark(Math.max(-1, sentence));
    }

    /** Where the heading or a sentence lies in this card. */
    Bounds place(int sentence) {
        if (sentence < 0) return title.localToScene(title.getLayoutBounds());
        return text.localToScene(text.place(sentence));
    }
}
