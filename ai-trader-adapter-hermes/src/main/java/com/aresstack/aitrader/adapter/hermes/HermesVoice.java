package com.aresstack.aitrader.adapter.hermes;

import com.aresstack.aitrader.application.advisors.AdvisorVoice;
import com.aresstack.aitrader.application.advisors.AdvisorVoiceException;
import com.aresstack.aitrader.application.advisors.VoiceGenerators;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Hears and speaks through Hermes, the user's speech service on this computer (recognition and voice run
 * locally there). Hermes writes the address of its door for local programs and a token into its home folder at
 * every start; both are read for every call, so a restarted Hermes is found without restarting this
 * application. The token goes only to that loopback address.
 */
public final class HermesVoice implements AdvisorVoice, VoiceGenerators {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int CONNECT_MILLIS = 3_000;

    private final Path home;
    private final int waitSeconds;
    private final int maxSeconds;
    private final int pauseMillis;

    /** Hermes in its usual place, {@code ~/.hermes}, with pauses as in a conversation. */
    public HermesVoice() {
        this(Path.of(System.getProperty("user.home"), ".hermes"), 20, 60, 900);
    }

    /**
     * @param home        Hermes's home folder
     * @param waitSeconds how long to wait for the user's first word
     * @param maxSeconds  longest turn of the user
     * @param pauseMillis silence that ends the user's turn
     */
    public HermesVoice(Path home, int waitSeconds, int maxSeconds, int pauseMillis) {
        this.home = home;
        this.waitSeconds = waitSeconds;
        this.maxSeconds = maxSeconds;
        this.pauseMillis = pauseMillis;
    }

    @Override
    public String listen() {
        return listen(null);
    }

