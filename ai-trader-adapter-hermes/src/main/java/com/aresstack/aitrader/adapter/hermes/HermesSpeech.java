package com.aresstack.aitrader.adapter.hermes;

import com.aresstack.aitrader.application.advisors.AdvisorVoice;
import com.aresstack.aitrader.application.advisors.AdvisorVoiceException;
import com.aresstack.aitrader.application.advisors.VoiceGenerators;
import com.aresstack.hermes.speech.Ear;
import com.aresstack.hermes.speech.Speech;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.function.Consumer;

/**
 * Hears and speaks with the speech library of Hermes inside this application: recognition and voices run on
 * this computer, in this process and the helper programs it starts and ends itself. No service and no webserver
 * has to run for it. Models and voices lie in Hermes's home folder ({@code ~/.hermes}), shared with a Hermes
 * service on the same machine, so what is there already is used and nothing is fetched twice.
 *
 * <p>Nothing is opened before the first call; the voices are prepared with the first sentence, the recognition
 * with the first listening, and {@link #warmUp()} loads ahead what is on the machine already.</p>
 */
public final class HermesSpeech implements AdvisorVoice, VoiceGenerators, AutoCloseable {
    /** Set to {@code off}, nothing is spoken, heard or fetched: for tests and previews. */
    public static final String SWITCH = "aitrader.speech";

    /** Opens the library; called once, when speech is first needed. */
    @FunctionalInterface
    public interface Opening {
        Speech open() throws IOException;
    }

    private static final ObjectMapper JSON = new ObjectMapper();

    private final Opening opening;
    private final int waitSeconds;
    private final int maxSeconds;
    private final int pauseMillis;
    private Speech speech;
    private boolean closed;

    /** Hermes's usual place and settings, with pauses as in a conversation. */
    public HermesSpeech() {
        this(Speech::open, 20, 60, 900);
    }

    /**
     * @param waitSeconds how long to wait for the user's first word
     * @param maxSeconds  longest turn of the user
     * @param pauseMillis silence that ends the user's turn
     */
    public HermesSpeech(Opening opening, int waitSeconds, int maxSeconds, int pauseMillis) {
        this.opening = opening;
        this.waitSeconds = waitSeconds;
        this.maxSeconds = maxSeconds;
        this.pauseMillis = pauseMillis;
    }

    private volatile boolean muted;

    private synchronized Speech speech() {
        if ("off".equals(System.getProperty(SWITCH))) {
            throw new AdvisorVoiceException("Die Sprache ist in diesem Lauf ausgeschaltet.");
        }
        if (closed) throw new AdvisorVoiceException("Die Sprache ist beendet.");
        if (speech == null) {
            try {
                speech = opening.open();
            } catch (IOException | RuntimeException | LinkageError failure) {
                throw new AdvisorVoiceException(said(failure));
            }
            // The helper programs (voices, recognition on the graphics card) end with the application.
            Runtime.getRuntime().addShutdownHook(new Thread(this::close, "speech-close"));
        }
        return speech;
    }

    /**
     * Loads ahead, in the background, what is on the machine already, so the first call and the first sentence
     * do not wait: the recognition on the graphics card needs up to a minute after its start. Fetches nothing and
     * never fails; on a machine that has nothing yet it does nothing.
     */
    public void warmUp() {
        if ("off".equals(System.getProperty(SWITCH))) return;
        Thread ahead = new Thread(() -> {
            try {
                speech().warmUp();
            } catch (RuntimeException | LinkageError notNow) {
                // Said when the user speaks or listens for the first time.
            }
        }, "speech-warm-up");
        ahead.setDaemon(true);
        ahead.start();
    }

    @Override
    public String listen() {
        return listen(null);
    }

    /** With the recognition on the graphics card the text understood so far is told while the user speaks. */
    @Override
    public String listen(Consumer<String> soFar) {
        Speech open = speech();
        try {
            open.ear().mute(muted);
            return open.ear().listen(maxSeconds, waitSeconds, pauseMillis, true,
                    soFar == null ? null : text -> soFar.accept(text.strip())).text().strip();
        } catch (Exception | LinkageError failure) {
            throw new AdvisorVoiceException(said(failure));
        }
    }

    /**
     * The user's next turn with the microphone left open, also while the voice speaks: the library tells the
     * user's words from noise and from its own voice and falls silent when the user takes the word. Taking the
     * word in the middle of a sentence needs the recognition on the graphics card; on the processor the turn
     * begins while the voice is silent.
     */
    @Override
    public String converse(Hearing hearing) {
        Speech open = speech();
        try {
            open.ear().mute(muted);
            Ear.Heard heard = open.ear().listenOpen(maxSeconds, waitSeconds, pauseMillis,
                    hearing == null ? null : text -> hearing.soFar(text.strip()),
                    hearing == null ? null : sentence -> hearing.interrupting(sentence == null ? "" : sentence.strip()));
            return heard.text().strip();
        } catch (Exception | LinkageError failure) {
            throw new AdvisorVoiceException(said(failure));
        }
    }

