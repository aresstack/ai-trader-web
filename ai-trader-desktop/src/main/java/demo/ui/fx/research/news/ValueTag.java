package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.news.reaction.PriceReaction;
import com.aresstack.aitrader.application.news.reaction.ReactionText;
import com.aresstack.aitrader.application.news.story.NewsStory;
import demo.ui.fx.research.news.StoryValues.Value;
import demo.ui.fx.ui.StyleSwitch;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * A security a story concerns, and how far its price went on the first trading day after it. A click on the name shows the
 * security in the linked windows; the tooltip of the percentage has the first hour and everything since.
 */
final class ValueTag extends HBox {
    /** Room for "−12,3 %", so the percentages of a list stand below each other. */
    private static final double COLUMN = 44;

    private final StoryRow.Voice voice;
    private final Label name = new Label(), move = new Label();
    private Value value;

    /** @param column true in a list: the percentage has its place also while nobody knows it, and nothing moves when it comes */
    ValueTag(StoryRow.Voice voice, boolean column) {
        super(4);
        this.voice = voice;
        setAlignment(Pos.CENTER_RIGHT);
        name.getStyleClass().add("story-value");
        name.setMinWidth(Region.USE_PREF_SIZE);
        name.managedProperty().bind(name.visibleProperty());
        move.getStyleClass().add("story-move");
        move.setMinWidth(column ? COLUMN : Region.USE_PREF_SIZE);
        move.setAlignment(Pos.CENTER_RIGHT);
        getChildren().addAll(name, move);
        name.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY) voice.open(value);
            // The click was for the security, not for the story.
            event.consume();
        });
        name.setOnContextMenuRequested(event -> {
            voice.menu(value, name, event.getScreenX(), event.getScreenY());
            event.consume();
        });
    }

    void show(NewsStory story, Value shown) {
        value = shown;
        name.setText(voice.own(shown) ? "" : shown.name());
        name.setVisible(!name.getText().isEmpty());
        Optional<PriceReaction> reaction = voice.reaction(story, shown);
        Double first = reaction.map(PriceReaction::first).orElse(null);
        move.setText(ReactionText.move(first));
        StyleSwitch.move(move, ReactionText.direction(first));
        move.setTooltip(first == null ? null : new Tooltip(told(shown.name(), reaction.get(), voice)));
        String opens = reaction.isEmpty() || first != null ? "" : "\n" + ReactionText.opens(reaction.get(), voice.now(), voice.zone());
        name.setTooltip(new Tooltip("Zeigt " + shown.name() + " in den verbundenen Fenstern" + opens));
    }

    /** Everything about one reaction, one fact per line. */
    static String told(String name, PriceReaction reaction, StoryRow.Voice voice) {
        List<String> lines = new ArrayList<>(List.of(name + " nach der Meldung"));
        lines.addAll(ReactionText.moves(reaction, voice.now(), voice.zone()));
        lines.add(ReactionText.place(reaction, voice.now(), voice.zone()));
        return String.join("\n", lines);
    }
}
