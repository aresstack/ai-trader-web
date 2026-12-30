package com.aresstack.aitrader.application.advisors;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

/**
 * Lets an advisor answer with its language model. While the answer is being written, listeners get the text so
 * far as a draft; the finished answer becomes a message of the {@link AdvisorDesk}. A failure is said by the
 * advisor in the conversation, so a question never stays without any answer.
 */
public final class AdvisorReplies {
    /** How many of the last messages a model gets at least when it has no tool to read older ones. */
    private static final int WITHOUT_LOOKING_UP = 40;
    private final AdvisorDesk desk;
    private final AdvisorModel model;
    private final Clock clock;
    private final BooleanSupplier tools;
    private final List<BiConsumer<String, String>> drafts = new CopyOnWriteArrayList<>();
    /** Advisor id to who reads its answers aloud right now. */
    private final Map<String, AdvisorTelling.Reader> readers = new ConcurrentHashMap<>();

    public AdvisorReplies(AdvisorDesk desk, AdvisorModel model, Clock clock) {
        this(desk, model, clock, () -> false);
    }

    /** @param tools asked before every answer: whether the model is offered the desk's tools right now */
    public AdvisorReplies(AdvisorDesk desk, AdvisorModel model, Clock clock, BooleanSupplier tools) {
        this.tools = tools == null ? () -> false : tools;
        this.desk = desk;
        this.model = model == null ? AdvisorModel.none() : model;
        this.clock = clock == null ? Clock.systemDefaultZone() : clock;
    }

    /**
     * Answers what was said to the advisor so far. Blocks until the answer is complete; call it off the UI thread.
     *
     * @param cancelled once true, the answer ends with what has been written
     * @return the advisor's message: the answer, or what went wrong
     */
    public AdvisorMessage answer(String advisorId, BooleanSupplier cancelled) {
        return answer(advisorId, cancelled, "");
    }

    /**
     * As {@link #answer(String, BooleanSupplier)}, with something the advisor has to know for this one answer
     * that stands nowhere in the conversation, e.g. that the user did not hear the end of its last answer.
     *
     * @param aside said to the model with its brief, for this answer only; empty for nothing
     */
    public AdvisorMessage answer(String advisorId, BooleanSupplier cancelled, String aside) {
        Advisor advisor = desk.advisor(advisorId)
                .orElseThrow(() -> new IllegalArgumentException("Kein Berater heißt „" + advisorId + "“."));
        // The conversation never ends, so the model gets the part that is running, not everything ever said.
        List<AdvisorMessage> conversation = desk.conversation(advisorId);
        boolean looksUp = tools.getAsBoolean();
        int from = AdvisorContext.start(conversation, clock.getZone());
        // A model that cannot look anything up gets more of the past along instead.
        if (!looksUp) from = Math.min(from, Math.max(0, conversation.size() - WITHOUT_LOOKING_UP));
        List<AdvisorModel.Turn> turns = new ArrayList<>();
        for (AdvisorMessage message : conversation.subList(from, conversation.size())) {
            turns.add(new AdvisorModel.Turn(message.speaker() == AdvisorMessage.Speaker.USER, message.text()));
        }
        BooleanSupplier over = cancelled == null ? () -> false : cancelled;
        long asked = conversation.isEmpty() ? 0 : conversation.get(conversation.size() - 1).number();
        // A tool that shows something in steps says its sentences into this answer.
        AdvisorTelling telling = new AdvisorTelling(advisorId, text -> draft(advisorId, text), over,
                () -> !desk.asked(advisorId, asked).isEmpty(), () -> readers.get(advisorId));
        String text;
        telling.begin();
        try {
            text = model.reply(new AdvisorModel.Request(advisorId, AdvisorBrief.of(advisor, LocalDate.now(clock), looksUp)
                    + earlier(advisorId, conversation, from, looksUp)
                    + (aside == null || aside.isBlank() ? "" : "\n" + aside.strip()), turns), telling::written, over);
            // The model knows only its own words; what a tool said between them belongs to the answer as well.
            if (telling.told()) text = telling.text().strip();
            if (text == null || text.isBlank()) {
                // Called off before the first word, e.g. because the user went on speaking: not the model's failure.
                text = over.getAsBoolean() ? "(Unterbrochen, bevor die Antwort begann.)"
                        : "Das Modell hat nichts geantwortet.";
            }
        } catch (RuntimeException failure) {
            // Also what is not the model's own failure, e.g. a key vault that cannot be asked, is said, not swallowed.
            String reason = failure.getMessage() == null || failure.getMessage().isBlank()
                    ? "Das Sprachmodell hat nicht geantwortet (" + failure.getClass().getSimpleName() + ")."
                    : failure.getMessage();
            text = telling.text().isBlank() ? reason : telling.text().strip() + "\n\n(Abgebrochen: " + reason + ")";
        } finally {
            telling.end();
            draft(advisorId, "");
        }
        return desk.say(advisorId, text);
    }

    /** What the advisor is told about the part of the conversation it does not get; nothing when it gets all. */
    private String earlier(String advisorId, List<AdvisorMessage> conversation, int from, boolean looksUp) {
        if (from == 0) return "";
        LocalDate last = AdvisorContext.day(conversation.get(from - 1), clock.getZone());
        String kept = "\nDas Gespräch mit dem Nutzer läuft schon länger und bleibt gespeichert. Du siehst hier nur den "
                + "jüngsten Teil; davor liegen " + from + " ältere Nachrichten, die letzte vom " + last + ". ";
        return kept + (looksUp
                ? "Bezieht er sich auf Früheres oder fehlt dir etwas, lies es mit conversation_read nach (advisor "
                + advisorId + "), statt zu raten oder ihn zu fragen."
                : "Nachlesen kannst du sie gerade nicht; sag es, wenn dir daraus etwas fehlt.");
    }

    private void draft(String advisorId, String text) {
        drafts.forEach(listener -> listener.accept(advisorId, text));
    }

    /**
     * Says who reads an advisor's answers aloud from now on, so that a tool showing something keeps pace with the
     * voice. One at a time per advisor; end it with {@link #unread}.
     */
    public void readBy(String advisorId, AdvisorTelling.Reader reader) {
        readers.put(advisorId, reader);
    }

    /** This reader has stopped; one that took its place meanwhile stays. */
    public void unread(String advisorId, AdvisorTelling.Reader reader) {
        readers.remove(advisorId, reader);
    }

    /**
     * Called with the advisor's id and the answer so far while it is being written, and with an empty text when
     * the writing ended; on the thread that runs {@link #answer}. Returns a handle that ends the notifications.
     */
    public AutoCloseable onDraft(BiConsumer<String, String> listener) {
        drafts.add(listener);
        return () -> drafts.remove(listener);
    }
}
