package demo.ui.fx.tool;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.advisors.AdvisorCall;
import com.aresstack.aitrader.application.advisors.AdvisorVoice;
import com.aresstack.aitrader.application.advisors.AdvisorDesk;
import com.aresstack.aitrader.application.advisors.AdvisorMessage;
import com.aresstack.aitrader.application.advisors.AdvisorReplies;
import com.aresstack.aitrader.application.advisors.AdvisorAnswer;
import demo.ui.fx.assistant.AdvisorDetails;
import demo.ui.fx.assistant.AdvisorPortrait;
import demo.ui.fx.assistant.AdvisorPresence;
import demo.ui.fx.assistant.AdvisorScene;
import demo.ui.fx.assistant.AdvisorStack;
import demo.ui.fx.assistant.ModelSettings;
import demo.ui.fx.assistant.ModelSettingsDialog;
import demo.ui.fx.assistant.Staff;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.workspace.FxWorkspace;
import demo.ui.fx.ui.IconButton;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

/**
 * The staff, each advisor with its own conversation, as with the advisors of a strategy game. The window has no
 * heading of its own: the advisors lie as a stack of round pictures in the middle of the window's title bar, the
 * chosen one in front, and the window is named after it. What an advisor is for stands in the tooltips only, so
 * the window belongs to the conversation. What the user writes goes to the chosen advisor, who answers with the language model chosen
 * behind the sliders; the answer appears while it is being written. An advisor without a model says so once instead
 * of staying silent. The research advisor is answered from outside the application through the desk's tools
 * and appears here like the others. The receiver beside the sliders starts a spoken conversation with the chosen
 * advisor, as on the phone: the user speaks, the advisor answers aloud, and everything said stands in the
 * written conversation as well.
 */
