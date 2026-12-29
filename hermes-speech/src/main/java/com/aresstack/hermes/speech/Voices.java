package com.aresstack.hermes.speech;

import java.io.Reader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * The voices Hermes can speak with: its usual one, any other Piper voice a caller names, and the speakers of the
 * speech generators (named {@code <generator>:<speaker>}), so that a program with several speakers (e.g.
 * advisors) gives each of them a voice of its own. A named voice is fetched the first
 * time it is asked for and gets its own running Piper program; until it is on the machine, the usual voice
 * speaks in its place rather than nobody. One utterance at a time, whichever voice says it.
 */
public final class Voices implements AutoCloseable {
    /** A Piper voice id such as {@code de_DE-eva_k-x_low}; nothing that could leave the voices folder. */
    private static final Pattern ID = Pattern.compile("[a-z]{2,3}_[A-Z]{2}-[A-Za-z0-9_]{1,40}-[a-z_]{1,10}");

    /** Builds the voice for an id that is not the usual one. */
    @FunctionalInterface
    public interface Maker {
        Voice make(String id);
    }

    private final Voice usual;
    private final Maker maker;
    private final Downloads downloads;
    private final Map<String, Voice> named = new ConcurrentHashMap<>();
    private final Object turn = new Object();
    private final Map<String, Generator> generators = new java.util.LinkedHashMap<>();
    /** Where the generators' sound goes; the loudspeaker, except in tests. */
    Utterance.Player player = Utterance.LOUDSPEAKER;
    private final OwnVoice own = new OwnVoice();

    /** What is being said right now, for an ear that listens meanwhile. */
    public OwnVoice own() {
        return own;
    }

    /**
     * @param home          Hermes's folder; voices lie under {@code voices}, Piper's program under {@code piper}
     * @param usual         the voice that speaks when none is named
     * @param pronunciation words spelled differently for the voices, or null
     */
    public Voices(Path home, Voice usual, Downloads downloads, Pronunciation pronunciation) {
        this(usual, downloads, id -> {
            Path root = home.resolve("voices");
            PiperProgram piper = new PiperProgram(home, root.resolve(id).resolve(id + ".onnx"), downloads);
            return new Voice(root, id, downloads, null, pronunciation, piper, false);
        });
    }

    Voices(Voice usual, Maker maker) {
        this(usual, null, maker);
    }

    Voices(Voice usual, Downloads downloads, Maker maker) {
        this.usual = usual;
        this.downloads = downloads;
        this.maker = maker;
    }

    public Voice usual() {
        return usual;
    }

    /** Adds a speech generator whose speakers callers may name as {@code <name>:<speaker>}. */
    public Voices with(Generator generator) {
        generators.put(generator.name(), generator);
        return this;
    }

    /** The generators, in the order they were added. */
    public java.util.Collection<Generator> generators() {
        return java.util.Collections.unmodifiableCollection(generators.values());
    }

    /** The generator with this name, or null. */
    public Generator generator(String name) {
        return name == null ? null : generators.get(name.strip().toLowerCase(java.util.Locale.ROOT));
    }

    /**
     * Speaks a whole text. {@code voice} names who speaks: a Piper voice id, a speaker of a generator as
     * {@code <generator>:<speaker>} (e.g. {@code orpheus:Thomas}), or several of these separated by commas, most
     * wanted first; the first that can speak right now does. Null or blank is the usual voice.
     */
    public String speak(String voice, String text) throws Exception {
        return speak(voice, new java.io.StringReader(text == null ? "" : text));
    }

    /** Speaks text that is still being written, as {@link Voice#speak(Reader)} does. */
    public String speak(String voice, Reader arriving) throws Exception {
        return speak(voice, arriving, (Sounding) null);
    }

    /**
     * Silences the utterance that is sounding at once and drops what it has not said yet; its {@code speak}
     * returns. For a caller that is not the writer of the text, e.g. because its user hung up. An utterance
     * that is waiting for more text notices only when its reader returns: end or break the text as well.
     */
    public void silence() {
        Loudspeaker.stop();
    }

    /** As above; {@code saying} is told every sentence when it starts to sound. */
    public String speak(String voice, Reader arriving, java.util.function.Consumer<String> saying) throws Exception {
        return speak(voice, arriving, Sounding.of(saying));
    }

