package com.aresstack.aitrader.application.python;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Questions the laboratory answers by itself, with a script that was tried before and ends in sentences saying what its
 * numbers mean. The window offers them with one click and the advisors through their tool, so nobody has to write Python
 * for what is asked again and again: neither the user nor a small model.
 *
 * <p>A script is a file of its own in {@code questions/}. Its first line is the question, the comment below it says what
 * is calculated, and the line {@code wert = "…"} (or {@code liste = "…"}) names what it is about.
 */
public enum ReadyQuestion {
    SETBACKS(About.PRICE),
    MOVES(About.PRICE),
    EARNINGS(About.SHARE),
    SLUMP(About.PRICE),
    VOLATILITY(About.PRICE),
    HOURS(About.PRICE),
    MARKET(About.SHARE),
    PRODUCT(About.PRODUCT),
    TOGETHER(About.LIST);

    /** What a question can be asked about. */
    public enum About {
        /** Whatever has a price: a share, an index, a currency, gold. */
        PRICE,
        /** A share only: an index neither reports figures nor follows a market. */
        SHARE,
        /** A warrant, a knock-out or a certificate itself, not the share behind it. */
        PRODUCT,
        /** Several shares at once: a watchlist or an index. */
        LIST
    }

    private static final Pattern SUBJECT = Pattern.compile("(?m)^(wert|liste) = \".*$");

    private final About about;
    private String text, explanation, script;

    ReadyQuestion(About about) {
        this.about = about;
    }

    public static Optional<ReadyQuestion> find(String id) {
        String wanted = id == null ? "" : id.strip();
        return Arrays.stream(values()).filter(question -> question.id().equalsIgnoreCase(wanted) || question.text().equalsIgnoreCase(wanted)).findFirst();
    }

    /** Its name for the advisors, also that of its file. */
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public About about() {
        return about;
    }

    /** The question as the user reads it. */
    public String text() {
        read();
        return text;
    }

    /** What is calculated, and from which time. */
    public String explanation() {
        read();
        return explanation;
    }

    /** What the answer is called: "SAP: Wie tief fällt der Kurs, bevor er dreht?". */
    public String title(String name) {
        return name.strip() + ": " + text();
    }

    /**
     * The script about one security or one list.
     *
     * @param key  finds it without doubt: its ISIN, or its name when it has none
     * @param name how it is called, for whoever reads the script
     */
    public String script(String key, String name) {
        read();
        Matcher line = SUBJECT.matcher(script);
        if (!line.find()) throw new IllegalStateException(id() + ".py nennt nicht, worum es geht.");
        String wanted = key.strip(), called = name == null ? "" : name.replaceAll("\\s+", " ").strip();
        String comment = called.isEmpty() || called.equals(wanted) ? "" : "  # " + called;
        return script.substring(0, line.start()) + line.group(1) + " = " + literal(wanted) + comment + script.substring(line.end());
    }

    /** A text as Python writes it, whatever is in it: names come from watchlists the user named and from searches. */
    static String literal(String text) {
        StringBuilder literal = new StringBuilder("\"");
        text.codePoints().forEach(sign -> {
            if (sign == '"' || sign == '\\') literal.append('\\').appendCodePoint(sign);
            else if (Character.isISOControl(sign) || sign == 0x2028 || sign == 0x2029) literal.append(' ');
            else literal.appendCodePoint(sign);
        });
        return literal.append('"').toString();
    }

    private synchronized void read() {
        if (script != null) return;
        String file = "questions/" + id() + ".py";
        try (InputStream in = ReadyQuestion.class.getResourceAsStream(file)) {
            if (in == null) throw new IllegalStateException(file + " fehlt.");
            // A checkout on Windows ends the lines differently.
            String whole = new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
            List<String> head = whole.lines().takeWhile(line -> line.startsWith("#")).map(line -> line.substring(1).strip()).toList();
            text = head.getFirst();
            explanation = head.stream().skip(1).collect(Collectors.joining(" "));
            script = whole;
        } catch (IOException unreadable) {
            throw new UncheckedIOException(unreadable);
        }
    }
}
