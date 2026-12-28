package demo.ui.fx.tool;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.advisors.AdvisorCall;
import com.aresstack.aitrader.application.advisors.AdvisorVoice;
import com.aresstack.aitrader.application.advisors.AdvisorDesk;
import com.aresstack.aitrader.application.advisors.AdvisorMessage;
import com.aresstack.aitrader.application.advisors.AdvisorReplies;
import demo.ui.fx.assistant.AdvisorPortrait;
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
    private static final String CALL = "Mit dem Berater sprechen", HANG_UP = "Auflegen";
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMANY);

    private final BorderPane root = new BorderPane();
    private final AdvisorDesk desk;
    private final AdvisorStack stack;
    /** The chosen advisor's title; the window carries it as its name. */
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("");
    private final VBox transcript = new VBox(8);
    private final ScrollPane scroll = new ScrollPane(transcript);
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
    private Node draftRow;
    private Label draftText;
    private Advisor chosen;

    public AssistantTool(FxWorkspace workspace) {
        this(Staff.desk(), Staff.replies(), Staff::settings, Staff::voice);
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
        root.setCenter(scroll);

        input.setPromptText("Nachricht …");
        input.setOnAction(event -> send());
        HBox.setHgrow(input, Priority.ALWAYS);
        Button send = new Button();
        send.setGraphic(Icons.of(Icons.SEND, 14));
        send.getStyleClass().add("icon-button");
        send.setFocusTraversable(false);
        send.setOnAction(event -> send());
        HBox composer = new HBox(input, send);
        composer.getStyleClass().add("chat-composer");
        composer.setAlignment(Pos.CENTER_LEFT);
        BorderPane.setMargin(composer, new Insets(6, 8, 8, 8));
        root.setBottom(composer);

        listening = desk.onMessage(message -> Platform.runLater(() -> arrived(message)));
        drafting = replies.onDraft((advisorId, text) -> Platform.runLater(() -> drafted(advisorId, text)));
        choose(desk.staff().get(0));
    }

    /** Brings the advisor to the front and shows its name and conversation. */
    private void choose(Advisor advisor) {
        chosen = advisor;
        stack.choose(advisor.id());
        title.set(advisor.title());
        input.setPromptText("Frage an den " + advisor.title() + " …");
        transcript.getChildren().clear();
        for (AdvisorMessage message : desk.conversation(advisor.id())) transcript.getChildren().add(bubble(message));
        draftRow = null;
        showDraft();
        toEnd();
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
        if (text == null || text.isEmpty()) drafts.remove(advisorId);
        else drafts.put(advisorId, text);
        if (chosen != null && chosen.id().equals(advisorId)) {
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
        draftText.setText(text);
        // The draft stays last, also when a message arrived meanwhile.
        transcript.getChildren().remove(draftRow);
        transcript.getChildren().add(draftRow);
    }

    private void arrived(AdvisorMessage message) {
        if (chosen != null && chosen.id().equals(message.advisorId())) {
            transcript.getChildren().add(bubble(message));
            showDraft();
            toEnd();
        } else if (message.speaker() == AdvisorMessage.Speaker.ADVISOR) {
            // The advisor said something while another one was in front.
            stack.setUnread(message.advisorId(), true);
        }
    }

    private Node bubble(AdvisorMessage message) {
        boolean user = message.speaker() == AdvisorMessage.Speaker.USER;
        Label text = new Label(message.text());
        text.setWrapText(true);
        Label time = new Label(TIME.format(message.time().atZone(ZoneId.systemDefault())));
        time.getStyleClass().add("advisor-time");
        VBox bubble = new VBox(2, text, time);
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

    /** Receiver and model choice, for the title bar. */
    public List<Node> headerControls() {
        return List.of(phone, gear);
    }

    /** The same as the buttons in the title bar, which give way in a narrow window. */
    public List<MenuItem> options() {
        MenuItem talk = new MenuItem(call == null ? CALL : HANG_UP);
        talk.setOnAction(event -> toggleCall());
        MenuItem model = new MenuItem("Sprachmodell wählen …");
        model.setOnAction(event -> chooseModel());
        return List.of(talk, model);
    }

    @Override public void close() {
        try {
            if (call != null) call.hangUp();
            listening.close();
            drafting.close();
        } catch (Exception ignored) {
            // Removing a listener cannot fail.
        }
    }
}