    /**
     * As above; {@code sounding} is told when the sound of every sentence begins and when it is over, with the
     * sound itself, so that a figure can move its mouth with what is heard.
     */
    public String speak(String voice, Reader arriving, Sounding sounding) throws Exception {
        synchronized (turn) {
            own.begins();
            try {
                return utter(voice, arriving, new Sounding() {
                    @Override
                    public void begins(String sentence, byte[] wav) {
                        own.saying(sentence);
                        if (sounding != null) sounding.begins(sentence, wav);
                    }

                    @Override
                    public void ends() {
                        if (sounding != null) sounding.ends();
                    }
                });
            } finally {
                own.ends();
            }
        }
    }

    private String utter(String voice, Reader arriving, Sounding saying) throws Exception {
        {
            Choice choice = choose(voice);
            if (choice.generator() == null) return choice.piper().speak(arriving, saying) + choice.note();
            Generator generator = choice.generator();
            Voice piper = choice.piper();
            boolean[] failed = {false};
            String[] note = {choice.note()};
            // A generator that fails in the middle of an utterance: finish with Piper rather than fall silent.
            Utterance.Sound sound = sentence -> {
                if (!failed[0]) {
                    try {
                        return generator.synthesize(choice.speaker(), sentence);
                    } catch (java.io.IOException broken) {
                        failed[0] = true;
                        note[0] += " " + generator.name() + " ist ausgefallen (" + broken.getMessage()
                                + "), weiter mit " + piper.id() + ".";
                    }
                }
                return piper.plain(sentence);
            };
            return Utterance.speak(arriving, sound, player, saying) + note[0];
        }
    }

    /**
     * Who speaks for what the caller asked.
     *
     * @param generator the generator that speaks, or null when a Piper voice does
     * @param speaker   the generator's speaker
     * @param piper     the Piper voice that speaks, or that takes over when the generator fails
     * @param note      what went differently than asked, for the answer; empty when nothing did
     */
    record Choice(Generator generator, String speaker, Voice piper, String note) {
    }

    /**
     * @throws IllegalArgumentException when a name is neither a Piper voice id nor a speaker of a known generator
     */
    Choice choose(String asked) {
        if (asked == null || asked.isBlank()) return new Choice(null, null, usual, "");
        Generator generator = null;
        String speaker = null;
        Voice piper = null;
        String wantedPiper = null;
        StringBuilder note = new StringBuilder();
        for (String candidate : asked.split(",")) {
            String wanted = candidate.strip();
            if (wanted.isEmpty()) continue;
            int colon = wanted.indexOf(':');
            if (colon < 0) {
                // The first Piper voice named speaks, or stands by for the generator before it.
                if (piper == null) {
                    piper = speaker(wanted);
                    wantedPiper = wanted;
                }
                continue;
            }
            if (generator != null || piper != null) continue;
            Generator named = generators.get(wanted.substring(0, colon).strip().toLowerCase(java.util.Locale.ROOT));
            if (named == null) {
                throw new IllegalArgumentException("Kein Sprachgenerator: " + wanted.substring(0, colon).strip()
                        + " (bekannt: " + String.join(", ", generators.keySet()) + ").");
            }
            String who = Generator.speaker(named, wanted.substring(colon + 1));
            if (named.ready()) {
                generator = named;
                speaker = who;
            } else if (named.installed()) {
                named.warmUp();
                note.append(" ").append(named.offer().title()).append(" wird noch geladen.");
            } else {
                note.append(" ").append(named.offer().title()).append(" ist nicht auf dem Rechner.");
            }
        }
        if (piper == null) piper = usual;
        if (generator == null) {
            note.append(standIn(wantedPiper, piper));
            if (note.length() > 0 && wantedPiper == null) note.append(" Gesprochen hat ").append(piper.id()).append(".");
        }
        return new Choice(generator, speaker, piper, note.toString());
    }

    /**
     * The voice that speaks for this id right now: the named one once it is on the machine, the usual one until
     * then (the download is started).
     *
     * @throws IllegalArgumentException when the id does not look like a Piper voice id
     */
    Voice speaker(String id) {
        if (id == null || id.isBlank() || id.strip().equals(usual.id())) return usual;
        String wanted = id.strip();
        if (!ID.matcher(wanted).matches()) {
            throw new IllegalArgumentException("Keine Piper-Stimme: " + wanted + " (erwartet z. B. de_DE-thorsten-high).");
        }
        Voice voice = named.computeIfAbsent(wanted, maker::make);
        if (voice.installed()) return voice;
        voice.install();
        return usual;
    }

