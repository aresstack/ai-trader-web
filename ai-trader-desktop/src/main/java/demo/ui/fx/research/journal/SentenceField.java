package demo.ui.fx.research.journal;

import com.aresstack.aitrader.application.advisors.AdvisorVoice;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * One question of the journal with room for a sentence, typed or spoken. What is written is kept by itself after a short
 * pause and when the field is left; there is nothing to save.
 */
final class SentenceField extends VBox {
    private static final String SPEAK = "Sprechen statt tippen", LISTENING = "Ich höre zu. Ein Klick beendet die Aufnahme.";

    private final TextArea input = new TextArea();
    private final IconButton microphone = new IconButton(Icons.MIC, SPEAK);
    private final Label problem = JournalUi.label("", "caption");
    private final PauseTransition pause = new PauseTransition(Duration.millis(900));
    private final Supplier<AdvisorVoice> voice;
    private Consumer<String> keep = text -> { };
    private String kept = "";
    private int recording;
    private boolean listening, filling;

    /** @param voice what hears; {@code null} from it when there is no microphone */
    SentenceField(String id, String question, String prompt, Supplier<AdvisorVoice> voice) {
        this.voice = voice;
        input.setId(id);
        input.setPromptText(prompt);
        input.setAccessibleText(question);
        input.setWrapText(true);
        input.setPrefRowCount(2);
        input.setMinHeight(44);
        input.textProperty().addListener((observable, before, text) -> {
            if (!filling && !listening) pause.playFromStart();
        });
        input.focusedProperty().addListener((observable, before, focused) -> {
            if (!focused && !listening) keep();
        });
        input.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            // Tab leads on to the next field; a sentence needs none.
            if (event.getCode() != KeyCode.TAB || event.isControlDown()) return;
            event.consume();
            microphone.requestFocus();
        });
        pause.setOnFinished(event -> keep());
        microphone.setId(id + "-microphone");
        microphone.setOnAction(event -> speak());
        Label title = JournalUi.label(question, "part-title");
        title.setLabelFor(input);
        HBox head = new HBox(6, title, microphone);
        head.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        HBox.setHgrow(title, Priority.ALWAYS);
        title.setMaxWidth(Double.MAX_VALUE);
        JournalUi.show(problem, false);
        setSpacing(3);
        getChildren().addAll(head, input, problem);
    }

    /** Shows the sentence of another trade; what was typed for the one before is kept first. */
    void show(String text, Consumer<String> keeping) {
        keep();
        stop();
        keep = keeping;
        fill(text);
        JournalUi.show(problem, false);
    }

    /** The same trade with a sentence somebody else changed; what the user is typing stays. */
    void refresh(String text) {
        if (!listening && !input.isFocused() && !text.equals(kept)) fill(text);
    }

    private void fill(String text) {
        filling = true;
        kept = text;
        input.setText(text);
        filling = false;
    }

    void keep() {
        pause.stop();
        String text = input.getText() == null ? "" : input.getText().strip();
        if (text.equals(kept)) return;
        kept = text;
        keep.accept(text);
    }

    TextArea input() {
        return input;
    }

    // ── Speaking ────────────────────────────────────────────────

    private void speak() {
        AdvisorVoice ears = voice.get();
        if (listening) {
            if (ears != null) aside(ears::stopListening);
            return;
        }
        if (ears == null) {
            tell("Es ist kein Mikrofon eingerichtet. In den Einstellungen unter „Berater“ geht das.");
            return;
        }
        int mine = ++recording;
        String before = input.getText() == null || input.getText().isBlank() ? "" : input.getText().strip() + " ";
        listen(true);
        aside(() -> {
            String heard = "", failure = "";
            try {
                heard = ears.listen(soFar -> Platform.runLater(() -> {
                    if (mine == recording && listening) input.setText(before + (soFar == null ? "" : soFar.strip()));
                }));
            } catch (RuntimeException problem) {
                failure = problem.getMessage() == null ? "Die Spracheingabe ist fehlgeschlagen." : problem.getMessage();
            }
            String text = heard == null ? "" : heard.strip(), trouble = failure;
            Platform.runLater(() -> {
                if (mine != recording) return;
                input.setText((before + text).strip());
                listen(false);
                keep();
                if (!trouble.isEmpty()) tell(trouble);
            });
        });
    }

    private void stop() {
        if (!listening) return;
        recording++;
        listen(false);
        AdvisorVoice ears = voice.get();
        if (ears != null) aside(ears::stopListening);
    }

    private void listen(boolean on) {
        listening = on;
        microphone.setTooltipText(on ? LISTENING : SPEAK);
        microphone.getStyleClass().remove("listening");
        if (on) microphone.getStyleClass().add("listening");
        JournalUi.show(problem, false);
    }

    private void tell(String text) {
        problem.setText(text);
        JournalUi.show(problem, true);
    }

    private static void aside(Runnable work) {
        Thread thread = new Thread(() -> {
            try {
                work.run();
            } catch (RuntimeException ignored) {
                // The ear closes itself when the user pauses.
            }
        }, "journal-dictation");
        thread.setDaemon(true);
        thread.start();
    }

    void close() {
        keep();
        stop();
    }
}
