package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.ideas.IdeaText;
import com.aresstack.aitrader.domain.ideas.IdeaDebate;
import com.aresstack.aitrader.domain.ideas.IdeaDebate.Speech;
import demo.ui.fx.assistant.AdvisorHabits;
import demo.ui.fx.setup.access.Accesses;
import demo.ui.fx.setup.access.ModelAccess;
import demo.ui.fx.sound.SoundSwitch;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Two advisors on the idea or the position in front: one button asks them, what they say stands above the reasons the rules found,
 * and it can be read aloud. Nobody is asked before the user presses it, since the answer may cost something.
 */
final class DebateView implements AutoCloseable {
    private static final String BOTH = "both", CONTRA = "contra";
    private static final String OFFER = "Zwei Berater abwägen lassen, einer dafür, einer dagegen";
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMANY);

    private final DebateDesk desk;
    private final Supplier<LocalDate> today;
    private final Runnable changed;
    private final Runnable reveal;
    private final ReadAloud voice;
    private final Runnable unwatch;
    private final Button ask = new Button("Abwägen");
    private final IdeaDetail.Action mayAsk = new IdeaDetail.Action(ask);
    private DebateDesk.About about;
    /** What was asked for here and not yet answered; its answer is read aloud when it comes. */
    private String awaited = "";

    /**
     * @param voice   the one voice of the window
     * @param changed told when what {@link #speech} returns is another
     * @param reveal  brings that into view
     */
    DebateView(DebateDesk desk, ReadAloud voice, Supplier<LocalDate> today, Runnable changed, Runnable reveal) {
        this.desk = desk;
        this.voice = voice;
        this.today = today;
        this.changed = changed;
        this.reveal = reveal;
        voice.watch(changed);
        ask.setId("idea-weigh");
        ask.setOnAction(action -> ask());
        // What it costs is looked up when somebody seems to want it.
        mayAsk.setOnMouseEntered(entered -> price());
        unwatch = desk.watch(this::told);
    }

    /** Where the two are asked. */
    Node button() {
        return mayAsk;
    }

    /** @param about what is in front now; {@code null} for something nobody weighs up */
    void show(DebateDesk.About about, boolean askable) {
        boolean other = about == null || this.about == null || !about.key().equals(this.about.key());
        if (other) {
            voice.stop();
            awaited = "";
        }
        this.about = about;
        offer(askable && about != null, other ? OFFER : mayAsk.said());
    }

    private void offer(boolean shown, String what) {
        mayAsk.allow(shown, about != null && desk.shown(about).running() ? "Die Berater wägen gerade ab." : "", what);
    }

    private void price() {
        DebateDesk.About wanted = about;
        if (wanted == null || desk.shown(wanted).running()) return;
        desk.price(wanted, price -> {
            if (about != null && about.key().equals(wanted.key())) offer(mayAsk.isVisible(), OFFER + (price.possible() ? ", " + price.words() : ".\n" + price.words()));
        });
    }

    private void ask() {
        if (about == null) return;
        voice.stop();
        awaited = about.key();
        desk.hold(about);
        reveal.run();
    }

    private void told(String key) {
        if (about == null || !about.key().equals(key)) return;
        DebateDesk.Shown now = desk.shown(about);
        offer(mayAsk.isVisible(), OFFER);
        changed.run();
        if (now.running() || !awaited.equals(key)) return;
        awaited = "";
        // An answer the user has asked for is read aloud like every other answer of these advisors.
        if (now.problem().isEmpty() && now.debate() != null && SoundSwitch.get().on()) {
            voice.readUnasked(BOTH, Stream.of(now.debate().pro(), now.debate().contra()).filter(speech -> AdvisorHabits.shared().aloud(speech.advisor())).toList());
        }
    }

    // ---- what they say

    /** What stands above the reasons of one side; {@code null} for nothing. */
    Node speech(boolean pro) {
        if (about == null) return null;
        DebateDesk.Shown now = desk.shown(about);
        if (now.debate() == null) return now.running() ? thinking(pro) : null;
        IdeaDebate debate = now.debate();
        Speech speech = pro ? debate.pro() : debate.contra();
        LocalDate day = LocalDate.ofInstant(debate.at(), IdeasView.ZONE);
        HBox head = SpeechCard.head(speech.advisor(), day.equals(today.get()) ? "" : IdeaText.day(day, today.get()), now.running() ? SpeechCard.busy() : speaker(debate, pro));
        Label words = IdeaList.sentence(IdeaList.glue(speech.text()));
        words.setTooltip(IdeaList.tip("Gesagt am " + IdeaText.day(day, today.get()) + " um " + TIME.format(debate.at().atZone(IdeasView.ZONE))
                + " Uhr, gestützt auf die Gründe und Zahlen von da"));
        words.setId(pro ? "idea-speech-pro" : "idea-speech-contra");
        return new SpeechCard(head, words);
    }

    private static Node thinking(boolean pro) {
        // Who speaks for an idea of an advisor is only known with the answer; until then nobody is named.
        HBox line = new HBox(6, SpeechCard.busy(), IdeaList.label(pro ? "Ein Berater sucht, was dafür spricht …" : "Einer sucht, was dagegen spricht …", "muted"));
        line.setAlignment(Pos.CENTER_LEFT);
        return new SpeechCard(line);
    }

    /** The one beside what speaks for it reads both, the other only what speaks against it. */
    private Node speaker(IdeaDebate debate, boolean pro) {
        Speaker speaker = new Speaker(voice, pro ? BOTH : CONTRA, pro ? List.of(debate.pro(), debate.contra()) : List.of(debate.contra()));
        speaker.setId(pro ? "idea-read-both" : "idea-read-contra");
        return speaker;
    }

    /** One quiet line on why there is nothing to read or to hear; {@code null} when all is well. */
    Node problem() {
        if (about == null) return null;
        DebateDesk.Shown now = desk.shown(about);
        String text = now.problem().isEmpty() ? voice.problem(BOTH) + voice.problem(CONTRA) : now.problem();
        if (text.isEmpty()) return null;
        Label line = IdeaList.sentence(text, "idea-critical");
        line.setId("idea-weigh-problem");
        if (!now.noModel()) return line;
        Hyperlink way = new Hyperlink("Sprachmodell einrichten");
        way.setId("idea-weigh-model");
        way.getStyleClass().add("idea-link");
        way.setOnAction(action -> Accesses.running().ifPresent(accesses -> accesses.open(way.getScene().getWindow(), ModelAccess.ID)));
        return new VBox(0, line, way);
    }

    @Override public void close() {
        unwatch.run();
    }
}
