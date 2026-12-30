package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.domain.ideas.IdeaDebate.Speech;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;

import java.util.List;

/** Reads aloud what stands beside it, and ends that when it is pressed again. */
final class Speaker extends IconButton {
    private final ReadAloud voice;
    private final String place;
    private final List<Speech> speeches;

    /** @param place names the reading, so that this button ends what it has begun */
    Speaker(ReadAloud voice, String place, List<Speech> speeches) {
        super(Icons.SPEAKER, "");
        this.voice = voice;
        this.place = place;
        this.speeches = List.copyOf(speeches);
        setOnAction(action -> {
            if (voice.reading(place)) voice.stop();
            else voice.read(place, speeches);
        });
        look();
    }

    /** Shows whether it reads right now. */
    void look() {
        boolean reading = voice.reading(place);
        setIcon(reading ? Icons.STOP : Icons.SPEAKER);
        setTooltipText(reading ? "Vorlesen beenden" : speeches.size() > 1 ? "Beide vorlesen" : "Vorlesen");
    }
}
