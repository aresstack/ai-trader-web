package demo.ui.fx.tool;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.advisors.AdvisorCall;
import com.aresstack.aitrader.application.advisors.AdvisorVoice;
import com.aresstack.aitrader.application.advisors.AdvisorDesk;
import com.aresstack.aitrader.application.advisors.AdvisorMessage;
import com.aresstack.aitrader.application.advisors.AdvisorReplies;
import com.aresstack.aitrader.application.advisors.AdvisorTelling;
import com.aresstack.aitrader.application.advisors.VoiceProgress;
import com.aresstack.aitrader.application.advisors.AdvisorAnswer;
import com.aresstack.aitrader.application.advisors.AdvisorAttachment;
import demo.ui.fx.assistant.AdvisorComposer;
import demo.ui.fx.assistant.Suggestions;
import com.aresstack.aitrader.application.advisors.AdvisorContext;
import demo.ui.fx.assistant.AdvisorDetails;
import demo.ui.fx.assistant.AdvisorHabits;
import demo.ui.fx.assistant.AdvisorPortrait;
import demo.ui.fx.assistant.AdvisorPresence;
import demo.ui.fx.assistant.AdvisorScene;
import demo.ui.fx.assistant.AdvisorStack;
import demo.ui.fx.assistant.ModelSettings;
import demo.ui.fx.assistant.ModelSettingsDialog;
import demo.ui.fx.assistant.Staff;
import demo.ui.fx.assistant.TranscriptDays;
import demo.ui.fx.assistant.WrappedAround;
import demo.ui.fx.setup.access.AccessHint;
import demo.ui.fx.setup.access.Accesses;
import demo.ui.fx.setup.access.CreditAccess;
import demo.ui.fx.setup.access.ModelAccess;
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