public final class AssistantTool implements AutoCloseable {
    private static final String TO_TEXT = "Zur Textansicht: Verlauf und Einzelheiten lesen", TO_TALK = "Zurück zum Gespräch";
    private static final String READING_KEY = "assistant.reading";
    private static final String CALL = "Mit dem Berater sprechen", HANG_UP = "Auflegen";
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMANY);

    private final BorderPane root = new BorderPane();
    private final AdvisorDesk desk;
    private final AdvisorStack stack;
    /** The chosen advisor's title; the window carries it as its name. */
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("");
    private final VBox transcript = new VBox(8);
    private final ScrollPane scroll = new ScrollPane(transcript);
    /** The advisor in person; the written conversation lies in front of it when the user switches to reading. */
    private final AdvisorScene scene = new AdvisorScene(() -> setReading(true));
    private final IconButton reading = new IconButton(Icons.LIST, TO_TEXT);
    private final boolean remember;
    private final TextField input = new TextField();
    private final IconButton gear = new IconButton(Icons.SLIDERS, "Sprachmodell der Berater wählen");
    private final IconButton phone = new IconButton(Icons.PHONE, CALL);
    private final Label callState = new Label();
    private final Supplier<AdvisorVoice> voice;
    /** The spoken conversation that is running, or null; changed on the UI thread only. */
    private AdvisorCall call;
    private final AutoCloseable listening;
    private final AutoCloseable drafting;
    private final AdvisorReplies replies;
    private final Supplier<ModelSettings> settings;
    /** Advisor id to the answer being written; "…" while nothing has arrived yet. */
    private final Map<String, String> drafts = new LinkedHashMap<>();
    /** The advisors that are answering right now; changed on the UI thread only. */
    private final java.util.Set<String> answering = new java.util.HashSet<>();
    private Advisor callAdvisor;
    private AdvisorPresence.Mood callMood = AdvisorPresence.Mood.REST;
    private Node draftRow;
    private Label draftText;
    private Advisor chosen;

    public AssistantTool(FxWorkspace workspace) {
        this(Staff.desk(), Staff.replies(), Staff::settings, Staff::voice, true);
    }

    /** Conversations without a model, for tests and the design preview. */
    public AssistantTool(AdvisorDesk desk) {
        this(desk, new AdvisorReplies(desk, null, null), () -> null, () -> null);
    }

    /**
     * @param settings the model settings, asked when they are needed; null from it means the advisors have no
     *                 model in this run and the gear is of no use
     */
    public AssistantTool(AdvisorDesk desk, AdvisorReplies replies, Supplier<ModelSettings> settings) {
        this(desk, replies, settings, () -> null);
    }

    /** @param voice ear and voice for a spoken conversation; null from it means there is none in this run */
    public AssistantTool(AdvisorDesk desk, AdvisorReplies replies, Supplier<ModelSettings> settings,
                         Supplier<AdvisorVoice> voice) {
        this(desk, replies, settings, voice, false);
    }

    /** @param remember whether the choice between conversation and text view outlasts the program */
    private AssistantTool(AdvisorDesk desk, AdvisorReplies replies, Supplier<ModelSettings> settings,
                          Supplier<AdvisorVoice> voice, boolean remember) {
        this.remember = remember;
        this.desk = desk;
        this.replies = replies;
        this.settings = settings;
        this.voice = voice;
        root.getStyleClass().add("advisors");

        stack = new AdvisorStack(desk.staff(), this::choose);
        stack.setId("advisor-stack");
        gear.setId("advisor-model");
        gear.setOnAction(event -> chooseModel());
        phone.setId("advisor-phone");
        phone.getStyleClass().add("advisor-phone");
        phone.setOnAction(event -> toggleCall());
        callState.getStyleClass().add("advisor-call-state");
        callState.setWrapText(true);
        callState.setManaged(false);
        callState.setVisible(false);

        VBox top = new VBox(callState);
        root.setTop(top);

        transcript.getStyleClass().add("advisor-transcript");
        transcript.setFillWidth(true);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("advisor-scroll");
        scroll.setVisible(false);
        StackPane centre = new StackPane(scene, scroll);
        centre.setMinSize(0, 0);
        root.setCenter(centre);
        reading.setId("advisor-reading");
        reading.setOnAction(event -> setReading(!scene.reading()));

        input.setPromptText("Nachricht …");
        input.setOnAction(event -> send());
        HBox.setHgrow(input, Priority.ALWAYS);
        Button send = new Button();
        send.setGraphic(Icons.of(Icons.SEND, 14));
        send.getStyleClass().add("icon-button");
        send.setFocusTraversable(false);
        send.setOnAction(event -> send());
        HBox composer = new HBox(reading, input, send);
        composer.getStyleClass().add("chat-composer");
        composer.setAlignment(Pos.CENTER_LEFT);
        BorderPane.setMargin(composer, new Insets(6, 8, 8, 8));
        root.setBottom(composer);

        listening = desk.onMessage(message -> Platform.runLater(() -> arrived(message)));
        drafting = replies.onDraft((advisorId, text) -> Platform.runLater(() -> drafted(advisorId, text)));
        choose(desk.staff().get(0));
        if (remember && preferences().getBoolean(READING_KEY, false)) setReading(true);
    }

    private static java.util.prefs.Preferences preferences() {
        return java.util.prefs.Preferences.userNodeForPackage(AssistantTool.class);
    }

    /**
     * Switches between the conversation, the advisor in person with what it said last, and the text view, the
     * whole written conversation with the details in front of the faded advisor. Only the user switches; the
     * view stays as chosen, also for the next advisor and the next start.
     */
    public void setReading(boolean on) {
        scene.setReading(on);
        scroll.setVisible(on);
        reading.setIcon(on ? Icons.CHAT : Icons.LIST);
        reading.setTooltipText(on ? TO_TALK : TO_TEXT);
        reading.getStyleClass().remove("has-details");
        if (on) toEnd();
        else showSaid();
        if (remember) preferences().putBoolean(READING_KEY, on);
    }

    public boolean reading() {
        return scene.reading();
    }

    /**
     * Puts into the speech bubble what the chosen advisor is saying or said last: the answer being written, or
     * else its last answer if nothing was asked after it.
     */
    private void showSaid() {
        if (chosen == null) return;
        String draft = drafts.get(chosen.id());
        if (draft != null) {
            String soFar = AdvisorAnswer.spokenSoFar(draft).strip();
            scene.say(soFar.isEmpty() ? "…" : soFar, draft, false);
            return;
        }
        List<AdvisorMessage> conversation = desk.conversation(chosen.id());
        AdvisorMessage last = conversation.isEmpty() ? null : conversation.get(conversation.size() - 1);
        if (last == null || last.speaker() != AdvisorMessage.Speaker.ADVISOR) {
            scene.say(null, null, false);
            markDetails(false);
            return;
        }
        AdvisorAnswer answer = AdvisorAnswer.of(last.text());
        scene.say(answer.spoken(), last.text(), answer.hasDetails());
        markDetails(answer.hasDetails());
    }

    /** The switch to the text view shows quietly that the last answer has details to read. */
    private void markDetails(boolean details) {
        reading.getStyleClass().remove("has-details");
        if (details && !scene.reading()) reading.getStyleClass().add("has-details");
    }

    /** Brings the advisor with this id to the front, as a click on its picture does. */
    public void show(String advisorId) {
        desk.advisor(advisorId).ifPresent(this::choose);
    }

    /** Brings the advisor to the front and shows its name and conversation. */
    private void choose(Advisor advisor) {
        chosen = advisor;
        stack.choose(advisor.id());
        title.set(advisor.title());
        input.setPromptText("Frage an den " + advisor.title() + " …");
        scene.show(advisor);
        scene.mood(callMood(advisor));
        transcript.getChildren().clear();
        for (AdvisorMessage message : desk.conversation(advisor.id())) transcript.getChildren().add(bubble(message));
        draftRow = null;
        showDraft();
        showSaid();
        toEnd();
    }

    /** What a moving figure of this advisor should be doing right now. */
    private AdvisorPresence.Mood callMood(Advisor advisor) {
        if (call != null && callAdvisor == advisor) return callMood;
        return drafts.containsKey(advisor.id()) ? AdvisorPresence.Mood.THINKING : AdvisorPresence.Mood.REST;
    }

    private void send() {
        String text = input.getText();
        if (text == null || text.isBlank() || chosen == null) return;
        input.clear();
        boolean first = desk.conversation(chosen.id()).stream()
                .noneMatch(message -> message.speaker() == AdvisorMessage.Speaker.USER);
        Advisor asked = chosen;
        desk.ask(asked.id(), text);
        ModelSettings current = settings.get();
        if (current == null || !current.get().complete()) {
            // Nobody answers for this advisor yet. Say so once, in its own voice, rather than leave the question hanging.
            if (first) {
                desk.say(asked.id(), "Ich habe noch kein Sprachmodell und kann dir nicht antworten. "
                        + (current == null ? "Deine Frage bleibt hier stehen."
                        : "Über die Regler oben rechts wählst du eines aus."));
            }
            return;
        }
        answer(asked);
    }

    /** Lets the advisor answer in the background; one answer at a time per advisor. */
    private void answer(Advisor advisor) {
        // Still answering: what was asked meanwhile is answered right after, see below.
        if (!answering.add(advisor.id())) return;
        long seen = questions(advisor.id());
        drafted(advisor.id(), "…");
        Thread worker = new Thread(() -> {
            try {
                replies.answer(advisor.id(), () -> false);
            } finally {
                Platform.runLater(() -> {
                    answering.remove(advisor.id());
                    if (questions(advisor.id()) > seen) answer(advisor);
                });
            }
        }, "advisor-" + advisor.id());
        worker.setDaemon(true);
        worker.start();
    }

    private long questions(String advisorId) {
        return desk.conversation(advisorId).stream()
                .filter(message -> message.speaker() == AdvisorMessage.Speaker.USER).count();
    }

    /** Picks up the receiver: a spoken conversation with the chosen advisor, on a thread of its own. */
    private void startCall() {
        AdvisorVoice ears = voice.get();
        if (ears == null || chosen == null) return;
        Advisor advisor = chosen;
        AdvisorCall[] started = new AdvisorCall[1];
        started[0] = new AdvisorCall(advisor.id(), desk, replies, ears,
                (state, note) -> Platform.runLater(() -> callChanged(started[0], advisor, state, note)));
        call = started[0];
        phone.getStyleClass().add("calling");
        phone.setTooltipText(HANG_UP);
        Thread line = new Thread(started[0]::run, "advisor-call-" + advisor.id());
        line.setDaemon(true);
        line.start();
    }

    private void callChanged(AdvisorCall changed, Advisor advisor, AdvisorCall.State state, String note) {
        if (changed != call) return;
        // Who is on the line and what it is doing, only while the call runs; how it ended (also why it could not
        // start) stays until the next call.
        String text = switch (state) {
            case LISTENING -> advisor.title() + " hört zu …";
            case THINKING -> advisor.title() + " denkt nach …";
            case SPEAKING -> advisor.title() + " spricht …";
            case ENDED -> note == null ? "" : note;
        };
        callAdvisor = state == AdvisorCall.State.ENDED ? null : advisor;
        callMood = switch (state) {
            case LISTENING -> AdvisorPresence.Mood.LISTENING;
            case THINKING -> AdvisorPresence.Mood.THINKING;
            case SPEAKING -> AdvisorPresence.Mood.SPEAKING;
            case ENDED -> AdvisorPresence.Mood.REST;
        };
        if (chosen == advisor) scene.mood(callMood);
        if (state == AdvisorCall.State.ENDED) {
            call = null;
            phone.getStyleClass().remove("calling");
            phone.setTooltipText(CALL);
        }
        callState.setText(text);
        callState.setVisible(!text.isEmpty());
        callState.setManaged(!text.isEmpty());
    }

    /** The answer so far of an advisor that is writing; an empty text ends the draft. */
    private void drafted(String advisorId, String text) {
        String before = drafts.get(advisorId);
        if (text == null || text.isEmpty()) drafts.remove(advisorId);
        else drafts.put(advisorId, text);
        if (chosen != null && chosen.id().equals(advisorId)) {
            // A figure moves its mouth to what is new of the said part; outside a call nothing is heard, but
            // the advisor is seen speaking while its answer appears.
            String said = text == null ? "" : AdvisorAnswer.spokenSoFar(text);
            String saidBefore = before == null || before.equals("…") ? "" : AdvisorAnswer.spokenSoFar(before);
            if (!said.equals("…") && said.length() > saidBefore.length() && said.startsWith(saidBefore)) {
                if (call == null) scene.mood(AdvisorPresence.Mood.SPEAKING);
                scene.speaks(said.substring(saidBefore.length()));
            }
            if (drafts.get(advisorId) == null && call == null) scene.mood(AdvisorPresence.Mood.REST);
            else if ("…".equals(text) && call == null) scene.mood(AdvisorPresence.Mood.THINKING);
            showSaid();
            showDraft();
            toEnd();
        }
    }

    /** Shows, updates or removes the draft of the chosen advisor at the end of the transcript. */
    private void showDraft() {
        String text = chosen == null ? null : drafts.get(chosen.id());
        if (text == null) {
            if (draftRow != null) transcript.getChildren().remove(draftRow);
            draftRow = null;
            return;
        }
        if (draftRow == null) {
            draftText = new Label();
            draftText.setWrapText(true);
            VBox bubble = new VBox(draftText);
            bubble.getStyleClass().addAll("chat-bubble", "draft");
            bubble.setMaxWidth(Region.USE_PREF_SIZE);
            Region gap = new Region();
            gap.setMinWidth(28);
            HBox.setHgrow(gap, Priority.ALWAYS);
            HBox row = new HBox(8, AdvisorPortrait.of(chosen, 26), bubble, gap);
            row.setAlignment(Pos.TOP_LEFT);
            HBox.setHgrow(bubble, Priority.SOMETIMES);
            draftRow = row;
        }
        // While it is written the answer shows what is said; the details appear with the finished message.
        String said = AdvisorAnswer.spokenSoFar(text).strip();
        draftText.setText(said.isEmpty() ? "…" : said);
        // The draft stays last, also when a message arrived meanwhile.
        transcript.getChildren().remove(draftRow);
        transcript.getChildren().add(draftRow);
    }

    private void arrived(AdvisorMessage message) {
        if (chosen != null && chosen.id().equals(message.advisorId())) {
            transcript.getChildren().add(bubble(message));
            showDraft();
            showSaid();
            toEnd();
        } else if (message.speaker() == AdvisorMessage.Speaker.ADVISOR) {
            // The advisor said something while another one was in front.
            stack.setUnread(message.advisorId(), true);
        }
    }

    private Node bubble(AdvisorMessage message) {
        boolean user = message.speaker() == AdvisorMessage.Speaker.USER;
        AdvisorAnswer answer = user ? new AdvisorAnswer(message.text(), "") : AdvisorAnswer.of(message.text());
        Label text = new Label(answer.spoken());
        text.setWrapText(true);
        Label time = new Label(TIME.format(message.time().atZone(ZoneId.systemDefault())));
        time.getStyleClass().add("advisor-time");
        VBox bubble = new VBox(2, text, time);
        if (answer.hasDetails()) {
            Region line = new Region();
            line.getStyleClass().add("advisor-details-line");
            bubble.getChildren().addAll(1, List.of(line, AdvisorDetails.of(answer.details())));
        }
        MenuItem copy = new MenuItem("Kopieren");
        copy.setOnAction(event -> {
            javafx.scene.input.ClipboardContent content = new javafx.scene.input.ClipboardContent();
            content.putString(message.text());
            javafx.scene.input.Clipboard.getSystemClipboard().setContent(content);
        });
        javafx.scene.control.ContextMenu menu = new javafx.scene.control.ContextMenu(copy);
        bubble.setOnContextMenuRequested(event -> menu.show(bubble, event.getScreenX(), event.getScreenY()));
        bubble.getStyleClass().add("chat-bubble");
        if (user) bubble.getStyleClass().add("user");
        bubble.setMaxWidth(Region.USE_PREF_SIZE);
        Region gap = new Region();
        gap.setMinWidth(28);
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox row = user ? new HBox(gap, bubble) : new HBox(8, portrait(message), bubble, gap);
        row.setAlignment(Pos.TOP_LEFT);
        HBox.setHgrow(bubble, Priority.SOMETIMES);
        return row;
    }

    private Node portrait(AdvisorMessage message) {
        return desk.advisor(message.advisorId()).map(advisor -> AdvisorPortrait.of(advisor, 26)).orElseGet(Region::new);
    }

    private void toEnd() {
        stack.setUnread(chosen.id(), false);
        // The new bubble has no height before the next layout pass; scroll after it.
        Platform.runLater(() -> scroll.setVvalue(1));
    }

    private void chooseModel() {
        ModelSettings current = settings.get();
        if (current != null) ModelSettingsDialog.show(current, root.getScene() == null ? null : root.getScene().getWindow());
    }

    private void toggleCall() {
        if (call == null) startCall();
        else call.hangUp();
    }

    public Node node() {
        return root;
    }

    /** The chosen advisor's title, as the name of the window. */
    public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    /** The stack of advisors, for the middle of the window's title bar. */
    public Node headerCentre() {
        return stack;
    }

    /** The receiver, which stands directly after the advisor's name, as in a meeting. */
    public List<Node> titleControls() {
        return List.of(phone);
    }

    /** The model choice, for the right of the title bar. */
    public List<Node> headerControls() {
        return List.of(gear);
    }

    /** The same as the buttons in the title bar, which give way in a narrow window. */
    public List<MenuItem> options() {
        MenuItem talk = new MenuItem(call == null ? CALL : HANG_UP);
        talk.setOnAction(event -> toggleCall());
        MenuItem model = new MenuItem("Sprachmodell wählen …");
        model.setOnAction(event -> chooseModel());
        MenuItem view = new MenuItem(scene.reading() ? "Gespräch" : "Textansicht");
        view.setOnAction(event -> setReading(!scene.reading()));
        return List.of(talk, model, view);
    }

    @Override public void close() {
        try {
            if (call != null) call.hangUp();
            listening.close();
            drafting.close();
            scene.dispose();
        } catch (Exception ignored) {
            // Removing a listener cannot fail.
        }
    }
}
