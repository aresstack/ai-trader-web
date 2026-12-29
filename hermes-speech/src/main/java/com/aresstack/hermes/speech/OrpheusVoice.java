package com.aresstack.hermes.speech;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Orpheus (Canopy Labs, Apache 2.0) in its German version: a language model of three billion parameters that
 * writes speech as sound codes. Ollama on this computer runs the model on the graphics card; Hermes turns the
 * codes into sound itself with the SNAC decoder ({@link SnacDecoder}), so no Python is needed.
 *
 * <p>Not yet heard on a real machine: written against the model's published token layout and Ollama's API.</p>
 */
public final class OrpheusVoice implements Generator {
    /** The decoder of SNAC 24 kHz as ONNX, as the llama.cpp port of Orpheus uses it. */
    private static final String DECODER =
            "https://huggingface.co/onnx-community/snac_24khz-ONNX/resolve/main/onnx/decoder_model.onnx";
    private static final List<String> SPEAKERS = List.of("Thomas", "Max", "Jana");

    private final Path decoderFile;
    private final Ollama ollama;
    private final String model;
    private final Downloads downloads;
    private volatile SnacDecoder decoder;
    private volatile boolean warm;
    private volatile boolean warming;
    private volatile String problem;
    private volatile long checked;
    private volatile boolean modelThere;

    /**
     * @param home  Hermes' folder; the decoder goes to {@code orpheus}
     * @param model the model's name in Ollama, e.g. {@code hf.co/freddyaboulton/3b-de-ft-research_release-Q4_K_M-GGUF}
     */
    public OrpheusVoice(Path home, String ollamaOrigin, String model, Downloads downloads) {
        this.decoderFile = home.resolve("orpheus").resolve("snac_24khz_decoder.onnx");
        this.ollama = new Ollama(ollamaOrigin);
        this.model = model;
        this.downloads = downloads;
    }

    @Override
    public String name() {
        return "orpheus";
    }

    @Override
    public Offer offer() {
        boolean large = model.toUpperCase(java.util.Locale.ROOT).contains("Q8");
        return new Offer("Orpheus (Deutsch)", large ? "etwa 4 GB" : "etwa 2,4 GB",
                large ? "etwa 5 GB" : "etwa 3,5 GB", "Apache 2.0");
    }

    @Override
    public List<String> speakers() {
        return SPEAKERS;
    }

    String modelLabel() {
        return "Orpheus-Modell";
    }

    String decoderLabel() {
        return "Orpheus-Tondecoder";
    }

    @Override
    public List<String> labels() {
        return List.of(decoderLabel(), modelLabel());
    }

    @Override
    public boolean installed() {
        if (!Files.isRegularFile(decoderFile)) return false;
        // Asking Ollama costs a request; once it has the model that does not change by itself.
        if (modelThere) return true;
        long now = System.nanoTime();
        if (checked != 0 && now - checked < 5_000_000_000L) return false;
        checked = now;
        try {
            modelThere = ollama.has(model);
        } catch (IOException | RuntimeException unreachable) {
            modelThere = false;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
        return modelThere;
    }

    @Override
    public boolean ready() {
        return warm;
    }

    @Override
    public void warmUp() {
        if (warm || warming || !installed()) return;
        warming = true;
        Thread worker = new Thread(() -> {
            try {
                // The first sentence loads the model into graphics memory; spend it here.
                compute(SPEAKERS.get(0), "Bereit.");
                warm = true;
                problem = null;
            } catch (Exception failed) {
                problem = failed.getMessage() == null ? failed.toString() : failed.getMessage();
            } finally {
                warming = false;
            }
        }, "hermes-orpheus-warm-up");
        worker.setDaemon(true);
        worker.start();
    }

    /** What the user reads when Ollama does not answer: what is missing and what to do. */
    static final String MISSING_OLLAMA = "Ollama läuft nicht auf diesem Rechner (%s). Orpheus braucht das Programm "
            + "Ollama: von ollama.com installieren, starten und dann noch einmal laden";

    @Override
    public void install() {
        downloads.begin(modelLabel());
        Thread worker = new Thread(() -> {
            try {
                // Ollama first: without it nothing here can speak, so nothing is fetched for nothing.
                boolean there = ollama.has(model);
                if (!downloads.fetchNow(decoderLabel(), List.of(new Downloads.File(URI.create(DECODER), decoderFile)))) {
                    downloads.fail(modelLabel(), "der Tondecoder fehlt noch");
                    return;
                }
                long[] last = {0};
                if (!there) {
                    ollama.pull(model, (done, total) -> {
                        last[0] = done;
                        downloads.progress(modelLabel(), done, total <= 0 ? -1 : total);
                    }, () -> downloads.cancelled(modelLabel()));
                }
                modelThere = true;
                downloads.finished(modelLabel(), last[0]);
                warmUp();
            } catch (java.net.ConnectException | java.net.http.HttpTimeoutException unreachable) {
                downloads.fail(modelLabel(), MISSING_OLLAMA.formatted(ollama.origin()));
            } catch (IOException failed) {
                downloads.fail(modelLabel(), failed.getMessage() == null ? failed.toString() : failed.getMessage());
            } catch (InterruptedException interrupted) {
                downloads.fail(modelLabel(), "abgebrochen");
            } catch (RuntimeException failed) {
                downloads.fail(modelLabel(), failed.toString());
            }
        }, "hermes-orpheus-install");
        worker.setDaemon(true);
        worker.start();
    }

    @Override
    public void cancel() {
        for (String label : labels()) downloads.cancel(label);
    }

    @Override
    public byte[] synthesize(String speaker, String sentence) throws IOException, InterruptedException {
        try {
            byte[] wav = compute(Generator.speaker(this, speaker), sentence);
            problem = null;
            return wav;
        } catch (IOException failed) {
            warm = false;
            problem = failed.getMessage();
            throw failed;
        }
    }

    private synchronized byte[] compute(String speaker, String sentence) throws IOException, InterruptedException {
        if (decoder == null) decoder = new SnacDecoder(decoderFile);
        // The German model was trained with lower-case speaker names.
        String written = ollama.write(model, OrpheusCodes.prompt(speaker.toLowerCase(java.util.Locale.ROOT), sentence),
                OrpheusCodes.budget(sentence));
        int[] codes = OrpheusCodes.codes(written);
        if (codes.length == 0) {
            throw new IOException("Orpheus hat keinen Ton geschrieben (" + written.length() + " Zeichen Antwort).");
        }
        return Wav.encode(decoder.decode(OrpheusCodes.layers(codes)), OrpheusCodes.SAMPLE_RATE);
    }

    @Override
    public String describe() {
        if (!Files.isRegularFile(decoderFile) || !installed()) {
            StringBuilder text = new StringBuilder("nicht auf dem Rechner");
            for (String label : labels()) {
                String state = downloads.describe(label);
                if (state != null) text.append("; ").append(label).append(": ").append(state);
            }
            return text.toString();
        }
        return model + " über Ollama (" + ollama.origin() + ")"
                + (warm ? ", bereit" : warming ? ", wird gerade geladen" : ", wird beim ersten Satz geladen")
                + (problem == null ? "" : "; letzter Fehler: " + problem);
    }

    @Override
    public synchronized void close() {
        if (decoder != null) decoder.close();
        decoder = null;
    }
}
