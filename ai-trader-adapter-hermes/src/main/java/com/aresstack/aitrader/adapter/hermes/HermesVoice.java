package com.aresstack.aitrader.adapter.hermes;

import com.aresstack.aitrader.application.advisors.AdvisorVoice;
import com.aresstack.aitrader.application.advisors.AdvisorVoiceException;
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
public final class HermesVoice implements AdvisorVoice {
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
        HttpURLConnection connection = open("/listen?wait=" + waitSeconds + "&max=" + maxSeconds + "&pause="
                + pauseMillis + "&cue=true", (waitSeconds + maxSeconds + 60) * 1000);
        try {
            connection.setFixedLengthStreamingMode(0);
            connection.setDoOutput(true);
            connection.getOutputStream().close();
            String body = answer(connection);
            JsonNode heard = JSON.readTree(body);
            return heard.path("text").asText("").strip();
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
     * Speaks with the Piper voice of this name. Hermes fetches a voice the first time it is asked for and lets
     * its usual voice speak until then; a Hermes from before it knew voices ignores the name.
     */
    @Override
    public Speaking speak(String voice) {
        HttpURLConnection connection = open(voice == null || voice.isBlank() ? "/speak"
                : "/speak?voice=" + java.net.URLEncoder.encode(voice.strip(), StandardCharsets.UTF_8), 300_000);
        OutputStream out;
        try {
            connection.setRequestProperty("Content-Type", "text/plain; charset=utf-8");
            connection.setChunkedStreamingMode(256);
            connection.setDoOutput(true);
            out = connection.getOutputStream();
        } catch (IOException failure) {
            connection.disconnect();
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
            }
        };
    }

    private HttpURLConnection open(String path, int readMillis) {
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
            connection.setRequestMethod("POST");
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