    /** Asking prepares nothing: before the first listening nothing is known against it. */
    @Override
    public boolean interruptible() {
        Speech open;
        synchronized (this) {
            open = speech;
        }
        try {
            return open == null || open.ear().interruptible();
        } catch (RuntimeException | LinkageError unprepared) {
            return true;
        }
    }

    /** Muting never prepares the recognition: an ear that is not there yet is muted when it begins to listen. */
    @Override
    public void mute(boolean on) {
        muted = on;
        Speech open;
        synchronized (this) {
            open = speech;
        }
        try {
            if (open != null) open.ear().mute(on);
        } catch (RuntimeException | LinkageError unprepared) {
            // No ear yet; the next listening takes the wish over.
        }
    }

    @Override
    public boolean stopListening() {
        Speech open;
        synchronized (this) {
            open = speech;
        }
        // Nothing was ever opened: then nothing listens. Asking must not prepare the recognition.
        return open != null && open.ear().stop();
    }

    @Override
    public boolean readyToSpeak() {
        try {
            return speech().voices().usual().installed();
        } catch (RuntimeException | LinkageError unprepared) {
            return false;
        }
    }

    @Override
    public Speaking speak() {
        return speak("");
    }

    /**
     * Speaks with the voice of this name: a Piper voice, a generator's speaker ({@code orpheus:Thomas}), or
     * several separated by commas of which the first that can speak right now does. A Piper voice is fetched the
     * first time it is asked for; the usual voice speaks until then.
     */
    @Override
    public Speaking speak(String voice) {
        return speak(voice, (Sounding) null);
    }

    /** {@code saying} is told every sentence at the moment it starts to sound. */
    @Override
    public Speaking speak(String voice, Consumer<String> saying) {
        return speak(voice, saying == null ? null : new Sounding() {
            @Override public void begins(String sentence, Sound sound) {
                saying.accept(sentence);
            }

            @Override public void ends() {
            }
        });
    }

    /** {@code sounding} is told when the sound of every sentence begins and ends, with the sound itself. */
    @Override
    public Speaking speak(String voice, Sounding sounding) {
        com.aresstack.hermes.speech.Sounding follows = sounding == null ? null
                : new com.aresstack.hermes.speech.Sounding() {
            @Override public void begins(String sentence, byte[] wav) {
                sounding.begins(sentence, sound(wav));
            }

            @Override public void ends() {
                sounding.ends();
            }
        };
        Speech open = speech();
        Arriving text = new Arriving();
        String[] failed = {null};
        Thread voiceThread = new Thread(() -> {
            try {
                open.voices().speak(voice == null || voice.isBlank() ? null : voice.strip(), text, follows);
            } catch (IOException brokenOff) {
                // The answer was broken off: nothing to say about it.
            } catch (Exception | LinkageError failure) {
                failed[0] = said(failure);
            }
        }, "speech-utterance");
        voiceThread.setDaemon(true);
        voiceThread.start();
        return new Speaking() {
            private boolean anything;

            @Override public void say(String piece) {
                if (piece == null || piece.isEmpty()) return;
                if (!voiceThread.isAlive()) {
                    // The voice gave up on an earlier piece, e.g. because it is not on the machine yet.
                    try {
                        voiceThread.join();
                    } catch (InterruptedException stopped) {
                        Thread.currentThread().interrupt();
                    }
                    if (failed[0] != null) throw new AdvisorVoiceException(failed[0]);
                    return;
                }
                anything = true;
                text.add(piece);
            }

            @Override public void finish() {
                text.end();
                try {
                    voiceThread.join();
                } catch (InterruptedException stopped) {
                    Thread.currentThread().interrupt();
                    return;
                }
                if (anything && failed[0] != null) throw new AdvisorVoiceException(failed[0]);
            }

            @Override public void breakOff() {
                text.breakOff();
                // Sentences already handed over would still be spoken: silence them, if this answer has the word.
                if (text.taken() && voiceThread.isAlive()) open.voices().silence();
            }
        };
    }

    /**
     * The sound in a WAV file of 16 bit, its first channel; null for anything else, which no voice here makes.
     */
    static Sound sound(byte[] wav) {
        if (wav == null || wav.length < 44 || wav[0] != 'R' || wav[8] != 'W') return null;
        java.nio.ByteBuffer bytes = java.nio.ByteBuffer.wrap(wav).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        int rate = 0;
        int channels = 1;
        int bits = 16;
        int at = 12;
        while (at + 8 <= wav.length) {
            int size = bytes.getInt(at + 4);
            boolean format = wav[at] == 'f' && wav[at + 1] == 'm' && wav[at + 2] == 't';
            boolean data = wav[at] == 'd' && wav[at + 1] == 'a' && wav[at + 2] == 't' && wav[at + 3] == 'a';
            if (format && at + 24 <= wav.length) {
                channels = Math.max(1, bytes.getShort(at + 10));
                rate = bytes.getInt(at + 12);
                bits = bytes.getShort(at + 22);
            } else if (data) {
                if (rate <= 0 || bits != 16) return null;
                // A sound still being written when its header was: the length says nothing, the bytes do.
                int there = wav.length - at - 8;
                int length = (size <= 0 || size > there ? there : size) / (2 * channels);
                short[] samples = new short[length];
                for (int i = 0; i < length; i++) samples[i] = bytes.getShort(at + 8 + 2 * i * channels);
                return new Sound(rate, samples);
            }
            if (size < 0) return null;
            at += 8 + size + (size & 1);
        }
        return null;
    }

