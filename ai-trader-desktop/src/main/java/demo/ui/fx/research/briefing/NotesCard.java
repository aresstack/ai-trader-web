package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.application.briefing.BriefingCard;
import com.aresstack.aitrader.application.briefing.BriefingFacts;
import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.briefing.SecurityNote;
import com.aresstack.aitrader.application.briefing.SecurityNotes;
import com.aresstack.aitrader.application.briefing.StockBriefing;
import com.aresstack.aitrader.application.port.Subscription;
import demo.ui.fx.setup.report.Confidential;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/** The user's own notes about this security and those of his advisors; written straight into the card. */
final class NotesCard extends Card {
    private final TextField entry = new TextField();
    private final VBox list = new VBox(6);
    private final Subscription heard;
    private List<SecurityNote> shown = List.of();
    /** The note that was deleted last, and the one for which the line to take that back is painted. */
    private SecurityNote deleted, offered;
    private String editing;
    private StockBriefing briefing;

    NotesCard(PageActions page) {
        super(BriefingCard.NOTES, page);
        entry.setId(getId() + "-entry");
        entry.setPromptText("Notiz schreiben");
        entry.setTooltip(tip("Was willst du dir zu diesem Wert merken? Mit der Eingabetaste speichern."));
        entry.setOnAction(event -> write());
        Confidential.mark(entry, list);
        content(entry, list);
        heard = page.desk().notes().onChange(key -> Platform.runLater(() -> {
            if (briefing != null && briefing.subject().key().equalsIgnoreCase(key)) show(briefing);
        }));
    }

    @Override BriefingFacts.Part<?>[] parts() {
        return new BriefingFacts.Part<?>[0];
    }

    @Override double usualHeight() {
        return 110;
    }

    private SecurityNotes notes() {
        return page().desk().notes();
    }

    private void write() {
        if (briefing == null || entry.getText().isBlank()) return;
        notes().add(briefing.subject().key(), briefing.subject().instrument().name(), SecurityNote.USER, entry.getText());
        entry.clear();
    }

    @Override Answer fill(StockBriefing next) {
        if (briefing == null || !briefing.subject().key().equals(next.subject().key())) {
            // What was typed belongs to the security it was typed for.
            entry.clear();
            deleted = null;
            offered = null;
            editing = null;
            shown = List.of();
            list.getChildren().clear();
        }
        briefing = next;
        List<SecurityNote> now = notes().of(next.subject().key());
        if (editing == null && (!now.equals(shown) || deleted != offered)) {
            shown = now;
            draw();
        }
        return Answer.of("");
    }

    private void draw() {
        List<Node> lines = new ArrayList<>();
        offered = deleted;
        if (deleted != null) {
            Hyperlink back = new Hyperlink("Rückgängig");
            SecurityNote note = deleted;
            back.setOnAction(event -> {
                deleted = null;
                notes().restore(note);
            });
            lines.add(Bits.line(6, Bits.text("Notiz gelöscht.", "small"), back));
        }
        for (SecurityNote note : shown) lines.add(line(note));
        list.getChildren().setAll(lines);
    }

    private Node line(SecurityNote note) {
        ZoneId zone = page().desk().clock().getZone();
        LocalDate today = briefing.now().atZone(zone).toLocalDate();
        String when = BriefingText.day(note.written().atZone(zone).toLocalDate(), today);
        Label text = Bits.wrapped(note.text());
        VBox words = new VBox(1, text, Bits.text(note.own() ? when : note.author() + " · " + when, "small"));
        IconButton delete = new IconButton(Icons.CLOSE, "Notiz löschen");
        delete.getStyleClass().add("note-delete");
        delete.setOnAction(event -> {
            deleted = note;
            notes().delete(note.id());
        });
        HBox line = Bits.line(4, Bits.wide(words), delete);
        line.getStyleClass().add("note");
        Bits.tip(words, "Zum Ändern anklicken");
        Bits.click(words, () -> edit(note, words));
        return line;
    }

    /** The note itself becomes the field to write in: Enter keeps the change, Escape forgets it. */
    private void edit(SecurityNote note, VBox words) {
        editing = note.id();
        TextArea area = new TextArea(note.text());
        area.setWrapText(true);
        area.setPrefRowCount(3);
        words.getChildren().setAll(area);
        words.setOnMouseClicked(null);
        area.requestFocus();
        area.end();
        area.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ESCAPE) finish(note, note.text());
            else if (event.getCode() == KeyCode.ENTER && !event.isShiftDown()) finish(note, area.getText());
            else return;
            event.consume();
        });
        area.focusedProperty().addListener((property, before, focused) -> {
            if (!focused) finish(note, area.getText());
        });
    }

    private void finish(SecurityNote note, String text) {
        if (!note.id().equals(editing)) return;
        editing = null;
        if (text.isBlank()) deleted = note;
        notes().change(note.id(), text);
        shown = notes().of(note.key());
        draw();
    }

    @Override void close() {
        super.close();
        heard.close();
    }

    @Override String text() {
        return String.join("\n", shown.stream().map(note -> note.author() + ": " + note.text()).toList());
    }
}
