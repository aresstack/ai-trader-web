package com.aresstack.aitrader.application.advisors;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;

/**
 * A spoken conversation with one advisor, as on the phone: the user speaks, the advisor answers aloud while its
 * answer is still being written, then it is the user's turn again, until one of them hangs up. Everything said
 * also stands in the advisor's written conversation. One turn at a time: while the advisor speaks, the
 * microphone is closed.
 *
 * <p>{@link #run} blocks for the whole conversation; start it on a thread of its own.</p>
 */
public final class AdvisorCall {
    public enum State {
        /** The microphone is open. */
        LISTENING,
        /** The question is with the model, nothing is being said yet. */
        THINKING,
        /** The advisor is speaking. */
        SPEAKING,
        /** The conversation is over. */
        ENDED
    }

    /** After this many turns in a row in which nobody spoke, the advisor hangs up. */
    static final int SILENT_TURNS = 3;

    private final String advisorId;
    private final AdvisorDesk desk;
    private final AdvisorReplies replies;
    private final AdvisorVoice voice;
    private final BiConsumer<State, String> onState;
    private final AtomicBoolean over = new AtomicBoolean();
    private final AtomicBoolean told = new AtomicBoolean();
    private volatile AdvisorVoice.Speaking speaking;
    private volatile boolean hearing;

    /**
     * @param onState told every change with a note for the user, which is empty unless the conversation ended
     *                for a reason worth saying; called on the thread that runs the conversation
     */
    public AdvisorCall(String advisorId, AdvisorDesk desk, AdvisorReplies replies, AdvisorVoice voice,
                       BiConsumer<State, String> onState) {
        this.advisorId = advisorId;
        this.desk = desk;
        this.replies = replies;
        this.voice = voice;
        this.onState = onState == null ? (state, note) -> { } : onState;
    }

    public String advisorId() {
        return advisorId;
    }

    /**
     * The user hangs up. The conversation is over at once: {@link State#ENDED} is told before this returns, and
     * nothing that arrives later is said or told. The microphone and the voice are let go on a thread of their
     * own, because whoever hears and speaks may take its time; an ear that cannot be closed early closes itself
     * with the next pause, and what it understood then is dropped.
     */
    public void hangUp() {
        if (over.getAndSet(true)) return;
        ended("");
        AdvisorVoice.Speaking now = speaking;
        boolean open = hearing;
        if (now == null && !open) return;
        Thread letGo = new Thread(() -> {
            try {
                if (now != null) now.breakOff();
                if (open) voice.stopListening();
            } catch (RuntimeException ignored) {
                // the line is dead already; the service ends on its own
            }
        }, "advisor-call-hang-up");
        letGo.setDaemon(true);
        letGo.start();
    }

    /** Tells the end once, whoever notices it first. */
    private void ended(String note) {
        if (told.compareAndSet(false, true)) onState.accept(State.ENDED, note);
    }

    /** Tells what the conversation is doing, unless it is over already. */
    private void tell(State state) {
        if (!over.get()) onState.accept(state, "");
    }

    public void run() {
        String note = "";
        try {
            int silent = 0;
            while (!over.get()) {
                tell(State.LISTENING);
                String heard;
                hearing = true;
                try {
                    heard = voice.listen();
                } finally {
                    hearing = false;
                }
                if (over.get()) break;
                if (heard == null || heard.isBlank()) {
                    if (++silent >= SILENT_TURNS) {
                        note = "Aufgelegt, weil niemand mehr gesprochen hat.";
                        break;
                    }
                    continue;
                }
                silent = 0;
                desk.ask(advisorId, heard);
                answerAloud();
            }
        } catch (AdvisorVoiceException failure) {
            // a line that was cut on purpose fails too; that is no news for the user
            if (!over.get()) note = failure.getMessage();
        } catch (RuntimeException failure) {
            if (!over.get()) note = "Das Gespräch ist abgebrochen: " + (failure.getMessage() == null
                    ? failure.getClass().getSimpleName() : failure.getMessage());
        } finally {
            over.set(true);
            ended(note);
        }
    }

    /** Lets the advisor answer and speaks the answer while it is being written. */
    private void answerAloud() {
        tell(State.THINKING);
        AdvisorVoice.Speaking answer = voice.speak(desk.advisor(advisorId).map(Advisor::voice).orElse(""));
        speaking = answer;
        int[] said = {0};
        AutoCloseable listening = replies.onDraft((advisor, written) -> {
            if (!advisor.equals(advisorId) || over.get()) return;
            // Only what the advisor says is read aloud, not the details that follow it.
            String soFar = AdvisorAnswer.spokenSoFar(written);
            if (soFar.length() <= said[0]) return;
            if (said[0] == 0) tell(State.SPEAKING);
            answer.say(soFar.substring(said[0]));
            said[0] = soFar.length();
        });
        try {
            AdvisorMessage message = replies.answer(advisorId, over::get);
            // What did not come piece by piece, e.g. the advisor saying that its model failed, is said whole.
            if (said[0] == 0 && !over.get()) {
                tell(State.SPEAKING);
                answer.say(AdvisorAnswer.of(message.text()).spoken());
            }
            if (over.get()) answer.breakOff();
            else answer.finish();
        } finally {
            speaking = null;
            try {
                listening.close();
            } catch (Exception ignored) {
                // Removing a listener cannot fail.
            }
        }
    }
}