    /**
     * Asks Hermes to tell while the user speaks: its answer then comes line by line, what has been understood
     * so far and at the end the text recognised from the whole recording. A Hermes from before it could do that
     * answers with that last line alone, and so does one that recognises on the processor.
     */
    @Override
    public String listen(java.util.function.Consumer<String> soFar) {
        HttpURLConnection connection = open("/listen?wait=" + waitSeconds + "&max=" + maxSeconds + "&pause="
                + pauseMillis + "&cue=true" + (soFar == null ? "" : "&live=true"), (waitSeconds + maxSeconds + 60) * 1000);
        try {
            connection.setFixedLengthStreamingMode(0);
            connection.setDoOutput(true);
            connection.getOutputStream().close();
            if (connection.getResponseCode() >= 300) return answer(connection); // throws what Hermes says
            String text = "";
            try (java.io.BufferedReader lines = new java.io.BufferedReader(
                    new java.io.InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = lines.readLine()) != null) {
                    if (line.isBlank()) continue;
                    JsonNode heard = JSON.readTree(line);
                    if (heard.hasNonNull("error")) throw new AdvisorVoiceException(heard.get("error").asText());
                    if (heard.has("text")) {
                        text = heard.path("text").asText("").strip();
                    } else if (soFar != null && heard.hasNonNull("partial")) {
                        soFar.accept(heard.get("partial").asText().strip());
                    }
                }
            }
            return text;
        } catch (IOException failure) {
            throw new AdvisorVoiceException(unreachable(failure));
        } finally {
            connection.disconnect();
        }
    }

    /**
     * The user's next turn with the microphone left open, also while Hermes speaks: Hermes tells the user's
     * words from noise and from its own voice, falls silent when the user takes the word, and says so in a line
     * of its answer. A Hermes from before it could do that answers 404: then there is no such conversation.
     * Hermes may wait through a long answer before the user's turn begins, so this call is given time.
     */
    @Override
    public String converse(Hearing hearing) {
        HttpURLConnection connection = open("/listen/open?wait=" + waitSeconds + "&max=" + maxSeconds + "&pause="
                + pauseMillis, 3_600_000);
        try {
            connection.setFixedLengthStreamingMode(0);
            connection.setDoOutput(true);
            connection.getOutputStream().close();
            if (connection.getResponseCode() == 404) return null;
            if (connection.getResponseCode() >= 300) return answer(connection); // throws what Hermes says
            String text = "";
            try (java.io.BufferedReader lines = new java.io.BufferedReader(
                    new java.io.InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = lines.readLine()) != null) {
                    if (line.isBlank()) continue;
                    JsonNode heard = JSON.readTree(line);
                    if (heard.hasNonNull("error")) throw new AdvisorVoiceException(heard.get("error").asText());
                    if (heard.has("text")) {
                        text = heard.path("text").asText("").strip();
                    } else if (hearing != null && heard.has("interrupting")) {
                        hearing.interrupting(heard.path("interrupting").asText("").strip());
                    } else if (hearing != null && heard.hasNonNull("partial")) {
                        hearing.soFar(heard.get("partial").asText().strip());
                    }
                }
            }
            return text;
        } catch (IOException failure) {
            throw new AdvisorVoiceException(unreachable(failure));
        } finally {
            connection.disconnect();
        }
    }

    /** A Hermes that does not know the call yet answers 404; listening then ends with the user's pause. */
    @Override
    public boolean stopListening() {
        HttpURLConnection connection = open("/listen/stop", 5_000);
        try {
            connection.setFixedLengthStreamingMode(0);
            connection.setDoOutput(true);
            connection.getOutputStream().close();
            return connection.getResponseCode() < 300;
        } catch (IOException failure) {
            return false;
        } finally {
            connection.disconnect();
        }
    }

    @Override
    public Speaking speak() {
        return speak("");
    }

    /**
     * Speaks with the voice of this name: a Piper voice, a generator's speaker ({@code orpheus:Thomas}), or
     * several separated by commas of which the first that can speak right now does. Hermes fetches a Piper voice
     * the first time it is asked for and lets its usual voice speak until then; a Hermes from before it knew
     * voices ignores the name.
     */
    @Override
    public Speaking speak(String voice) {
        return speak(voice, null);
    }

    /**
     * Names the utterance and follows it on a second connection, on which Hermes says every sentence at the
     * moment it starts to sound. A Hermes from before it could do that does not know the second call; the
     * answer is then spoken as ever and nothing is told.
     */
    @Override
    public Speaking speak(String voice, java.util.function.Consumer<String> saying) {
        String query = voice == null || voice.isBlank() ? ""
                : "voice=" + java.net.URLEncoder.encode(voice.strip(), StandardCharsets.UTF_8);
        HttpURLConnection follower = null;
        if (saying != null) {
            String name = java.util.UUID.randomUUID().toString();
            query += (query.isEmpty() ? "" : "&") + "marks=" + name;
            follower = open("/speak/marks?id=" + name, 300_000, "GET");
            HttpURLConnection following = follower;
            Thread follow = new Thread(() -> {
                try {
                    if (following.getResponseCode() != 200) return;
                    try (java.io.BufferedReader lines = new java.io.BufferedReader(
                            new java.io.InputStreamReader(following.getInputStream(), StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = lines.readLine()) != null) {
                            if (line.isBlank()) continue;
                            JsonNode mark = JSON.readTree(line);
                            if (mark.hasNonNull("saying")) saying.accept(mark.get("saying").asText());
                        }
                    }
                } catch (IOException | RuntimeException over) {
                    // Broken off or unreachable: the place is simply not marked any further.
                } finally {
                    following.disconnect();
                }
            }, "hermes-voice-place");
            follow.setDaemon(true);
            follow.start();
        }
        HttpURLConnection place = follower;
        HttpURLConnection connection;
        try {
            connection = open(query.isEmpty() ? "/speak" : "/speak?" + query, 300_000);
        } catch (RuntimeException failure) {
            if (place != null) place.disconnect();
            throw failure;
        }
        OutputStream out;
        try {
            connection.setRequestProperty("Content-Type", "text/plain; charset=utf-8");
            connection.setChunkedStreamingMode(256);
            connection.setDoOutput(true);
            out = connection.getOutputStream();
        } catch (IOException failure) {
            connection.disconnect();
            if (place != null) place.disconnect();
            throw new AdvisorVoiceException(unreachable(failure));
        }
        return new Speaking() {
            private boolean anything;

            @Override public void say(String piece) {
                if (piece == null || piece.isEmpty()) return;
                try {
                    out.write(piece.getBytes(StandardCharsets.UTF_8));
                    out.flush(); // Hermes starts with the first complete sentence, not with the end of the answer
                    anything = true;
                } catch (IOException failure) {
                    connection.disconnect();
                    throw new AdvisorVoiceException(unreachable(failure));
                }
            }

            @Override public void finish() {
                try {
                    out.close();
                    if (anything) answer(connection);
                } catch (IOException failure) {
                    throw new AdvisorVoiceException(unreachable(failure));
                } finally {
                    connection.disconnect();
                }
            }

            @Override public void breakOff() {
                // Closing the connection in the middle of the text is how Hermes learns to drop the rest.
                connection.disconnect();
                if (place != null) place.disconnect();
            }
        };
    }

    /**
     * The generators Hermes offers beside Piper. A Hermes from before it knew them answers 404: then there are
     * none.
     */
    @Override
    public java.util.List<Generator> list() {
        HttpURLConnection connection = open("/voices", 10_000, "GET");
        try {
            if (connection.getResponseCode() == 404) return java.util.List.of();
            return generators(JSON.readTree(answer(connection)));
        } catch (IOException failure) {
            throw new AdvisorVoiceException(unreachable(failure));
        } finally {
            connection.disconnect();
        }
    }

    static java.util.List<Generator> generators(JsonNode catalogue) {
        java.util.List<Generator> generators = new java.util.ArrayList<>();
        for (JsonNode entry : catalogue.path("generators")) {
            java.util.List<String> voices = new java.util.ArrayList<>();
            entry.path("voices").forEach(voice -> voices.add(voice.asText()));
            java.util.List<Step> steps = new java.util.ArrayList<>();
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
        return ask("/voices/install?generator=" + java.net.URLEncoder.encode(name, StandardCharsets.UTF_8));
    }

    @Override
    public String cancel(String name) {
        return ask("/voices/cancel?generator=" + java.net.URLEncoder.encode(name, StandardCharsets.UTF_8));
    }

    private String ask(String path) {
        HttpURLConnection connection = open(path, 10_000);
        try {
            connection.setFixedLengthStreamingMode(0);
            connection.setDoOutput(true);
            connection.getOutputStream().close();
            return answer(connection);
        } catch (IOException failure) {
            throw new AdvisorVoiceException(unreachable(failure));
        } finally {
            connection.disconnect();
        }
    }

    private HttpURLConnection open(String path, int readMillis) {
        return open(path, readMillis, "POST");
    }

    private HttpURLConnection open(String path, int readMillis, String method) {
        String address;
        String token;
        try {
            address = Files.readString(home.resolve("local-endpoint.txt")).strip();
            token = Files.readString(home.resolve("local-token.txt")).strip();
        } catch (IOException missing) {
            throw new AdvisorVoiceException("Hermes hat keinen Eingang für Programme auf diesem Rechner gemeldet. "
                    + "Läuft Hermes in einer Fassung, die ihn hat?");
        }
        URI uri = URI.create(address + path);
        String host = uri.getHost();
        if (!"127.0.0.1".equals(host) && !"localhost".equals(host) && !"[::1]".equals(host)) {
            throw new AdvisorVoiceException("Die gemeldete Adresse von Hermes liegt nicht auf diesem Rechner.");
        }
        try {
            HttpURLConnection connection = (HttpURLConnection) uri.toURL().openConnection(java.net.Proxy.NO_PROXY);
            connection.setRequestMethod(method);
            connection.setConnectTimeout(CONNECT_MILLIS);
            connection.setReadTimeout(readMillis);
            connection.setRequestProperty("Authorization", "Bearer " + token);
            return connection;
        } catch (IOException failure) {
            throw new AdvisorVoiceException(unreachable(failure));
        }
    }

    /** The body of a successful answer; what Hermes says for the user otherwise. */
    private static String answer(HttpURLConnection connection) throws IOException {
        int status = connection.getResponseCode();
        try (InputStream stream = status < 400 ? connection.getInputStream() : connection.getErrorStream()) {
            String body = stream == null ? "" : new String(stream.readAllBytes(), StandardCharsets.UTF_8).strip();
            if (status < 300) return body;
            if (status == 401) {
                throw new AdvisorVoiceException("Hermes hat den Zugang abgelehnt. Wurde Hermes gerade neu gestartet? "
                        + "Dann bitte noch einmal anrufen.");
            }
            throw new AdvisorVoiceException(body.isEmpty() ? "Hermes meldet einen Fehler (HTTP " + status + ")." : body);
        }
    }

    private static String unreachable(IOException failure) {
        return "Hermes ist nicht erreichbar (" + failure.getClass().getSimpleName() + "). Läuft der Dienst?";
    }
}