    /** The text of one answer on its way to the voice: written piece by piece, read as it arrives. */
    private static final class Arriving extends Reader {
        @SuppressWarnings("StringOperationCanBeSimplified")
        private static final String END = new String("");
        @SuppressWarnings("StringOperationCanBeSimplified")
        private static final String BROKEN = new String("");
        private final BlockingQueue<String> pieces = new LinkedBlockingQueue<>();
        private String current = "";
        private int at;
        private boolean over;
        private volatile boolean taken;

        void add(String piece) {
            pieces.add(piece);
        }

        void end() {
            pieces.add(END);
        }

        void breakOff() {
            pieces.clear();
            pieces.add(BROKEN);
        }

        /** True once the voice has begun to read, that is: this answer has the word. */
        boolean taken() {
            return taken;
        }

        @Override
        public int read(char[] target, int offset, int length) throws IOException {
            taken = true;
            if (over) return -1;
            while (at >= current.length()) {
                String next;
                try {
                    next = pieces.take();
                } catch (InterruptedException stopped) {
                    Thread.currentThread().interrupt();
                    throw new IOException("interrupted");
                }
                if (next == BROKEN) throw new IOException("broken off");
                if (next == END) {
                    over = true;
                    return -1;
                }
                current = next;
                at = 0;
            }
            int count = Math.min(length, current.length() - at);
            current.getChars(at, at + count, target, offset);
            at += count;
            return count;
        }

        @Override
        public void close() {
            // Nothing is held.
        }
    }

    /** The generators the library offers beside Piper. Asking prepares and fetches nothing. */
    @Override
    public List<Generator> list() {
        Speech open = speech();
        try {
            return generators(JSON.readTree(open.catalogue()));
        } catch (IOException | RuntimeException failure) {
            throw new AdvisorVoiceException(said(failure));
        }
    }

    static List<Generator> generators(JsonNode catalogue) {
        List<Generator> generators = new ArrayList<>();
        for (JsonNode entry : catalogue.path("generators")) {
            List<String> voices = new ArrayList<>();
            entry.path("voices").forEach(voice -> voices.add(voice.asText()));
            List<Step> steps = new ArrayList<>();
            for (JsonNode step : entry.path("steps")) {
                steps.add(new Step(step.path("label").asText(""), step.path("done").asLong(0),
                        step.path("total").asLong(-1), step.path("finished").asBoolean(false),
                        step.hasNonNull("error") ? step.get("error").asText() : null));
            }
            State state = switch (entry.path("state").asText("")) {
                case "ready" -> State.READY;
                case "installed" -> State.INSTALLED;
                case "loading" -> State.LOADING;
                default -> State.MISSING;
            };
            String name = entry.path("name").asText("");
            if (name.isBlank()) continue;
            generators.add(new Generator(name, entry.path("title").asText(name), entry.path("download").asText(""),
                    entry.path("graphicsMemory").asText(""), entry.path("licence").asText(""), state, voices, steps));
        }
        return generators;
    }

    @Override
    public String install(String name) {
        Speech open = speech();
        try {
            return open.install(name);
        } catch (RuntimeException failure) {
            throw new AdvisorVoiceException(said(failure));
        }
    }

    @Override
    public String cancel(String name) {
        Speech open = speech();
        try {
            return open.cancel(name);
        } catch (RuntimeException failure) {
            throw new AdvisorVoiceException(said(failure));
        }
    }

    /** Ends the helper programs and frees the graphics memory they hold; nothing can be said or heard after it. */
    @Override
    public void close() {
        Speech open;
        synchronized (this) {
            closed = true;
            open = speech;
            speech = null;
        }
        if (open != null) open.close();
    }

    /**
     * What went wrong, for the user. The library says in the user's language what cannot be done right now (no
     * text, a voice that is still being fetched, no microphone); anything else is named by its kind.
     */
    private static String said(Throwable failure) {
        if (failure instanceof AdvisorVoiceException) return failure.getMessage();
        if (failure instanceof LinkageError) {
            return "Die Spracherkennung auf dem Prozessor braucht die Startoption "
                    + "--add-modules=jdk.incubator.vector (" + failure.getClass().getSimpleName() + ").";
        }
        String message = failure.getMessage();
        if ((failure instanceof IllegalArgumentException || failure instanceof IllegalStateException)
                && message != null && !message.isBlank()) {
            return message;
        }
        return "Die Sprache hat versagt (" + failure.getClass().getSimpleName()
                + (message == null || message.isBlank() ? "" : ": " + message) + ").";
    }
}