    private String standIn(String asked, Voice speaker) {
        if (speaker != usual || asked == null || asked.isBlank() || asked.strip().equals(usual.id())) return "";
        return " Die Stimme " + asked.strip() + " wird noch geladen, gesprochen hat " + usual.id() + ".";
    }

    /** The usual voice, and the further ones asked for since the start, for the status tool. */
    public String describe() {
        List<String> further = new ArrayList<>();
        for (Voice voice : named.values()) further.add(voice.describe());
        further.sort(null);
        StringBuilder text = new StringBuilder(usual.describe());
        if (!further.isEmpty()) text.append("\nWeitere Stimmen: ").append(String.join("; ", further));
        for (Generator generator : generators.values()) {
            text.append("\n").append(generator.offer().title()).append(": ").append(generator.describe());
        }
        return text.toString();
    }

    @Override
    public void close() {
        usual.close();
        for (Voice voice : named.values()) voice.close();
        for (Generator generator : generators.values()) generator.close();
    }

    /**
     * Everything a program needs to offer the choice of voice to its user, as JSON: the usual voice and, per
     * generator, its speakers (as the names to pass to {@link #speak}), what fetching it costs, whether it is on
     * the machine, and how far a running download is.
     */
    public String catalogue() {
        com.google.gson.JsonObject root = new com.google.gson.JsonObject();
        root.addProperty("usual", usual.id());
        com.google.gson.JsonArray list = new com.google.gson.JsonArray();
        for (Generator generator : generators.values()) {
            com.google.gson.JsonObject entry = new com.google.gson.JsonObject();
            entry.addProperty("name", generator.name());
            entry.addProperty("title", generator.offer().title());
            entry.addProperty("download", generator.offer().download());
            entry.addProperty("graphicsMemory", generator.offer().graphicsMemory());
            entry.addProperty("licence", generator.offer().licence());
            com.google.gson.JsonArray voices = new com.google.gson.JsonArray();
            for (String speaker : generator.speakers()) voices.add(generator.name() + ":" + speaker);
            entry.add("voices", voices);
            boolean loading = false;
            com.google.gson.JsonArray steps = new com.google.gson.JsonArray();
            for (String label : generator.labels()) {
                Downloads.State state = downloads == null ? null : downloads.state(label);
                if (state == null) continue;
                com.google.gson.JsonObject step = new com.google.gson.JsonObject();
                step.addProperty("label", label);
                step.addProperty("done", state.done());
                step.addProperty("total", state.total());
                step.addProperty("finished", state.finished());
                if (state.error() != null) step.addProperty("error", state.error());
                steps.add(step);
                loading |= !state.finished();
            }
            entry.add("steps", steps);
            boolean installed = generator.installed();
            entry.addProperty("state", generator.ready() ? "ready" : installed ? "installed"
                    : loading ? "loading" : "missing");
            entry.addProperty("description", generator.describe());
            list.add(entry);
        }
        root.add("generators", list);
        return root.toString();
    }

    /**
     * Fetches a generator's runtime and model because the user asked for it.
     *
     * @throws IllegalArgumentException when there is no generator with this name
     */
    public String install(String name) {
        Generator generator = known(name);
        if (generator.installed()) {
            generator.warmUp();
            return generator.offer().title() + " ist schon auf dem Rechner.";
        }
        generator.install();
        return generator.offer().title() + " wird geladen (" + generator.offer().download() + ").";
    }

    /** Stops a running {@link #install(String)}. */
    public String cancel(String name) {
        Generator generator = known(name);
        generator.cancel();
        return "Das Laden von " + generator.offer().title() + " wird abgebrochen.";
    }

    private Generator known(String name) {
        Generator generator = generator(name);
        if (generator == null) {
            throw new IllegalArgumentException("Kein Sprachgenerator: " + name + " (bekannt: "
                    + String.join(", ", generators.keySet()) + ").");
        }
        return generator;
    }
}
