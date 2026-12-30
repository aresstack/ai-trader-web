package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.advisors.Advisor;
import demo.ui.fx.assistant.AdvisorPortrait;
import demo.ui.fx.assistant.Staff;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.Optional;

/** What an advisor says, in a card of its own: who speaks above, the words below. */
final class SpeechCard extends VBox {
    SpeechCard(Node... parts) {
        super(4, parts);
        getStyleClass().add("idea-speech");
    }

    /**
     * The portrait and the title of an advisor on one line.
     *
     * @param note beside the title, e.g. the day it was said; empty for nothing
     * @param end  at the right end, e.g. a button
     */
    static HBox head(String advisor, String note, Node end) {
        Optional<Advisor> one = Staff.desk().advisor(advisor);
        HBox head = new HBox(6);
        head.setAlignment(Pos.CENTER_LEFT);
        one.ifPresent(known -> head.getChildren().add(AdvisorPortrait.of(known, 24)));
        head.getChildren().add(IdeaList.label(one.map(Advisor::title).orElse(advisor), "idea-strong"));
        if (!note.isEmpty()) head.getChildren().add(IdeaList.figure(note, "muted"));
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        head.getChildren().addAll(gap, end);
        return head;
    }

    static Node busy() {
        ProgressIndicator busy = new ProgressIndicator();
        busy.setMinSize(14, 14);
        busy.setPrefSize(14, 14);
        busy.setMaxSize(14, 14);
        return busy;
    }
}
