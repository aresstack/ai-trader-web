package demo.ui.fx.tool;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.advisors.AdvisorCall;
import com.aresstack.aitrader.application.advisors.AdvisorVoice;
import com.aresstack.aitrader.application.advisors.AdvisorDesk;
import com.aresstack.aitrader.application.advisors.AdvisorMessage;
import com.aresstack.aitrader.application.advisors.AdvisorReplies;
import com.aresstack.aitrader.application.advisors.AdvisorAnswer;
import com.aresstack.aitrader.application.advisors.AdvisorContext;
import demo.ui.fx.assistant.AdvisorDetails;
import demo.ui.fx.assistant.AdvisorPortrait;
import demo.ui.fx.assistant.AdvisorPresence;
import demo.ui.fx.assistant.AdvisorScene;
import demo.ui.fx.assistant.AdvisorStack;
import demo.ui.fx.assistant.ModelSettings;
import demo.ui.fx.assistant.ModelSettingsDialog;
import demo.ui.fx.assistant.Staff;
import demo.ui.fx.assistant.TranscriptDays;
import demo.ui.fx.assistant.WrappedAround;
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
    private static final String READING_KEY = "assistant.reading";
    /** Edge length of the advisor's picture at the beginning of a written answer: two lines of text. */
    private static final double ANSWER_PICTURE = 32;
    private static final String READ_ALOUD = "Vorlesen";
    private static final String DICTATE = "Frage sprechen statt tippen";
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
    private final IconButton gear = new IconButton(Icons.SLIDERS, "Sprachmodell und Stimmen der Berater wählen");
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
        this.remember = remember;
        this.desk = desk;
        this.replies = replies;
        this.settings = settings;
        this.voice = voice;
        root.getStyleClass().add("advisors");

        stack = new AdvisorStack(desk.staff(), this::choose);
        stack.setId("advisor-stack");
        // The chosen advisor's picture is always in sight; a click on it brings the advisor back in person.
        stack.setOnChosenAgain(() -> setReading(false));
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
        microphone.setOnAction(event -> dictate());
        root.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == javafx.scene.input.KeyCode.ESCAPE && dictating) {
                discardDictation();
                event.consume();
            }
        });
        showMicrophone();
        HBox composer = new HBox(reading, input, microphone, send);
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
        // In the text view the way back is the advisor's picture, in every answer and in the title bar.
        reading.setVisible(!on);
        reading.setManaged(!on);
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

    /** One answer being read aloud; stopping may come before the voice has started. */
    private static final class Aloud {
        final IconButton button;
        volatile boolean stopped;
        volatile AdvisorVoice.Speaking speaking;

        Aloud(IconButton button) {
            this.button = button;
        }
    }

    /**
     * Reads an answer aloud with the advisors' voice, or stops when it is this answer that is being read. One
     * answer at a time; a call or the microphone ends it.
     */
    private void readAloud(AdvisorMessage message, String text, IconButton button) {
        boolean same = aloud != null && aloud.button == button;
        stopAloud();
        AdvisorVoice mouth = voice.get();
        if (same || mouth == null || call != null) return;
        Aloud mine = new Aloud(button);
        aloud = mine;
        button.setIcon(Icons.STOP);
        button.setTooltipText("Vorlesen beenden");
        boolean inFront = chosen != null && chosen.id().equals(message.advisorId());
        if (inFront) {
            scene.mood(AdvisorPresence.Mood.SPEAKING);
            scene.speaks(text);
        }
        String whose = desk.advisor(message.advisorId()).map(Advisor::voice).orElse("");
        Thread reader = new Thread(() -> {
            String failure = null;
            try {
                AdvisorVoice.Speaking speaking = mouth.speak(whose);
                mine.speaking = speaking;
                if (mine.stopped) {
                    speaking.breakOff();
                } else {
                    speaking.say(text);
                    speaking.finish();
                }
            } catch (RuntimeException problem) {
                failure = problem.getMessage() == null ? "Das Vorlesen ist fehlgeschlagen." : problem.getMessage();
            }
            String note = failure;
            Platform.runLater(() -> {
                if (aloud == mine) stopAloud();
                if (note != null && !mine.stopped) {
                    callState.setText(note);
                    callState.setVisible(true);
                    callState.setManaged(true);
                }
            });
        }, "advisor-read-aloud");
        reader.setDaemon(true);
        reader.start();
    }

    /** Ends what is being read aloud, if anything. */
    private void stopAloud() {
        Aloud running = aloud;
        if (running == null) return;
        aloud = null;
        boolean finished = running.stopped;
        running.stopped = true;
        AdvisorVoice.Speaking speaking = running.speaking;
        if (speaking != null && !finished) speaking.breakOff();
        running.button.setIcon(Icons.SPEAKER);
        running.button.setTooltipText(READ_ALOUD);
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
        microphone.getStyleClass().removeAll("calling", "tool-off");
        if (dictating) {
            microphone.getStyleClass().add("calling");
            microphone.setTooltipText(closing ? "Wird übernommen … Esc verwirft"
                    : "Hört zu … Klick beendet und übernimmt, Esc verwirft");
        } else if (voice.get() == null) {
            microphone.getStyleClass().add("tool-off");
            microphone.setTooltipText("Keine Spracherkennung eingerichtet");
        } else if (call != null) {
            microphone.getStyleClass().add("tool-off");
            microphone.setTooltipText("Während des Anrufs hört der Berater schon zu");
        } else {
            microphone.setTooltipText(DICTATE);
        }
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
        fill();
        showSaid();
        toEnd();
    }

    /**
     * Writes the chosen advisor's conversation into the text view, day by day. The conversation never ends, so
     * only its running part is shown, the last day something was written; the mark at the top brings in one
     * older day per click, and the mark of such a day folds it away again.
     */
    private void fill() {
        stopAloud(); // its button is about to leave the view
        transcript.getChildren().clear();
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
        stopAloud();
        dictation++; // a recording that is running belongs to the call now
        dictating = false;
        showMicrophone();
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
            showMicrophone();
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
        if (chosen != null && chosen.id().equals(message.advisorId())) {
            LocalDate day = AdvisorContext.day(message, ZoneId.systemDefault());
            if (!day.equals(lastDay)) {
                transcript.getChildren().add(TranscriptDays.mark(day, LocalDate.now(ZoneId.systemDefault())));
                lastDay = day;
            }
            transcript.getChildren().add(bubble(message));
            showDraft();
            showSaid();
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
            Label text = new Label(message.text());
            text.setWrapText(true);
            box = new VBox(2, text, time);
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
                speaker.setTooltipText("Keine Sprachausgabe eingerichtet");
            }
            speaker.setOnAction(event -> readAloud(message, answer.spoken(), speaker));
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
                ? () -> demo.ui.fx.assistant.VoiceSettingsDialog.show(chosenVoice, owner) : null);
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
        MenuItem view = new MenuItem(scene.reading() ? TO_TALK : "Textansicht");
        view.setOnAction(event -> setReading(!scene.reading()));
        return List.of(talk, model, view);
    }

    @Override public void close() {
        try {
            if (call != null) call.hangUp();
            stopAloud();
            listening.close();
            drafting.close();
            scene.dispose();
        } catch (Exception ignored) {
            // Removing a listener cannot fail.
        }
    }
}
