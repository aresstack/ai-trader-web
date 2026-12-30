package com.aresstack.aitrader.application.tools;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the tools keep to themselves, such as the numbers of the user's depots at the bank. A language model has to tell
 * two depots apart and needs no number for that, and what a tool has told it once cannot be taken back. So every answer of
 * a {@link DeskToolbox} says "Depot …890" instead, and where a model sends this back the tool gets what it stands for.
 *
 * <p>A number is kept from the moment it is known until the program ends, also when the depot is gone from the windows.</p>
 */
public final class Discretion {
    /** Anything shorter would also be found where something else is meant. */
    private static final int SHORTEST = 6;
    /** So many characters at the end stay readable; the user knows the depot by them. */
    private static final int TAIL = 3;

    /** One thing that is kept: how it is written, what is said instead, and where each of them stands in a text. */
    private record Kept(String secret, String instead, Pattern written, Pattern returned) {
    }

    /** The longest first, so that one that contains another is found as a whole. */
    private volatile List<Kept> kept = List.of();

    /**
     * Keeps something from now on.
     *
     * @param what   what it is, in a word that stands before the last characters, e.g. "Depot"
     * @param secret as the program writes it; one too short to be recognised in a text is not kept
     */
    public synchronized void keep(String what, String secret) {
        if (secret == null || secret.strip().length() < SHORTEST || kept.stream().anyMatch(known -> known.secret().equals(secret.strip()))) return;
        String whole = secret.strip();
        int tail = TAIL;
        String instead = what + " …" + whole.substring(whole.length() - tail);
        // Two depots with the same end are told apart by more of it, but never by half of the number.
        while (taken(instead) && tail + 1 < whole.length() / 2) instead = what + " …" + whole.substring(whole.length() - ++tail);
        for (int another = 2; taken(instead); another++) instead = what + " …" + whole.substring(whole.length() - TAIL) + " (" + another + ")";
        String end = instead.substring(what.length() + 2);
        List<Kept> all = new ArrayList<>(kept);
        all.add(new Kept(whole, instead,
                Pattern.compile("(?:" + Pattern.quote(what) + "\\s+)?(?<![\\p{L}\\p{N}])" + Pattern.quote(whole) + "(?![\\p{L}\\p{N}])"),
                Pattern.compile("(?:" + Pattern.quote(what) + "\\s*)?(?:…|\\.{3})\\s*" + Pattern.quote(end), Pattern.CASE_INSENSITIVE)));
        all.sort((one, other) -> other.secret().length() - one.secret().length());
        kept = List.copyOf(all);
    }

    private boolean taken(String instead) {
        return kept.stream().anyMatch(known -> known.instead().equals(instead));
    }

    /** Whether the text says something that is kept. */
    public boolean in(String text) {
        return text != null && kept.stream().anyMatch(known -> known.written().matcher(text).find());
    }

    /** The text with the stand-ins. */
    public String hide(String text) {
        if (text == null) return null;
        String said = text;
        for (Kept known : kept) said = known.written().matcher(said).replaceAll(Matcher.quoteReplacement(known.instead()));
        return said;
    }

    /**
     * What a model sent, with the real thing where it names a stand-in: as the whole argument or as one station of a way
     * such as "Optionen > Depot …890". In a sentence it stays, so a note a model writes does not carry the number on.
     */
    Object reveal(Object sent) {
        if (kept.isEmpty()) return sent;
        if (sent instanceof String text) {
            if (!text.contains("…") && !text.contains("...")) return text;
            List<String> stations = new ArrayList<>();
            for (String station : text.split(" > ", -1)) stations.add(meant(station));
            return String.join(" > ", stations);
        }
        if (sent instanceof Map<?, ?> fields) {
            Map<Object, Object> revealed = new LinkedHashMap<>();
            fields.forEach((name, value) -> revealed.put(name, reveal(value)));
            return revealed;
        }
        if (sent instanceof Collection<?> entries) return entries.stream().map(this::reveal).toList();
        return sent;
    }

    private String meant(String station) {
        return kept.stream().filter(known -> known.returned().matcher(station.strip()).matches()).map(Kept::secret).findFirst().orElse(station);
    }

    /** The same tool, which says nothing of what is kept, neither in its answer nor in what it complains about. */
    @SuppressWarnings("unchecked")
    DeskTool over(DeskTool tool) {
        return new DeskTool(tool.name(), tool.description(), tool.parameters(), arguments -> {
            DeskToolResult result;
            try {
                result = tool.handler().call((Map<String, Object>) reveal(arguments));
            } catch (IllegalArgumentException refused) {
                throw in(refused.getMessage()) ? new IllegalArgumentException(hide(refused.getMessage())) : refused;
            } catch (Exception failure) {
                throw in(failure.getMessage()) ? new IllegalStateException(hide(failure.getMessage())) : failure;
            }
            return switch (result) {
                case DeskToolResult.Text words -> in(words.text()) ? DeskToolResult.text(hide(words.text())) : words;
                // Whoever paints it covers what is kept, see in().
                case DeskToolResult.Picture picture -> in(picture.caption()) ? new DeskToolResult.Picture(picture.png(), hide(picture.caption())) : picture;
                case null -> null;
            };
        });
    }
}
