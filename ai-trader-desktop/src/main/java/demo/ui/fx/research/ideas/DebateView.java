package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.ideas.IdeaText;
import com.aresstack.aitrader.domain.ideas.IdeaDebate;
import com.aresstack.aitrader.domain.ideas.IdeaDebate.Speech;
import demo.ui.fx.assistant.AdvisorHabits;
import demo.ui.fx.assistant.AdvisorPortrait;
import demo.ui.fx.assistant.Staff;
import demo.ui.fx.setup.access.Accesses;
import demo.ui.fx.setup.access.ModelAccess;
import demo.ui.fx.sound.SoundSwitch;
import demo.ui.fx.sound.VoiceActivity;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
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
    private final DebateVoice voice;
    private final Runnable unwatch;
    private final Button ask = new Button("Abwägen");
    private final IdeaDetail.Action mayAsk = new IdeaDetail.Action(ask);
    private DebateDesk.About about;
    /** What was asked for here and not yet answered; its answer is read aloud when it comes. */
    private String awaited = "";

    /**
     * @param changed told when what {@link #speech} returns is another
     * @param reveal  brings that into view
     */
    DebateView(DebateDesk desk, Supplier<LocalDate> today, Runnable changed, Runnable reveal) {
        this.desk = desk;
        this.today = today;
        this.changed = changed;
        this.reveal = reveal;
        voice = new DebateVoice(Staff::voice, VoiceActivity.get(), Platform::runLater, changed);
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
        HBox head = head(speech.advisor(), day.equals(today.get()) ? "" : IdeaText.day(day, today.get()));
        if (now.running()) head.getChildren().add(busy());
        else head.getChildren().add(speaker(pro ? BOTH : CONTRA, pro ? List.of(debate.pro(), debate.contra()) : List.of(debate.contra())));
        Label words = IdeaList.sentence(IdeaList.glue(speech.text()));
        words.setTooltip(IdeaList.tip("Gesagt am " + IdeaText.day(day, today.get()) + " um " + TIME.format(debate.at().atZone(IdeasView.ZONE))
                + " Uhr, gestützt auf die Gründe und Zahlen von da"));
        words.setId(pro ? "idea-speech-pro" : "idea-speech-contra");
        return card(head, words);
    }

    private static Node thinking(boolean pro) {
        // Who speaks for an idea of an advisor is only known with the answer; until then nobody is named.
        HBox line = new HBox(6, busy(), IdeaList.label(pro ? "Ein Berater sucht, was dafür spricht …" : "Einer sucht, was dagegen spricht …", "muted"));
        line.setAlignment(Pos.CENTER_LEFT);
        return card(line);
    }

    private static Node card(Node... parts) {
        VBox card = new VBox(4, parts);
        card.getStyleClass().add("idea-speech");
        return card;
    }

    private static HBox head(String id, String day) {
        Optional<Advisor> advisor = Staff.desk().advisor(id);
        HBox head = new HBox(6);
        head.setAlignment(Pos.CENTER_LEFT);
        advisor.ifPresent(one -> head.getChildren().add(AdvisorPortrait.of(one, 24)));
        head.getChildren().add(IdeaList.label(advisor.map(Advisor::title).orElse(id), "idea-strong"));
        if (!day.isEmpty()) head.getChildren().add(IdeaList.figure(day, "muted"));
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        head.getChildren().add(gap);
        return head;
    }

    private static Node busy() {
        ProgressIndicator busy = new ProgressIndicator();
        busy.setMinSize(14, 14);
        busy.setPrefSize(14, 14);
        busy.setMaxSize(14, 14);
        return busy;
    }

    private Node speaker(String place, List<Speech> speeches) {
        boolean reading = voice.reading(place);
        IconButton button = new IconButton(reading ? Icons.STOP : Icons.SPEAKER, reading ? "Vorlesen beenden" : speeches.size() > 1 ? "Beide vorlesen" : "Vorlesen");
        button.setId(place.equals(BOTH) ? "idea-read-both" : "idea-read-contra");
        button.setOnAction(action -> {
            if (voice.reading(place)) voice.stop();
            else voice.read(place, speeches);
        });
        return button;
    }

    /** One quiet line on why there is nothing to read or to hear; {@code null} when all is well. */
    Node problem() {
        if (about == null) return null;
        DebateDesk.Shown now = desk.shown(about);
        String text = now.problem().isEmpty() ? voice.problem() : now.problem();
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
        voice.stop();
    }
}