import java.time.LocalDate;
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
    private static final String ALOUD_ON = "Neue Antworten werden vorgelesen · Klick: nicht mehr vorlesen";
    private static final String ALOUD_OFF = "Neue Antworten vorlesen";
    private static final String NO_VOICE = "Keine Sprachausgabe eingerichtet";
    /** Edge length of the advisor's picture at the beginning of a written answer: two lines of text. */
    private static final double ANSWER_PICTURE = 32;
    private static final String READ_ALOUD = "Vorlesen";
    private static final String DICTATE = "Frage sprechen statt tippen";
    private static final String MUTE = "Mikrofon stumm schalten: der Berater hört nichts und spricht weiter",
            UNMUTE = "Mikrofon wieder einschalten", MUTED = "Mikrofon stumm";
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
    private final AdvisorScene scene = new AdvisorScene();
    private final IconButton reading = new IconButton(Icons.LIST, TO_TEXT);
    /** Per advisor: text or conversation, and whether new answers are read aloud by themselves. */
    private final AdvisorHabits habits;
    /**
     * In the conversation, top right: whether the chosen advisor reads its new answers aloud by itself. Shows
     * the pause sign while it does; a click silences it at once and for the answers to come, until the next click.
     */
    private final Button autoAloud = new Button();
    /** Advisors whose answer in the making is not read aloud by itself: its beginning was not spoken. */
    private final java.util.Set<String> unspoken = new java.util.HashSet<>();
    /** The written answers in sight: their text, where the sentence being read is marked, and their loudspeaker. */
    private final Map<AdvisorMessage, Written> written = new java.util.HashMap<>();
    /** The written text that carries the mark right now, or null. */
    private WrappedAround markedText;

    private record Written(WrappedAround text, IconButton speaker) {
    }
    /** Speaks a question into the input field instead of typing it. */
    private final IconButton microphone = new IconButton(Icons.MIC, DICTATE);
    /** Counts the recordings; a result of an earlier one, e.g. a discarded one, is dropped. */
    private int dictation;
    /** The answer that is being read aloud, or null; changed on the UI thread only. */
    private Aloud aloud;
    private boolean dictating;
    /** The user said with a second click that the dictation is done; the text still arrives after the pause. */
    private boolean closing;

    /** What stood in the input field when the dictation began; what is spoken is added behind it. */
    private String spokenAfter = "";
    /** The input field's text as the dictation last wrote it; anything else there was typed by the user. */
    private String spokenShown;

    /** Throws away a dictation that is running; what is understood later is not taken over. */
    private void discardDictation() {
        if (!dictating) return;
        dictation++;
        dictating = false;
        if (previewStands()) {
            input.setText(spokenAfter);
            input.positionCaret(spokenAfter.length());
        }
        endPreview();
        showMicrophone();
    }

    /** True while the input field still shows what the dictation wrote, i.e. the user did not type meanwhile. */
    private boolean previewStands() {
        return spokenShown != null && spokenShown.equals(input.getText());
    }

    /**
     * Shows what has been understood so far behind the text that stood there, as a preview that the next one
     * replaces. Once the user types in the field, the field is theirs: nothing is overwritten any more and
     * the finished text is added at the end.
     */
    private void preview(String soFar) {
        if (!previewStands() || soFar.isBlank()) return;
        spokenShown = joined(spokenAfter, soFar);
        input.setText(spokenShown);
        input.positionCaret(spokenShown.length());
        if (!input.getStyleClass().contains("dictating")) input.getStyleClass().add("dictating");
    }

    private void endPreview() {
        spokenShown = null;
        input.getStyleClass().remove("dictating");
    }

    private static String joined(String before, String spoken) {
        String start = before == null ? "" : before.stripTrailing();
        return start.isEmpty() ? spoken : start + " " + spoken;
    }
    private final TextField input = new TextField();
    /** What the next question is about, gathered from the whole program: attachments and the window worked in last. */
    private final AdvisorComposer composer = AdvisorComposer.get();
    /** The things attached to the next question, above the input field; out of the way while there are none. */
    private final javafx.scene.layout.FlowPane attachments = new javafx.scene.layout.FlowPane(6, 4);
    /** Questions offered in the empty input field, in its middle; they go as soon as something stands there. */
    private final demo.ui.fx.assistant.TagRow tags = demo.ui.fx.assistant.TagRow.create();
    private AutoCloseable viewing;
    private final javafx.collections.ListChangeListener<AdvisorAttachment> attachedChanged = change -> showAttached();
    /** Something was attached for a certain advisor. */
    private final javafx.beans.value.ChangeListener<String> askedChanged = (observable, before, now) -> show(now);
    /** The credit at the model service, where the settings button was; the settings are in the options menu. */
    private final demo.ui.fx.assistant.CreditView credit;
    private final AccessHint noModel = AccessHint.of(ModelAccess.ID, "Ohne Sprachmodell antworten die Berater nicht.");
    private final IconButton phone = new IconButton(Icons.PHONE, CALL);
    private final Label callState = new Label();
    private final HBox topBar = new HBox(6, reading, callState);

    /** The row at the top is a bar only while it says something; the written conversation begins below it. */
    private void showTopBar() {
        boolean says = callState.isVisible();
        topBar.getStyleClass().remove("says");
        if (says) topBar.getStyleClass().add("says");
        StackPane.setMargin(scroll, new Insets(says ? topBar.getHeight() : 0, 0, 0, 0));
    }
    private final Supplier<AdvisorVoice> voice;
    /** The spoken conversation that is running, or null; changed on the UI thread only. */
    private AdvisorCall call;
    /** True while the input field shows what the user is saying on the phone. */
    private boolean callPreview;
    /** What the line about the call says, before anything about a muted microphone. */
    private String callLine = "";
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
    private WrappedAround draftText;
    private Advisor chosen;
    /** Advisor id to the first day its conversation shows, once the user brought older days in. */
    private final Map<String, LocalDate> shownFrom = new LinkedHashMap<>();
    /** The day of the last message in the text view; a message of a later day gets a day mark before it. */
    private LocalDate lastDay;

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
        this.habits = remember ? AdvisorHabits.kept(preferences()) : AdvisorHabits.passing();
        this.desk = desk;
        this.replies = replies;
        this.settings = settings;
        this.voice = voice;
        root.getStyleClass().add("advisors");

        stack = new AdvisorStack(desk.staff(), this::choose);
        stack.setId("advisor-stack");
        // The chosen advisor's picture is always in sight; a click on it brings the advisor back in person.
        stack.setOnChosenAgain(() -> setReading(false));
        credit = new demo.ui.fx.assistant.CreditView(settings, () -> Accesses.running()
                .ifPresent(accesses -> accesses.open(root.getScene() == null ? null : root.getScene().getWindow(), CreditAccess.ID)));
        credit.setId("advisor-credit");
        Accesses.running().flatMap(accesses -> accesses.find(CreditAccess.ID)).ifPresent(access -> AccessHint.follow(credit, access, () -> {
            if (access.state().works()) credit.refresh();
        }));
        phone.setId("advisor-phone");
        phone.getStyleClass().add("advisor-phone");
        phone.setOnAction(event -> toggleCall());
        callState.getStyleClass().add("advisor-call-state");
        callState.setWrapText(true);
        callState.setManaged(false);
        callState.setVisible(false);

        // The switch to the text view sits top left on the advisor's picture, without a box of its own. What a
        // call is doing appears to its right in the same row, which then becomes a bar; the switch does not move.
        reading.setId("advisor-reading");
        reading.setOnAction(event -> setReading(!scene.reading()));
        HBox.setHgrow(callState, Priority.ALWAYS);
        callState.setMaxWidth(Double.MAX_VALUE);
        topBar.setId("advisor-top");
        topBar.getStyleClass().add("advisor-top");
        topBar.setAlignment(Pos.TOP_LEFT); // a note of two lines must not move the switch
        topBar.setPickOnBounds(false);
        topBar.setMaxHeight(Region.USE_PREF_SIZE);
        callState.visibleProperty().addListener((observable, before, now) -> showTopBar());
        topBar.heightProperty().addListener((observable, before, now) -> showTopBar());

        transcript.getStyleClass().add("advisor-transcript");
        transcript.setFillWidth(true);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("advisor-scroll");
        scroll.setVisible(false);
        callState.setId("advisor-call-state");
        autoAloud.setId("advisor-auto-aloud");
        autoAloud.getStyleClass().add("advisor-auto-aloud");
        autoAloud.setFocusTraversable(false);
        autoAloud.setTooltip(new Tooltip(ALOUD_ON));
        autoAloud.setOnAction(event -> toggleAloud());
        scene.setOnSentence(letter -> {
            // In the bubble stands the last answer; one that is still being written cannot be jumped in yet.
            AdvisorMessage last = lastSaid();
            if (last != null && !drafts.containsKey(last.advisorId())) readFrom(last, letter);
        });
        StackPane.setAlignment(autoAloud, Pos.TOP_RIGHT);
        StackPane.setMargin(autoAloud, new Insets(10, 12, 0, 0));
        StackPane.setAlignment(topBar, Pos.TOP_LEFT);
        StackPane centre = new StackPane(scene, scroll, autoAloud, topBar);
        centre.setMinSize(0, 0);
        root.setCenter(centre);

        input.setPromptText("Nachricht …");
        input.setAccessibleText("Nachricht an den Berater");
        // Enter while the microphone listens ends the dictation as a second click does; the text is not sent yet.
        input.setOnAction(event -> {
            if (dictating) dictate();
            else send();
        });
        HBox.setHgrow(input, Priority.ALWAYS);
        Button send = new Button();
        send.setGraphic(Icons.of(Icons.SEND, 14));
        send.getStyleClass().add("icon-button");
        send.setFocusTraversable(false);
        send.setOnAction(event -> send());
        microphone.setId("advisor-microphone");
        // On the phone the microphone is the advisor's ear already; the button mutes it.
        microphone.setOnAction(event -> {
            if (call != null) muteCall();
            else dictate();
        });
        root.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == javafx.scene.input.KeyCode.ESCAPE && dictating) {
                discardDictation();
                event.consume();
            }
        });
        showMicrophone();
        tags.setId("advisor-tags");
        StackPane field = new StackPane(input, tags);
        field.setMinWidth(0);
        HBox.setHgrow(field, Priority.ALWAYS);
        HBox line = new HBox(4, field, microphone, send);
        line.setAlignment(Pos.CENTER_LEFT);
        attachments.setId("advisor-attachments");
        // The row takes the window's width and wraps; it never asks for more.
        attachments.setPrefWrapLength(0);
        attachments.setMinWidth(0);
        attachments.getStyleClass().add("advisor-attachments");
        VBox composerBox = new VBox(noModel.then(this::answerWaiting), attachments, line);
        composerBox.getStyleClass().add("chat-composer");
        BorderPane.setMargin(composerBox, new Insets(6, 8, 8, 8));
        root.setBottom(composerBox);
        input.textProperty().addListener((observable, before, now) -> showTags());
        composer.attached().addListener(attachedChanged);
        viewing = composer.onViewChanged(this::showTags);
        showAttached();

        listening = desk.onMessage(message -> Platform.runLater(() -> arrived(message)));
        drafting = replies.onDraft((advisorId, text) -> Platform.runLater(() -> drafted(advisorId, text)));
        choose(desk.staff().get(0));
        composer.asked().addListener(askedChanged);
        show(composer.asked().get());
    }

    private static java.util.prefs.Preferences preferences() {
        return java.util.prefs.Preferences.userNodeForPackage(AssistantTool.class);
    }

    /**
     * Switches between the conversation, the advisor in person with what it said last, and the text view, the
     * whole written conversation with the details in front of the faded advisor. Only the user switches; every
     * advisor keeps its own view, also over the next start.
     */
    public void setReading(boolean on) {
        if (chosen != null) habits.setReading(chosen.id(), on);
        showReading(on);
    }

    private void showReading(boolean on) {
        // Reading by itself belongs to the conversation; in the text view every answer has its own loudspeaker.
        if (on && aloud != null && aloud.auto) {
            unspoken.add(aloud.advisorId);
            stopAloud();
        }
        scene.setReading(on);
        scroll.setVisible(on);
        // In the text view the way back is the advisor's picture, in every answer and in the title bar.
        reading.setVisible(!on);
        reading.setManaged(!on);
        reading.getStyleClass().remove("has-details");
        if (on) toEnd();
        else showSaid();
        showAutoAloud();
    }

    /** The play and pause button as it is right now: for the chosen advisor, in the conversation only. */
    private void showAutoAloud() {
        boolean on = chosen != null && habits.aloud(chosen.id());
        boolean mute = voice.get() == null;
        // On the phone nothing is read aloud by itself, so there is nothing to play or pause.
        autoAloud.setVisible(!scene.reading() && call == null);
        autoAloud.setGraphic(Icons.of(on && !mute ? Icons.PAUSE : Icons.PLAY, 18));
        autoAloud.getStyleClass().remove("tool-off");
        if (mute) autoAloud.getStyleClass().add("tool-off");
        autoAloud.getTooltip().setText(mute ? NO_VOICE : on ? ALOUD_ON : ALOUD_OFF);
    }

    /** Whether the chosen advisor reads its new answers aloud by itself. */
    public boolean readsAloud() {
        return chosen != null && habits.aloud(chosen.id());
    }

    /**
     * Pause: the advisor is silent at once and stays so for its answers to come. Play: its next answer is read
     * aloud again; what it said before is not repeated.
     */
    private void toggleAloud() {
        if (chosen == null || voice.get() == null) return;
        boolean on = !habits.aloud(chosen.id());
        habits.setAloud(chosen.id(), on);
        if (!on && aloud != null && aloud.advisorId.equals(chosen.id())) stopAloud();
        showAutoAloud();
    }

    /** Whether an answer of this advisor that begins or arrives right now is read aloud without being asked. */
    private boolean aloudByItself(String advisorId) {
        return chosen != null && chosen.id().equals(advisorId) && habits.aloud(advisorId) && !scene.reading()
                && call == null && !dictating && voice.get() != null;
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

    /**
     * One answer being read aloud, piece by piece on a thread of its own; stopping may come before the voice
     * has started. While the answer is still being given, a tool that shows something in steps keeps pace with it.
     */
    private final class Aloud implements AdvisorTelling.Reader {
        /** The loudspeaker of the answer in the text view, or null for an answer read aloud by itself. */
        final IconButton button;
        final String advisorId;
        final boolean auto;
        /** The answer being read, once it is a message; null while it is still being written. */
        AdvisorMessage message;
        /** Where in the answer's said part the voice has got to, and the sentence that sounds right now. */
        int reached, from = -1, to = -1;
        private final AdvisorVoice mouth;
        private final String whose;
        private final java.util.concurrent.ExecutorService line = java.util.concurrent.Executors.newSingleThreadExecutor(work -> {
            Thread reader = new Thread(work, "advisor-read-aloud");
            reader.setDaemon(true);
            return reader;
        });
        private final VoiceProgress progress = new VoiceProgress();
        /** Counts how often the voice fell silent in the middle; what was handed over before is not said any more. */
        private final java.util.concurrent.atomic.AtomicInteger hushed = new java.util.concurrent.atomic.AtomicInteger();
        volatile boolean stopped;
        volatile AdvisorVoice.Speaking speaking;
        private volatile String failure;
        /** How much of the answer's said part has been handed over; on the UI thread. */
        int said;

        Aloud(IconButton button, boolean auto, String advisorId, AdvisorVoice mouth) {
            this.button = button;
            this.auto = auto;
            this.advisorId = advisorId;
            this.mouth = mouth;
            this.whose = desk.advisor(advisorId).map(Advisor::voice).orElse("");
        }

        /** The next piece; sentences are spoken as soon as they are complete. */
        void say(String piece) {
            said += piece.length();
            hand(piece);
        }

        private void hand(String piece) {
            progress.handed(piece);
            int before = hushed.get();
            line.execute(() -> {
                if (stopped || failure != null || before != hushed.get()) return;
                try {
                    AdvisorVoice.Speaking begun = speaking;
                    if (begun == null) {
                        begun = mouth.speak(whose, new AdvisorVoice.Sounding() {
                            @Override public void begins(String sentence, AdvisorVoice.Sound sound) {
                                progress.begins(sentence, sound);
                                Platform.runLater(() -> sounds(Aloud.this, sentence));
                            }

                            @Override public void ends() {
                                progress.ends();
                            }
                        });
                        speaking = begun;
                        if (stopped || before != hushed.get()) {
                            speaking = null;
                            begun.breakOff();
                            return;
                        }
                    }
                    begun.say(piece);
                } catch (RuntimeException problem) {
                    failure = problem.getMessage() == null ? "Das Vorlesen ist fehlgeschlagen." : problem.getMessage();
                    // Whoever waits for the voice goes on at the pace of reading.
                    replies.unread(advisorId, this);
                }
            });
        }

        @Override public boolean speaking() {
            return !stopped && failure == null && progress.speaking();
        }

        @Override public void hush() {
            hushed.incrementAndGet();
            AdvisorVoice.Speaking begun = speaking;
            speaking = null;
            progress.reset();
            if (begun != null) begun.breakOff();
        }

        @Override public void again(String text) {
            if (stopped) return;
            Platform.runLater(() -> {
                // The mark goes back to where the sentence stands in the answer.
                int at = AdvisorAnswer.spokenSoFar(drafts.getOrDefault(advisorId, "")).strip().lastIndexOf(text.strip());
                if (at >= 0) reached = at;
            });
            try {
                hand(text.strip() + "\n");
            } catch (java.util.concurrent.RejectedExecutionException over) {
                // Reading ended a moment ago.
            }
        }

        /** The answer is complete; when its last word is spoken, reading is over. */
        void finish() {
            line.execute(() -> {
                try {
                    AdvisorVoice.Speaking begun = speaking;
                    if (!stopped && failure == null && begun != null) begun.finish();
                } catch (RuntimeException problem) {
                    failure = problem.getMessage() == null ? "Das Vorlesen ist fehlgeschlagen." : problem.getMessage();
                }
                String note = failure;
                Platform.runLater(() -> {
                    boolean broken = stopped;
                    // Everything is said; there is nothing left to break off.
                    stopped = true;
                    if (aloud == this) stopAloud();
                    if (note != null && !broken) {
                        callState.setText(note);
                        callState.setVisible(true);
                        callState.setManaged(true);
                    }
                });
            });
            line.shutdown();
        }
    }

    /**
     * Reads an answer aloud with the advisors' voice, or stops when it is this answer that is being read. One
     * answer at a time; a call or the microphone ends it.
     */
    private void readAloud(AdvisorMessage message, String text, IconButton button) {
        boolean same = aloud != null && aloud.button == button;
        stopAloud();
        if (!same) readFrom(message, 0);
    }

    /**
     * Reads an answer aloud from the sentence that contains this place of its said part, as a double-click on
     * a sentence asks for: the voice jumps back or ahead, whatever it was reading.
     */
    private void readFrom(AdvisorMessage message, int place) {
        AdvisorVoice mouth = voice.get();
        if (mouth == null || call != null || dictating) return;
        String spoken = AdvisorAnswer.of(message.text()).spoken();
        int start = demo.ui.fx.assistant.Sentences.startOf(spoken, Math.max(0, place));
        if (start >= spoken.length()) return;
        stopAloud();
        Written shown = written.get(message);
        IconButton button = shown == null ? null : shown.speaker();
        Aloud mine = new Aloud(button, false, message.advisorId(), mouth);
        mine.message = message;
        mine.reached = start;
        aloud = mine;
        if (button != null) {
            button.setIcon(Icons.STOP);
            button.setTooltipText("Vorlesen beenden");
        }
        String rest = spoken.substring(start);
        if (chosen != null && chosen.id().equals(message.advisorId())) scene.mood(AdvisorPresence.Mood.SPEAKING);
        mine.say(rest);
        mine.finish();
    }

    /** The voice says that this sentence starts to sound: it is marked wherever the answer is in sight. */
    private void sounds(Aloud speaking, String sentence) {
        if (speaking != aloud) return;
        String said = speaking.message != null ? AdvisorAnswer.of(speaking.message.text()).spoken()
                : AdvisorAnswer.spokenSoFar(drafts.getOrDefault(speaking.advisorId, "")).strip();
        int[] found = demo.ui.fx.assistant.Sentences.find(said, sentence, speaking.reached);
        if (found == null) return;
        speaking.from = found[0];
        speaking.to = found[1];
        speaking.reached = found[1];
        showMark();
    }

    /** Puts the mark of the sentence being read where it belongs right now, and takes it away elsewhere. */
    private void showMark() {
        if (markedText != null) markedText.mark(-1, -1);
        markedText = null;
        Aloud speaking = aloud;
        boolean inFront = speaking != null && speaking.from >= 0 && chosen != null
                && chosen.id().equals(speaking.advisorId);
        // The bubble holds the answer being written or else the last one; an older answer is marked in the text only.
        boolean inBubble = inFront && (speaking.message == null || (speaking.message.equals(lastSaid())
                && !drafts.containsKey(speaking.advisorId)));
        scene.mark(inBubble ? speaking.from : -1, inBubble ? speaking.to : -1);
        if (!inFront) return;
        if (speaking.message == null) markedText = draftRow == null ? null : draftText;
        else if (written.containsKey(speaking.message)) markedText = written.get(speaking.message).text();
        if (markedText != null) markedText.mark(speaking.from, speaking.to);
    }

    /** The chosen advisor's last answer, if nothing was asked after it; null otherwise. */
    private AdvisorMessage lastSaid() {
        if (chosen == null) return null;
        List<AdvisorMessage> conversation = desk.conversation(chosen.id());
        AdvisorMessage last = conversation.isEmpty() ? null : conversation.get(conversation.size() - 1);
        return last != null && last.speaker() == AdvisorMessage.Speaker.ADVISOR ? last : null;
    }

    /** Begins to read aloud, without being asked, the answer this advisor is writing or has just given. */
    private Aloud beginAloud(String advisorId) {
        stopAloud();
        Aloud mine = new Aloud(null, true, advisorId, voice.get());
        aloud = mine;
        replies.readBy(advisorId, mine);
        scene.mood(AdvisorPresence.Mood.SPEAKING);
        return mine;
    }

    /** Ends what is being read aloud, if anything. */
    private void stopAloud() {
        Aloud running = aloud;
        if (running == null) return;
        aloud = null;
        replies.unread(running.advisorId, running);
        boolean finished = running.stopped;
        running.stopped = true;
        AdvisorVoice.Speaking speaking = running.speaking;
        if (speaking != null && !finished) speaking.breakOff();
        running.line.shutdown();
        showMark();
        if (running.button != null) {
            running.button.setIcon(Icons.SPEAKER);
            running.button.setTooltipText(READ_ALOUD);
        }
        if (call == null && chosen != null && !drafts.containsKey(chosen.id())) scene.mood(AdvisorPresence.Mood.REST);
    }

    /**
     * Opens the microphone once: what is understood is put into the input field, where it can be changed, and
     * is not sent. While the user speaks, the field already shows what has been understood so far, in a lighter
     * type; the text recognised from the whole recording replaces it at the end. A second click while it listens ends the recording and what was spoken is taken over; with a
     * speech service that cannot end it early the text arrives when the user pauses. Escape in the
     * input field discards the recording.
     */
    private void dictate() {
        if (dictating) {
            if (closing) return;
            closing = true;
            showMicrophone();
            AdvisorVoice listening = voice.get();
            if (listening != null) {
                Thread stop = new Thread(() -> {
                    try {
                        listening.stopListening();
                    } catch (RuntimeException ignored) {
                        // the ear then closes itself with the user's pause
                    }
                }, "advisor-dictation-stop");
                stop.setDaemon(true);
                stop.start();
            }
            return;
        }
        AdvisorVoice ears = voice.get();
        if (ears == null || call != null) return;
        // The microphone would hear the advisor; an answer in the making stays unread as well.
        if (aloud != null && aloud.auto) unspoken.add(aloud.advisorId);
        stopAloud();
        int mine = ++dictation;
        dictating = true;
        closing = false;
        spokenAfter = input.getText() == null ? "" : input.getText();
        spokenShown = spokenAfter;
        showMicrophone();
        Thread ear = new Thread(() -> {
            String heard = "";
            String failure = null;
            try {
                heard = ears.listen(soFar -> {
                    String words = soFar == null ? "" : soFar.strip();
                    Platform.runLater(() -> {
                        if (mine == dictation && dictating) preview(words);
                    });
                });
            } catch (RuntimeException problem) {
                failure = problem.getMessage() == null ? "Die Spracheingabe ist fehlgeschlagen." : problem.getMessage();
            }
            String text = heard == null ? "" : heard.strip();
            String note = failure;
            Platform.runLater(() -> {
                if (mine != dictation) return;
                dictating = false;
                showMicrophone();
                // The finished text replaces the preview; where nothing was understood in the end, the preview goes.
                String before = previewStands() ? spokenAfter : input.getText();
                boolean previewed = previewStands() && !spokenShown.equals(spokenAfter);
                endPreview();
                if (note != null) {
                    callState.setText(note);
                    callState.setVisible(true);
                    callState.setManaged(true);
                }
                if (!text.isEmpty() || previewed) {
                    input.setText(text.isEmpty() ? before : joined(before, text));
                    input.requestFocus();
                    input.positionCaret(input.getText().length());
                }
            });
        }, "advisor-dictation");
        ear.setDaemon(true);
        ear.start();
    }

    /** The microphone as it is right now: listening, usable, or greyed out with the reason in its tooltip. */
    private void showMicrophone() {
        showTags();
        microphone.getStyleClass().removeAll("calling", "tool-off", "muted");
        boolean muted = call != null && call.muted();
        microphone.setIcon(muted ? Icons.MIC_OFF : Icons.MIC);
        if (call != null) {
            if (muted) microphone.getStyleClass().add("muted");
            microphone.setTooltipText(muted ? UNMUTE : MUTE);
        } else if (dictating) {
            microphone.getStyleClass().add("calling");
            microphone.setTooltipText(closing ? "Wird übernommen … Esc verwirft"
                    : "Hört zu … Klick beendet und übernimmt, Esc verwirft");
        } else if (voice.get() == null) {
            microphone.getStyleClass().add("tool-off");
            microphone.setTooltipText("Keine Spracherkennung eingerichtet");
        } else {
            microphone.setTooltipText(DICTATE);
        }
    }

    /** On the phone: the user says something aside, and the advisor hears none of it and keeps speaking. */
    private void muteCall() {
        if (call == null) return;
        call.mute(!call.muted());
        if (call.muted()) showSpoken("");
        showMicrophone();
        showCallState();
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
        // An advisor that is not in front does not go on talking by itself.
        if (aloud != null && aloud.auto && !aloud.advisorId.equals(advisor.id())) {
            unspoken.add(aloud.advisorId);
            stopAloud();
        }
        chosen = advisor;
        stack.choose(advisor.id());
        title.set(advisor.title());
        showTags();
        scene.show(advisor);
        scene.mood(callMood(advisor));
        fill();
        showReading(habits.reading(advisor.id()));
        showMark();
        toEnd();
    }

    /**
     * Writes the chosen advisor's conversation into the text view, day by day. The conversation never ends, so
     * only its running part is shown, the last day something was written; the mark at the top brings in one
     * older day per click, and the mark of such a day folds it away again.
     */
    private void fill() {
        transcript.getChildren().clear();
        written.clear();
        markedText = null;
        draftRow = null;
        lastDay = null;
        List<AdvisorMessage> all = desk.conversation(chosen.id());
        if (!all.isEmpty()) {
            ZoneId zone = ZoneId.systemDefault();
            LocalDate today = LocalDate.now(zone);
            List<LocalDate> days = List.copyOf(AdvisorContext.days(all, zone).keySet());
            LocalDate running = AdvisorContext.day(all.get(AdvisorContext.start(all, zone)), zone);
            LocalDate opened = shownFrom.get(chosen.id());
            LocalDate first = opened == null || opened.isAfter(running) ? running : opened;
            int hidden = (int) days.stream().filter(day -> day.isBefore(first)).count();
            if (hidden > 0) {
                LocalDate before = days.get(hidden - 1);
                transcript.getChildren().add(TranscriptDays.markOlder(before, today, () -> showFrom(before, true)));
            }
            for (AdvisorMessage message : all) {
                LocalDate day = AdvisorContext.day(message, zone);
                if (day.isBefore(first)) continue;
                if (!day.equals(lastDay)) {
                    // Folding a day away shows the conversation from the next day on.
                    LocalDate next = days.indexOf(day) + 1 < days.size() ? days.get(days.indexOf(day) + 1) : day;
                    transcript.getChildren().add(day.isBefore(running)
                            ? TranscriptDays.markOpened(day, today, () -> showFrom(next, false))
                            : TranscriptDays.mark(day, today));
                    lastDay = day;
                }
                transcript.getChildren().add(bubble(message));
            }
        }
        showDraft();
        showMark();
    }

    /** Shows the chosen advisor's conversation from this day on; after opening a day its beginning is in view. */
    private void showFrom(LocalDate day, boolean opened) {
        // Folded back to the running part, the view follows the conversation again as if nothing had been opened.
        List<AdvisorMessage> all = desk.conversation(chosen.id());
        ZoneId zone = ZoneId.systemDefault();
        if (opened || day.isBefore(AdvisorContext.day(all.get(AdvisorContext.start(all, zone)), zone))) {
            shownFrom.put(chosen.id(), day);
        } else {
            shownFrom.remove(chosen.id());
        }
        fill();
        if (opened) Platform.runLater(() -> scroll.setVvalue(0));
    }

    /** What a moving figure of this advisor should be doing right now. */
    private AdvisorPresence.Mood callMood(Advisor advisor) {
        if (call != null && callAdvisor == advisor) return callMood;
        return drafts.containsKey(advisor.id()) ? AdvisorPresence.Mood.THINKING : AdvisorPresence.Mood.REST;
    }

    /**
     * Shows what is attached to the next question: a tag each, with what it stands for in its tooltip and a
     * cross that takes it away again. Something new attached brings the cursor into the field, so the question
     * can be typed or spoken right away.
     */
    private void showAttached() {
        attachments.getChildren().clear();
        for (AdvisorAttachment attachment : composer.attached()) {
            attachments.getChildren().add(attachmentTag(attachment, () -> composer.attached().remove(attachment)));
        }
        boolean any = !composer.attached().isEmpty();
        attachments.setVisible(any);
        attachments.setManaged(any);
        if (any && input.getScene() != null) input.requestFocus();
        showTags();
    }

    /** An attachment as a tag: its name, in its tooltip what the advisor gets; with a cross where it can be removed. */
    private static Node attachmentTag(AdvisorAttachment attachment, Runnable remove) {
        Label name = new Label(attachment.title());
        name.setGraphic(Icons.of(Icons.LINK, 11));
        // A long name is cut with an ellipsis; the tooltip has it in full.
        name.setMinWidth(0);
        name.setMaxWidth(190);
        HBox tag = new HBox(4, name);
        tag.setAlignment(Pos.CENTER_LEFT);
        tag.getStyleClass().add("advisor-attachment");
        Tooltip tip = new Tooltip(attachment.kind() + (attachment.details().isEmpty() ? "" : "\n" + attachment.details()));
        tip.setWrapText(true);
        tip.setMaxWidth(460);
        Tooltip.install(tag, tip);
        if (remove != null) {
            Button cross = new Button();
            cross.setGraphic(Icons.of(Icons.CLOSE, 9));
            cross.getStyleClass().add("advisor-attachment-remove");
            cross.setFocusTraversable(false);
            cross.setTooltip(new Tooltip("Anhang entfernen"));
            cross.setOnAction(event -> remove.run());
            tag.getChildren().add(cross);
        }
        return tag;
    }

    /**
     * Offers questions in the empty input field. What is attached decides first; without an attachment it is
     * the window the user worked in last before coming here, which a click into this window never changes.
     * The tags go as soon as the user types or dictates and come back when the field is empty again.
     */
    private void showTags() {
        tags.getChildren().clear();
        boolean empty = input.getText() == null || input.getText().isEmpty();
        if (empty && !dictating && chosen != null) {
            List<Suggestions.Suggestion> offered = Suggestions.about(composer.attached());
            AdvisorComposer.View view = null;
            if (composer.attached().isEmpty()) {
                view = composer.lastView().orElse(null);
                offered = view == null ? List.of() : Suggestions.about(view.kind());
            }
            AdvisorComposer.View about = view;
            for (Suggestions.Suggestion suggestion : offered) {
                Button tag = new Button(suggestion.label());
                tag.getStyleClass().add("advisor-tag");
                tag.setFocusTraversable(false);
                tag.setTooltip(new Tooltip(suggestion.question()
                        + (about == null ? "" : "\n" + about.attachment().title())));
                // The window meant goes along, so the advisor knows what "this chart" is.
                tag.setOnAction(event -> ask(suggestion.question(), about == null ? List.of() : List.of(about.attachment())));
                tags.getChildren().add(tag);
            }
        }
        boolean any = !tags.getChildren().isEmpty();
        tags.setVisible(any);
        // The prompt would stand under the tags.
        input.setPromptText(any || chosen == null ? "" : "Frage an den " + chosen.title() + " …");
    }

    /** The questions offered right now, as the tags name them; for tests. */
    public List<String> offered() {
        return tags.getChildren().stream().map(tag -> ((Button) tag).getText()).toList();
    }

    private void send() {
        // Spoken on the phone, it goes to the advisor by itself; only what was typed is sent from here.
        if (callPreview && previewStands()) return;
        String text = input.getText();
        if (text == null || text.isBlank()) {
            // An attachment alone is a question too: what is this?
            if (composer.attached().isEmpty()) return;
            text = "";
        }
        ask(text, List.of());
    }

    /** Sends a question to the chosen advisor, with what is attached and what the question itself brings along. */
    private void ask(String question, List<AdvisorAttachment> along) {
        if (chosen == null) return;
        List<AdvisorAttachment> all = new java.util.ArrayList<>(composer.take());
        all.addAll(along);
        String text = AdvisorAttachment.compose(question, all);
        if (text.isBlank()) return;
        input.clear();
        boolean first = desk.conversation(chosen.id()).stream()
                .noneMatch(message -> message.speaker() == AdvisorMessage.Speaker.USER);
        Advisor asked = chosen;
        desk.ask(asked.id(), text);
        ModelSettings current = settings.get();
        if (current == null || !current.get().complete()) {
            // Nobody answers for this advisor yet. The line above the input says so and leads to where a model is set
            // up; without that line the advisor says it once, rather than leave the question hanging.
            if (first && !noModel.isVisible()) {
                desk.say(asked.id(), "Ich habe noch kein Sprachmodell und kann dir nicht antworten. Deine Frage bleibt hier stehen.");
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
                    credit.refresh(); // the answer has cost something
                    if (questions(advisor.id()) > seen) answer(advisor);
                });
            }
        }, "advisor-" + advisor.id());
        worker.setDaemon(true);
        worker.start();
    }

    /** There is a model now: a question that waited for it gets its answer. */
    private void answerWaiting() {
        credit.refresh();
        if (chosen == null) return;
        List<AdvisorMessage> said = desk.conversation(chosen.id());
        if (!said.isEmpty() && said.getLast().speaker() == AdvisorMessage.Speaker.USER) answer(chosen);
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
        // Usually the microphone stays open and the advisor can be interrupted; taking turns after a tone is a
        // setting beside the voices.
        boolean turns = ears instanceof demo.ui.fx.assistant.ChosenVoice chosenVoice && chosenVoice.settings() != null
                && chosenVoice.settings().takingTurns();
        started[0] = new AdvisorCall(advisor.id(), desk, replies, ears,
                (state, note) -> Platform.runLater(() -> callChanged(started[0], advisor, state, note)),
                turns ? AdvisorCall.Manner.TURNS : AdvisorCall.Manner.OPEN);
        started[0].onHeard(text -> Platform.runLater(() -> callHeard(started[0], advisor, text)));
        // The figure's mouth moves with the sound of the voice: told on the voice's thread, without a detour
        // over the UI thread, which would let the mouth lag whenever the window is busy.
        started[0].onSound(new AdvisorVoice.Sounding() {
            @Override public void begins(String sentence, AdvisorVoice.Sound sound) {
                scene.sounds(sentence, sound);
            }

            @Override public void ends() {
                scene.silent();
            }
        });
        call = started[0];
        // On the phone the advisor stands there as a moving figure; the portrait is back when the call ends.
        scene.onCall(advisor.id());
        phone.getStyleClass().add("calling");
        phone.setTooltipText(HANG_UP);
        if (aloud != null && aloud.auto) unspoken.add(aloud.advisorId);
        stopAloud();
        dictation++; // a recording that is running belongs to the call now
        dictating = false;
        showMicrophone();
        showAutoAloud();
        Thread line = new Thread(started[0]::run, "advisor-call-" + advisor.id());
        line.setDaemon(true);
        line.start();
    }

    /** What the user is saying on the phone, while they say it; an empty text when their turn is over. */
    private void callHeard(AdvisorCall hearing, Advisor advisor, String text) {
        if (hearing != call) return;
        showSpoken(hearing.muted() ? "" : text);
    }

    /**
     * What the user is saying on the phone stands where they would type it, as a preview behind what they have
     * typed already, and is gone again when the turn is over: the turn is sent by the call, not from the field.
     * Once the user types meanwhile, the field is theirs and nothing more is shown in it for this turn.
     */
    private void showSpoken(String text) {
        if (text == null || text.isBlank()) {
            if (callPreview && previewStands()) {
                input.setText(spokenAfter);
                input.positionCaret(spokenAfter.length());
            }
            if (callPreview) endPreview();
            callPreview = false;
            return;
        }
        if (!callPreview) {
            callPreview = true;
            spokenAfter = input.getText() == null ? "" : input.getText();
            spokenShown = spokenAfter;
        }
        preview(text.strip());
    }

    private void callChanged(AdvisorCall changed, Advisor advisor, AdvisorCall.State state, String note) {
        if (changed != call) return;
        // Who is on the line and what it is doing, only while the call runs; how it ended (also why it could not
        // start) stays until the next call.
        String text = switch (state) {
            // With a note: something about the way the call is held, e.g. that it has to take turns.
            case LISTENING -> advisor.title() + " hört zu …" + (note == null || note.isBlank() ? "" : " " + note);
            case THINKING -> advisor.title() + " denkt nach …";
            case SPEAKING -> advisor.title() + " spricht …" + (note == null || note.isBlank() ? "" : " " + note);
            case ENDED -> note == null ? "" : note;
        };
        // Hung up in the middle of an answer: what still arrives of it is written down, but not read aloud.
        if (state == AdvisorCall.State.ENDED && (callMood == AdvisorPresence.Mood.THINKING
                || callMood == AdvisorPresence.Mood.SPEAKING)) {
            unspoken.add(advisor.id());
        }
        callAdvisor = state == AdvisorCall.State.ENDED ? null : advisor;
        callMood = switch (state) {
            case LISTENING -> AdvisorPresence.Mood.LISTENING;
            case THINKING -> AdvisorPresence.Mood.THINKING;
            case SPEAKING -> AdvisorPresence.Mood.SPEAKING;
            case ENDED -> AdvisorPresence.Mood.REST;
        };
        if (chosen == advisor) scene.mood(callMood);
        // What the user said is with the advisor now, or the call is over: the preview of it has done its work.
        if (state != AdvisorCall.State.LISTENING) showSpoken("");
        if (state == AdvisorCall.State.ENDED) {
            call = null;
            scene.onCall(null);
            phone.getStyleClass().remove("calling");
            phone.setTooltipText(CALL);
            showMicrophone();
        }
        callLine = text;
        showCallState();
        showAutoAloud();
    }

    /** The line about the call; while muted it says so instead of what the advisor would be listening to. */
    private void showCallState() {
        boolean muted = call != null && call.muted() && callAdvisor != null;
        String text = !muted ? callLine
                : callMood == AdvisorPresence.Mood.LISTENING ? callAdvisor.title() + " wartet. " + MUTED + "."
                : callLine + " " + MUTED + ".";
        callState.setText(text);
        callState.setVisible(!text.isEmpty());
        callState.setManaged(!text.isEmpty());
    }

    /** The answer so far of an advisor that is writing; an empty text ends the draft. */
    private void drafted(String advisorId, String text) {
        String before = drafts.get(advisorId);
        if (text == null || text.isEmpty()) drafts.remove(advisorId);
        else drafts.put(advisorId, text);
        speakDraft(advisorId, before, text);
        if (chosen != null && chosen.id().equals(advisorId)) {
            // Outside a call the advisor is seen speaking while its answer appears. A figure's mouth does not
            // follow the text: it moves with the sound of the voice, see startCall.
            String said = text == null ? "" : AdvisorAnswer.spokenSoFar(text);
            String saidBefore = before == null || before.equals("…") ? "" : AdvisorAnswer.spokenSoFar(before);
            if (!said.equals("…") && said.length() > saidBefore.length() && said.startsWith(saidBefore)) {
                if (call == null) scene.mood(AdvisorPresence.Mood.SPEAKING);
            }
            if (drafts.get(advisorId) == null && call == null) {
                if (aloud == null) scene.mood(AdvisorPresence.Mood.REST);
            }
            else if ("…".equals(text) && call == null) scene.mood(AdvisorPresence.Mood.THINKING);
            showSaid();
            showDraft();
            showMark();
            toEnd();
        }
    }

    /**
     * Hands what is new of an answer's said part to the voice while the answer is still being written. Only an
     * answer whose beginning was spoken goes on; one that began while reading aloud was off, in the text view or
     * behind another advisor stays unread, and the next one is read again.
     */
    private void speakDraft(String advisorId, String before, String text) {
        if (text == null || text.isEmpty() || text.equals("…")) return;
        String said = AdvisorAnswer.spokenSoFar(text);
        String saidBefore = before == null || before.equals("…") ? "" : AdvisorAnswer.spokenSoFar(before);
        if (said.isBlank()) return;
        Aloud running = aloud;
        if (running != null && running.auto && running.advisorId.equals(advisorId)) {
            if (said.length() > running.said) running.say(said.substring(running.said));
        } else if (saidBefore.isBlank() && !unspoken.contains(advisorId) && aloudByItself(advisorId)) {
            beginAloud(advisorId).say(said);
        } else {
            unspoken.add(advisorId);
        }
    }

    /** A finished answer: ends what was read while it was written, or reads it now if it came in one piece. */
    private void speakAnswer(AdvisorMessage message) {
        String advisorId = message.advisorId();
        boolean skip = unspoken.remove(advisorId);
        Aloud running = aloud;
        if (running != null && running.auto && running.advisorId.equals(advisorId)) {
            if (running.said == 0) running.say(AdvisorAnswer.of(message.text()).spoken());
            running.message = message;
            running.finish();
        } else if (!skip && aloudByItself(advisorId)) {
            String spoken = AdvisorAnswer.of(message.text()).spoken();
            if (spoken.isBlank()) return;
            Aloud mine = beginAloud(advisorId);
            mine.message = message;
            mine.say(spoken);
            mine.finish();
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
            draftText = new WrappedAround(AdvisorPortrait.of(chosen, ANSWER_PICTURE), ANSWER_PICTURE);
            VBox answer = new VBox(draftText);
            answer.getStyleClass().addAll("advisor-answer", "draft");
            draftRow = answer;
        }
        // While it is written the answer shows what is said; the details appear with the finished message.
        String said = AdvisorAnswer.spokenSoFar(text).strip();
        draftText.setText(said.isEmpty() ? "…" : said);
        // The draft stays last, also when a message arrived meanwhile.
        transcript.getChildren().remove(draftRow);
        transcript.getChildren().add(draftRow);
    }

    private void arrived(AdvisorMessage message) {
        if (message.speaker() == AdvisorMessage.Speaker.ADVISOR) speakAnswer(message);
        if (chosen != null && chosen.id().equals(message.advisorId())) {
            LocalDate day = AdvisorContext.day(message, ZoneId.systemDefault());
            if (!day.equals(lastDay)) {
                transcript.getChildren().add(TranscriptDays.mark(day, LocalDate.now(ZoneId.systemDefault())));
                lastDay = day;
            }
            transcript.getChildren().add(bubble(message));
            showDraft();
            showSaid();
            showMark();
            toEnd();
        } else if (message.speaker() == AdvisorMessage.Speaker.ADVISOR) {
            // The advisor said something while another one was in front.
            stack.setUnread(message.advisorId(), true);
        }
    }

    /**
     * A line of the written conversation. The user's own words stand in a bubble, indented from the left. An
     * answer uses the whole width without a frame, so the advisor stays visible behind it; its picture stands
     * in the answer's first lines, which flow around it.
     */
    private Node bubble(AdvisorMessage message) {
        boolean user = message.speaker() == AdvisorMessage.Speaker.USER;
        Label time = new Label(TIME.format(message.time().atZone(ZoneId.systemDefault())));
        time.getStyleClass().add("advisor-time");
        VBox box;
        Node row;
        if (user) {
            AdvisorAttachment.Message said = AdvisorAttachment.parse(message.text());
            box = new VBox(2);
            if (!said.text().isEmpty()) {
                Label text = new Label(said.text());
                text.setWrapText(true);
                box.getChildren().add(text);
            }
            if (!said.attachments().isEmpty()) {
                javafx.scene.layout.FlowPane attached = new javafx.scene.layout.FlowPane(6, 4);
                attached.getStyleClass().add("advisor-attachments");
                for (AdvisorAttachment attachment : said.attachments()) attached.getChildren().add(attachmentTag(attachment, null));
                box.getChildren().add(attached);
            }
            box.getChildren().add(time);
            box.getStyleClass().addAll("chat-bubble", "user");
            box.setMaxWidth(Region.USE_PREF_SIZE);
            Region gap = new Region();
            gap.setMinWidth(48);
            HBox.setHgrow(gap, Priority.ALWAYS);
            HBox line = new HBox(gap, box);
            HBox.setHgrow(box, Priority.SOMETIMES);
            row = line;
        } else {
            AdvisorAnswer answer = AdvisorAnswer.of(message.text());
            Node picture = portrait(message);
            picture.setCursor(javafx.scene.Cursor.HAND);
            picture.getStyleClass().add("advisor-answer-picture");
            Tooltip.install(picture, new Tooltip(TO_TALK));
            picture.setOnMouseClicked(event -> setReading(false));
            WrappedAround said = new WrappedAround(picture, ANSWER_PICTURE);
            said.setText(answer.spoken());
            box = new VBox(4, said);
            if (answer.hasDetails()) {
                Region line = new Region();
                line.getStyleClass().add("advisor-details-line");
                box.getChildren().addAll(line, AdvisorDetails.of(answer.details()));
            }
            // Beside the time, at the right: reads this answer aloud, the part that is meant to be heard.
            IconButton speaker = new IconButton(Icons.SPEAKER, READ_ALOUD);
            speaker.getStyleClass().add("advisor-read-aloud");
            if (voice.get() == null) {
                speaker.getStyleClass().add("tool-off");
                speaker.setTooltipText(NO_VOICE);
            }
            speaker.setOnAction(event -> readAloud(message, answer.spoken(), speaker));
            written.put(message, new Written(said, speaker));
            // A double-click on a sentence reads on from there, also back or ahead while the voice is reading.
            said.setOnMouseClicked(event -> {
                if (event.getClickCount() != 2) return;
                int letter = said.charAt(event.getSceneX(), event.getSceneY());
                if (letter >= 0) readFrom(message, letter);
            });
            Region between = new Region();
            HBox.setHgrow(between, Priority.ALWAYS);
            HBox foot = new HBox(time, between, speaker);
            foot.setAlignment(Pos.CENTER_LEFT);
            box.getChildren().add(foot);
            box.getStyleClass().add("advisor-answer");
            row = box;
        }
        MenuItem copy = new MenuItem("Kopieren");
        copy.setOnAction(event -> {
            javafx.scene.input.ClipboardContent content = new javafx.scene.input.ClipboardContent();
            content.putString(message.text());
            javafx.scene.input.Clipboard.getSystemClipboard().setContent(content);
        });
        javafx.scene.control.ContextMenu menu = new javafx.scene.control.ContextMenu(copy);
        box.setOnContextMenuRequested(event -> menu.show(box, event.getScreenX(), event.getScreenY()));
        return row;
    }

    private Node portrait(AdvisorMessage message) {
        return desk.advisor(message.advisorId()).map(advisor -> AdvisorPortrait.of(advisor, ANSWER_PICTURE)).orElseGet(Region::new);
    }

    private void toEnd() {
        stack.setUnread(chosen.id(), false);
        // The new bubble has no height before the next layout pass; scroll after it.
        Platform.runLater(() -> scroll.setVvalue(1));
    }

    private void chooseModel() {
        ModelSettings current = settings.get();
        if (current == null) return;
        javafx.stage.Window owner = root.getScene() == null ? null : root.getScene().getWindow();
        ModelSettingsDialog.show(current, owner, voice.get() instanceof demo.ui.fx.assistant.ChosenVoice chosenVoice
                ? () -> demo.ui.fx.assistant.VoiceSettingsDialog.show(chosenVoice, owner) : null)
                // Another service or another account may have been chosen.
                .setOnHidden(event -> credit.refresh());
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

    /** The credit at the model service, for the right of the title bar; not there unless the service tells one. */
    public List<Node> headerControls() {
        return List.of(credit);
    }

    /**
     * The receiver, the settings (language models and voices) and the switch of the view, each with the sign it
     * has elsewhere in the window; the credit too while it is shown, because it gives way in a narrow window.
     */
    public List<MenuItem> options() {
        MenuItem talk = new MenuItem(call == null ? CALL : HANG_UP, Icons.of(Icons.PHONE, 14));
        talk.setId("advisor-option-call");
        talk.setOnAction(event -> toggleCall());
        MenuItem model = new MenuItem("Einstellungen …", Icons.of(Icons.SLIDERS, 14));
        model.setId("advisor-option-settings");
        model.setOnAction(event -> chooseModel());
        MenuItem view = new MenuItem(scene.reading() ? TO_TALK : "Textansicht", Icons.of(Icons.LIST, 14));
        view.setId("advisor-option-view");
        view.setOnAction(event -> setReading(!scene.reading()));
        if (!credit.offered()) return List.of(talk, model, view);
        MenuItem top = new MenuItem("Guthaben: " + credit.shown(), Icons.of(Icons.WALLET, 14));
        top.setId("advisor-option-credit");
        top.setOnAction(event -> credit.activate());
        return List.of(talk, model, view, top);
    }

    @Override public void close() {
        try {
            if (call != null) call.hangUp();
            stopAloud();
            listening.close();
            drafting.close();
            viewing.close();
            composer.attached().removeListener(attachedChanged);
            composer.asked().removeListener(askedChanged);
            scene.dispose();
        } catch (Exception ignored) {
            // Removing a listener cannot fail.
        }
    }
}
