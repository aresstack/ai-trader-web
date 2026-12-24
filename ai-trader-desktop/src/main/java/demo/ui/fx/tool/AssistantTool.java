package demo.ui.fx.tool;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.advisors.AdvisorCall;
import com.aresstack.aitrader.application.advisors.AdvisorVoice;
import com.aresstack.aitrader.application.advisors.AdvisorDesk;
import com.aresstack.aitrader.application.advisors.AdvisorMessage;
import com.aresstack.aitrader.application.advisors.AdvisorReplies;
import demo.ui.fx.assistant.AdvisorPortrait;
import demo.ui.fx.assistant.ModelSettings;
import demo.ui.fx.assistant.ModelSettingsDialog;
import demo.ui.fx.assistant.Staff;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

/**
 * The staff: one tab per advisor, each with its picture, its field and its own conversation, as with the advisors
 * of a strategy game. What the user writes goes to the chosen advisor, who answers with the language model chosen
 * behind the gear; the answer appears while it is being written. An advisor without a model says so once instead
 * of staying silent. The development advisor is answered from outside the application through the desk's tools
 * and appears here like the others. The receiver beside the gear starts a spoken conversation with the chosen
 * advisor, as on the phone: the user speaks, the advisor answers aloud, and everything said stands in the
 * written conversation as well.
 */
public final class AssistantTool implements AutoCloseable {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMANY);

    private final BorderPane root = new BorderPane();
    private final AdvisorDesk desk;
    private final Map<String, ToggleButton> tabs = new LinkedHashMap<>();
    private final VBox transcript = new VBox(8);
    private final ScrollPane scroll = new ScrollPane(transcript);
    private final HBox heading = new HBox(10);
    private final TextField input = new TextField();
    private final Button gear;
    private final Button phone = new Button();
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

        HBox tabBar = new HBox(4);
        tabBar.getStyleClass().add("advisor-tabs");
        ToggleGroup group = new ToggleGroup();
        for (Advisor advisor : desk.staff()) {
            ToggleButton tab = new ToggleButton(advisor.name(), AdvisorPortrait.of(advisor, 22));
            tab.getStyleClass().add("advisor-tab");
            tab.setToggleGroup(group);
            tab.setFocusTraversable(false);
            tab.setMinWidth(Region.USE_PREF_SIZE); // a name is never cut off
            tab.setTooltip(new Tooltip(advisor.title() + " · " + advisor.field()));
            tab.setStyle("-advisor-colour: " + web(AdvisorPortrait.colour(advisor)) + ";");
            tab.setOnAction(event -> {
                // A toggle group lets the user switch the chosen one off; one advisor is always chosen.
                tab.setSelected(true);
                choose(advisor);
            });
            tabs.put(advisor.id(), tab);
            tabBar.getChildren().add(tab);
        }
        gear = new Button();
        gear.setGraphic(Icons.of(Icons.GEAR, 14));
        gear.getStyleClass().add("icon-button");
        gear.setFocusTraversable(false);
        gear.setTooltip(new Tooltip("Sprachmodell der Berater wählen"));
        gear.setOnAction(event -> {
            ModelSettings current = settings.get();
            if (current != null) ModelSettingsDialog.show(current, root.getScene() == null ? null : root.getScene().getWindow());
        });

        phone.setGraphic(Icons.of(Icons.PHONE, 16));
        phone.getStyleClass().addAll("icon-button", "advisor-phone");
        phone.setFocusTraversable(false);
        phone.setTooltip(new Tooltip("Mit dem Berater sprechen"));
        phone.setOnAction(event -> {
            if (call == null) startCall();
            else call.hangUp();
        });
        callState.getStyleClass().add("advisor-call-state");
        callState.setWrapText(true);
        callState.setManaged(false);
        callState.setVisible(false);

        heading.getStyleClass().add("advisor-heading");
        heading.setAlignment(Pos.CENTER_LEFT);
        VBox top = new VBox(tabBar, heading, callState);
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

    /** Shows the advisor's picture, field and conversation. */
    private void choose(Advisor advisor) {
        chosen = advisor;
        tabs.forEach((id, tab) -> tab.setSelected(id.equals(advisor.id())));
        Label title = new Label(advisor.title());
        title.getStyleClass().add("advisor-title");
        Label field = new Label(advisor.field());
        field.getStyleClass().add("advisor-field");
        field.setWrapText(true);
        VBox words = new VBox(2, title, field);
        HBox.setHgrow(words, Priority.ALWAYS);
        heading.getChildren().setAll(AdvisorPortrait.of(advisor, 56), words, phone, gear);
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
        if (asked.answer() != Advisor.Answer.MODEL) return;
        ModelSettings current = settings.get();
        if (current == null || !current.get().complete()) {
            // Nobody answers for this advisor yet. Say so once, in its own voice, rather than leave the question hanging.
            if (first) {
                desk.say(asked.id(), "Ich habe noch kein Sprachmodell und kann dir nicht antworten. "
                        + (current == null ? "Deine Frage bleibt hier stehen."
                        : "Über das Zahnrad oben rechts wählst du eines aus."));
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
        phone.setTooltip(new Tooltip("Auflegen"));
        Thread line = new Thread(started[0]::run, "advisor-call-" + advisor.id());
        line.setDaemon(true);
        line.start();
    }

    private void callChanged(AdvisorCall changed, Advisor advisor, AdvisorCall.State state, String note) {
        if (changed != call) return;
        String text = switch (state) {
            case LISTENING -> "Gespräch mit dem " + advisor.title() + " · hört zu …";
            case THINKING -> "Gespräch mit dem " + advisor.title() + " · denkt nach …";
            case SPEAKING -> "Gespräch mit dem " + advisor.title() + " · spricht …";
            case ENDED -> note;
        };
        if (state == AdvisorCall.State.ENDED) {
            call = null;
            phone.getStyleClass().remove("calling");
            phone.setTooltip(new Tooltip("Mit dem Berater sprechen"));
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
        ToggleButton tab = tabs.get(message.advisorId());
        if (chosen != null && chosen.id().equals(message.advisorId())) {
            transcript.getChildren().add(bubble(message));
            showDraft();
            toEnd();
        } else if (tab != null && message.speaker() == AdvisorMessage.Speaker.ADVISOR
                && !tab.getStyleClass().contains("unread")) {
            // The advisor said something while another one was on screen.
            tab.getStyleClass().add("unread");
        }
        if (tab != null && chosen != null && chosen.id().equals(message.advisorId())) tab.getStyleClass().remove("unread");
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
        tabs.get(chosen.id()).getStyleClass().remove("unread");
        // The new bubble has no height before the next layout pass; scroll after it.
        Platform.runLater(() -> scroll.setVvalue(1));
    }

    private static String web(Color colour) {
        return String.format(Locale.ROOT, "#%02x%02x%02x", Math.round(colour.getRed() * 255),
                Math.round(colour.getGreen() * 255), Math.round(colour.getBlue() * 255));
    }

    public Node node() {
        return root;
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
