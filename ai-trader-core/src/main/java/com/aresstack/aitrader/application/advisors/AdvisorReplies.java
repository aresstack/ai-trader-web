package com.aresstack.aitrader.application.advisors;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

/**
 * Lets an advisor answer with its language model. While the answer is being written, listeners get the text so
 * far as a draft; the finished answer becomes a message of the {@link AdvisorDesk}. A failure is said by the
 * advisor in the conversation, so a question never stays without any answer.
 */
public final class AdvisorReplies {
    private final AdvisorDesk desk;
    private final AdvisorModel model;
    private final Clock clock;
    private final BooleanSupplier tools;
    private final List<BiConsumer<String, String>> drafts = new CopyOnWriteArrayList<>();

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
        Advisor advisor = desk.advisor(advisorId)
                .orElseThrow(() -> new IllegalArgumentException("Kein Berater heißt „" + advisorId + "“."));
        List<AdvisorModel.Turn> turns = new ArrayList<>();
        for (AdvisorMessage message : desk.conversation(advisorId)) {
            turns.add(new AdvisorModel.Turn(message.speaker() == AdvisorMessage.Speaker.USER, message.text()));
        }
        StringBuilder soFar = new StringBuilder();
        String text;
        try {
            text = model.reply(new AdvisorModel.Request(advisorId, AdvisorBrief.of(advisor, LocalDate.now(clock), tools.getAsBoolean()), turns), piece -> {
                soFar.append(piece);
                draft(advisorId, soFar.toString());
            }, cancelled == null ? () -> false : cancelled);
            if (text == null || text.isBlank()) text = "Das Modell hat nichts geantwortet.";
        } catch (RuntimeException failure) {
            // Also what is not the model's own failure, e.g. a key vault that cannot be asked, is said, not swallowed.
            String reason = failure.getMessage() == null || failure.getMessage().isBlank()
                    ? "Das Sprachmodell hat nicht geantwortet (" + failure.getClass().getSimpleName() + ")."
                    : failure.getMessage();
            text = soFar.toString().isBlank() ? reason : soFar.toString().strip() + "\n\n(Abgebrochen: " + reason + ")";
        } finally {
            draft(advisorId, "");
        }
        return desk.say(advisorId, text);
    }

    private void draft(String advisorId, String text) {
        drafts.forEach(listener -> listener.accept(advisorId, text));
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
