package com.aresstack.aitrader.application.advisors;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * A spoken conversation with one advisor, as on the phone, until one of them hangs up. Everything said also
 * stands in the advisor's written conversation.
 *
 * <p>Usually the microphone stays open ({@link Manner#OPEN}): the user speaks whenever they like, also into the
 * advisor's sentence, and the advisor then stops and listens. Whether somebody really took the word is decided
 * by the voice, from words and not from noise. Where the voice cannot listen while it speaks, or the user wants
 * it so, the two take turns ({@link Manner#TURNS}): a tone opens the microphone, and while the advisor speaks it
 * is closed.</p>
 *
 * <p>{@link #run} blocks for the whole conversation; start it on a thread of its own.</p>
 */
public final class AdvisorCall {
    public enum State {
        /** The microphone is open and it is the user's turn. */
        LISTENING,
        /** The question is with the model, nothing is being said yet. */
        THINKING,
        /** The advisor is speaking. */
        SPEAKING,
        /** The conversation is over. */
        ENDED
    }

    /** How the two share the line. */
    public enum Manner {
        /** The microphone stays open; the user may interrupt the advisor. */
        OPEN,
        /** One after the other: a tone tells the user when the microphone is open. */
        TURNS
    }

    private static final java.util.logging.Logger LOG = java.util.logging.Logger.getLogger(AdvisorCall.class.getName());

    /** After this many turns in a row in which nobody spoke, the advisor hangs up. */
    static final int SILENT_TURNS = 3;
    /** Said instead of a state's usual line when the voice cannot keep the microphone open. */
    /** Said beside what the advisor is doing while a sentence of it cannot be interrupted. */
    static final String NOT_INTERRUPTIBLE_NOW = "Unterbrechen geht gerade nicht: Die Spracherkennung läuft noch "
            + "nicht auf der Grafikkarte. Der Berater hört erst wieder zu, wenn er ausgesprochen hat.";
    static final String CANNOT_BE_INTERRUPTED = "Diese Fassung von Hermes kann beim Sprechen noch nicht zuhören. "
            + "Deshalb abwechselnd: nach dem Signalton sprechen.";

    private final String advisorId;
    private final AdvisorDesk desk;
    private final AdvisorReplies replies;
    private final AdvisorVoice voice;
    private final BiConsumer<State, String> onState;
    private final Manner manner;
    private final AtomicBoolean over = new AtomicBoolean();
    private final AtomicBoolean told = new AtomicBoolean();
    private volatile AdvisorVoice.Speaking speaking;
    private volatile boolean hearing;
    private volatile Consumer<String> onHeard = text -> { };
    private volatile AdvisorVoice.Sounding onSound;
    /** The answer being given, for whoever hears the user take the word; null while it is the user's turn. */
    private volatile Answer answering;
    /** What the advisor has to be told with the next question: how its last answer ended. */
    private volatile String aside = "";
    private volatile String remark = "";
    private volatile boolean muted;
    /** Set once the conversation takes turns, by wish or because the voice cannot do otherwise. */
    private volatile boolean takingTurns;

    /** One answer of the advisor that the user may cut off. */
    private static final class Answer {
        final AtomicBoolean cut = new AtomicBoolean();
        volatile AdvisorVoice.Speaking speaks;
        /** How much of the spoken part has been handed to the voice. */
        volatile String handed = "";
    }

    /**
     * @param onState told every change with a note for the user: why the conversation ended, when that is
     *                worth saying, or what the user has to know about the way it is held; otherwise empty.
     *                Called on a thread of the conversation
     */
    public AdvisorCall(String advisorId, AdvisorDesk desk, AdvisorReplies replies, AdvisorVoice voice,
                       BiConsumer<State, String> onState) {
        this(advisorId, desk, replies, voice, onState, Manner.OPEN);
    }

    public AdvisorCall(String advisorId, AdvisorDesk desk, AdvisorReplies replies, AdvisorVoice voice,
                       BiConsumer<State, String> onState, Manner manner) {
        this.advisorId = advisorId;
        this.desk = desk;
        this.replies = replies;
        this.voice = voice;
        this.onState = onState == null ? (state, note) -> { } : onState;
        this.manner = manner == null ? Manner.OPEN : manner;
    }

    public String advisorId() {
        return advisorId;
    }

    /**
     * Who wants to show what the user is saying while they say it: told what has been understood of the
     * running turn so far, and an empty text when the turn is over. Only a conversation with an open microphone
     * tells; on a thread of the voice.
     */
    public void onHeard(Consumer<String> listener) {
        onHeard = listener == null ? text -> { } : listener;
    }

    /**
     * Who wants to follow the advisor's voice, e.g. a figure that moves its mouth with it: told when the sound
     * of every sentence begins and ends, on a thread of the voice. Set it before the conversation runs.
     */
    public void onSound(AdvisorVoice.Sounding listener) {
        onSound = listener;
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

    /**
     * Mutes the user's microphone for the rest of the conversation or opens it again. While muted the advisor
     * hears nothing, also not the sentence the user had begun just before; it goes on speaking and is not
     * interrupted, and it does not hang up because nobody speaks.
     */
    public void mute(boolean on) {
        if (over.get() || muted == on) return;
        muted = on;
        voice.mute(on);
        // One after the other, the microphone is open for this one turn: it is over, and what it heard is dropped.
        if (on && manner == Manner.TURNS && hearing) {
            Thread close = new Thread(() -> {
                try {
                    voice.stopListening();
                } catch (RuntimeException ignored) {
                    // the turn then ends with its pause, and is dropped all the same
                }
            }, "advisor-call-mute");
            close.setDaemon(true);
            close.start();
        }
    }

    public boolean muted() {
        return muted;
    }

    /** Tells the end once, whoever notices it first. */
    private void ended(String note) {
        if (!told.compareAndSet(false, true)) return;
        // The next conversation, and dictating, begin with an open microphone.
        if (muted) {
            try {
                voice.mute(false);
            } catch (RuntimeException ignored) {
                // a voice that is gone mutes nothing any more
            }
        }
        onState.accept(State.ENDED, note);
    }

    /** Tells what the conversation is doing, unless it is over already. */
    private void tell(State state) {
        if (over.get()) return;
        String note = state == State.LISTENING ? remark : "";
        if (note.isEmpty() && state != State.ENDED && !takingTurns && !interruptible()) note = NOT_INTERRUPTIBLE_NOW;
        onState.accept(state, note);
    }

    private boolean interruptible() {
        try {
            return voice.interruptible();
        } catch (RuntimeException unknown) {
            return true;
        }
    }

    public void run() {
        String note = "";
        try {
            if (manner == Manner.TURNS || !converse()) note = takeTurns();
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

    /** One after the other; returns why the conversation ended, when that is worth saying. */
    private String takeTurns() {
        takingTurns = true;
        int silent = 0;
        while (!over.get()) {
            tell(State.LISTENING);
            if (muted) {
                // No tone and no waiting for an answer while the user does not want to be heard.
                try {
                    while (muted && !over.get()) Thread.sleep(50);
                } catch (InterruptedException stopped) {
                    Thread.currentThread().interrupt();
                    return "";
                }
                continue;
            }
            String heard;
            hearing = true;
            try {
                heard = voice.listen();
            } finally {
                hearing = false;
            }
            if (over.get()) break;
            // Muted in the middle of the turn: none of it was meant for the advisor.
            if (muted) continue;
            if (heard == null || heard.isBlank()) {
                if (++silent >= SILENT_TURNS) return "Aufgelegt, weil niemand mehr gesprochen hat.";
                continue;
            }
            silent = 0;
            desk.ask(advisorId, heard);
            answerAloud(null);
        }
        return "";
    }

    /** What the ear of an open conversation hands to the conversation: a turn, or why there will be none. */
    private record Turn(String heard, boolean waitedFor, boolean impossible, RuntimeException failure) {
    }

    /**
     * The conversation with an open microphone: an ear of its own hears turn after turn, also while the advisor
     * answers, and cuts the answer off when the user takes the word.
     *
     * @return false when the voice cannot listen while it speaks and nothing was said yet: take turns instead
     */
    private boolean converse() {
        BlockingQueue<Turn> turns = new LinkedBlockingQueue<>();
        Thread ear = new Thread(() -> hear(turns), "advisor-call-ear-" + advisorId);
        ear.setDaemon(true);
        ear.start();
        int silent = 0;
        tell(State.LISTENING);
        while (!over.get()) {
            Turn turn;
            try {
                turn = turns.poll(200, TimeUnit.MILLISECONDS);
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                return true;
            }
            if (turn == null || over.get()) continue;
            if (turn.impossible()) {
                remark = CANNOT_BE_INTERRUPTED;
                return false;
            }
            if (turn.failure() != null) throw turn.failure();
            if (turn.heard().isBlank()) {
                // Silence while the advisor had the word says nothing about the user.
                if (!turn.waitedFor()) continue;
                if (++silent >= SILENT_TURNS) {
                    hangUpBecause("Aufgelegt, weil niemand mehr gesprochen hat.");
                    return true;
                }
                continue;
            }
            silent = 0;
            // What the user said while the last question was still on its way belongs to one question: answered
            // one after the other, the advisor would be an answer behind what the user hears and reads.
            StringBuilder asked = new StringBuilder(turn.heard().strip());
            for (Turn more; (more = turns.peek()) != null && more.failure() == null && !more.impossible(); ) {
                turns.poll();
                if (!more.heard().isBlank()) asked.append(' ').append(more.heard().strip());
            }
            desk.ask(advisorId, asked.toString());
            Answer answer = new Answer();
            answerAloud(answer);
            // Cut off: the user is speaking already, and their turn arrives when they pause.
            if (!answer.cut.get()) tell(State.LISTENING);
        }
        return true;
    }

    /** Ends the conversation from inside, with the reason; the ear is closed as when the user hangs up. */
    private void hangUpBecause(String note) {
        if (over.getAndSet(true)) return;
        ended(note);
        try {
            if (hearing) voice.stopListening();
        } catch (RuntimeException ignored) {
            // the ear closes itself with the next pause
        }
    }

    /** The ear of an open conversation, on its own thread until the conversation is over. */
    private void hear(BlockingQueue<Turn> turns) {
        AdvisorVoice.Hearing told = new AdvisorVoice.Hearing() {
            @Override public void soFar(String text) {
                if (!over.get()) onHeard.accept(text == null ? "" : text);
            }

            @Override public void interrupting(String sentence) {
                cutOff(sentence);
            }
        };
        try {
            while (!over.get()) {
                String heard;
                hearing = true;
                try {
                    heard = voice.converse(told);
                } finally {
                    hearing = false;
                }
                if (over.get()) return;
                if (heard == null) {
                    turns.add(new Turn("", false, true, null));
                    return;
                }
                onHeard.accept("");
                if (!heard.isBlank() && AdvisorEcho.of(heard, saidLately())) {
                    // The advisor's own answer from the loudspeakers: nobody asked anything, nothing is cut off.
                    LOG.info("Kein Beitrag, sondern das Echo der eigenen Antwort: „" + heard + "“");
                    continue;
                }
                // A turn is the user's word, whether or not the voice said so before.
                boolean waitedFor = answering == null;
                if (!heard.isBlank()) cutOff("");
                turns.add(new Turn(heard, waitedFor, false, null));
            }
        } catch (RuntimeException failure) {
            if (!over.get()) turns.add(new Turn("", false, false, failure));
        }
    }

    /** What the advisor said in its last answers and is saying now: what an echo in the microphone would be of. */
    private List<String> saidLately() {
        List<String> said = new ArrayList<>();
        List<AdvisorMessage> conversation = desk.conversation(advisorId);
        for (int i = conversation.size() - 1, taken = 0; i >= 0 && taken < 3; i--) {
            AdvisorMessage message = conversation.get(i);
            if (message.speaker() != AdvisorMessage.Speaker.ADVISOR) continue;
            said.add(AdvisorAnswer.of(message.text()).spoken());
            taken++;
        }
        Answer now = answering;
        if (now != null) said.add(now.handed);
        return said;
    }

    /** The user has taken the word: the answer that is being given ends here. */
    private void cutOff(String sentence) {
        Answer answer = answering;
        if (answer == null || over.get() || !answer.cut.compareAndSet(false, true)) return;
        aside = interrupted(sentence == null ? "" : sentence.strip(), answer.handed);
        tell(State.LISTENING);
        AdvisorVoice.Speaking speaks = answer.speaks;
        if (speaks == null) return;
        try {
            speaks.breakOff();
        } catch (RuntimeException ignored) {
            // the voice has fallen silent by itself
        }
    }

    /** What the advisor is told with the next question, so it knows how much of its answer was heard. */
    static String interrupted(String sentence, String handed) {
        String start = "Am Telefon hat dich der Nutzer in deiner letzten Antwort unterbrochen. ";
        String rest = " Was danach kam, hat er nicht gehört: Setz es nicht voraus und wiederhole es nur, wenn es zu "
                + "seiner neuen Frage gehört. Geh zuerst auf das ein, was er jetzt sagt.";
        if (!sentence.isEmpty()) return start + "Gehört hat er sie bis zu diesem Satz: „" + sentence + "“" + rest;
        if (handed.isBlank()) {
            return start + "Gehört hat er davon noch nichts. Geh auf das ein, was er jetzt sagt.";
        }
        return start + "Gehört hat er höchstens ihren Anfang." + rest;
    }

    /**
     * Lets the advisor answer and speaks the answer while it is being written.
     *
     * @param open the answer of a conversation with an open microphone, which the user may cut off; or null
     */
    private void answerAloud(Answer open) {
        tell(State.THINKING);
        String whose = desk.advisor(advisorId).map(Advisor::voice).orElse("");
        Voicing answer = new Voicing(whose, onSound);
        speaking = answer;
        replies.readBy(advisorId, answer);
        Answer mine = open == null ? new Answer() : open;
        mine.speaks = answer;
        String hint = aside;
        aside = "";
        if (open != null) answering = mine;
        int[] said = {0};
        AutoCloseable listening = replies.onDraft((advisor, written) -> {
            if (!advisor.equals(advisorId) || over.get() || mine.cut.get()) return;
            // Only what the advisor says is read aloud, not the details that follow it.
            String soFar = AdvisorAnswer.spokenSoFar(written);
            if (soFar.length() <= said[0]) return;
            if (said[0] == 0) tell(State.SPEAKING);
            say(mine, answer, soFar.substring(said[0]));
            said[0] = soFar.length();
            mine.handed = soFar;
        });
        try {
            AdvisorMessage message = replies.answer(advisorId, () -> over.get() || mine.cut.get(), hint);
            // What did not come piece by piece, e.g. the advisor saying that its model failed, is said whole.
            if (said[0] == 0 && !over.get() && !mine.cut.get()) {
                tell(State.SPEAKING);
                String whole = AdvisorAnswer.of(message.text()).spoken();
                say(mine, answer, whole);
                mine.handed = whole;
            }
            if (over.get() || mine.cut.get()) {
                answer.breakOff();
            } else {
                try {
                    answer.finish();
                } catch (AdvisorVoiceException silenced) {
                    // Cut off in its last words: the line was closed on purpose.
                    if (!mine.cut.get() && !over.get()) throw silenced;
                }
            }
        } finally {
            replies.unread(advisorId, answer);
            speaking = null;
            answering = null;
            try {
                listening.close();
            } catch (Exception ignored) {
                // Removing a listener cannot fail.
            }
        }
    }

    /**
     * The voice of one answer. It can fall silent in the middle and go on with what comes next, as when the user skips
     * a step of something the advisor shows.
     */
    private final class Voicing implements AdvisorVoice.Speaking, AdvisorTelling.Reader {
        private final String whose;
        private final AdvisorVoice.Sounding follows;
        private final VoiceProgress progress = new VoiceProgress();
        private AdvisorVoice.Speaking now;
        private boolean over;

        Voicing(String whose, AdvisorVoice.Sounding follows) {
            this.whose = whose;
            this.follows = follows;
            // The voice gets ready while the model still thinks.
            now = begin();
        }

        private AdvisorVoice.Speaking begin() {
            return voice.speak(whose, new AdvisorVoice.Sounding() {
                @Override public void begins(String sentence, AdvisorVoice.Sound sound) {
                    progress.begins(sentence, sound);
                    if (follows != null) follows.begins(sentence, sound);
                }

                @Override public void ends() {
                    progress.ends();
                    if (follows != null) follows.ends();
                }
            });
        }

        @Override public void say(String piece) {
            AdvisorVoice.Speaking speaks;
            synchronized (this) {
                if (over) return;
                if (now == null) now = begin();
                speaks = now;
                progress.handed(piece);
            }
            speaks.say(piece);
        }

        @Override public void finish() {
            AdvisorVoice.Speaking speaks;
            synchronized (this) {
                speaks = now;
            }
            if (speaks != null) speaks.finish();
        }

        @Override public void breakOff() {
            AdvisorVoice.Speaking speaks;
            synchronized (this) {
                over = true;
                speaks = now;
                progress.reset();
            }
            if (speaks != null) speaks.breakOff();
        }

        @Override public boolean speaking() {
            return progress.speaking();
        }

        @Override public void hush() {
            AdvisorVoice.Speaking speaks;
            synchronized (this) {
                speaks = now;
                now = null;
                progress.reset();
            }
            if (speaks != null) speaks.breakOff();
        }

        @Override public void again(String text) {
            AdvisorCall.this.say(answering, this, text.strip() + "\n");
        }
    }

    /** Hands a piece to the voice; a voice that was cut off meanwhile refuses it, and that is no failure. */
    private void say(Answer mine, AdvisorVoice.Speaking answer, String piece) {
        try {
            answer.say(piece);
        } catch (AdvisorVoiceException silenced) {
            if ((mine == null || !mine.cut.get()) && !over.get()) throw silenced;
        }
    }
}
