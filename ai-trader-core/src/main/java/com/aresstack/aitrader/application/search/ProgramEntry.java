package com.aresstack.aitrader.application.search;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Something the program itself has to offer, as the search lists it beside the securities: a window, a command, a page
 * of the settings, a term of the glossary.
 *
 * <p>Its texts are taken apart when it is made. Whoever offers many entries that do not change makes them once, beside
 * the user interface, and hands out the same ones each time.
 */
public final class ProgramEntry {
    /** Where a word stands and what finding it there is worth. */
    enum Place {
        TITLE(4), OTHER_WORDS(3),
        /** "Einstellungen" alone lists all pages of the settings. */
        KIND(1.5),
        /** A sentence about the entry has many words; only whole ones count there. */
        DETAILS(1);

        final double worth;

        Place(double worth) {
            this.worth = worth;
        }

        boolean wholeWords() {
            return this == DETAILS || this == KIND;
        }
    }

    /**
     * One of the entry's texts, taken apart.
     *
     * @param all   its words
     * @param words those that carry its meaning
     * @param stems the same without their endings, for texts of which only whole words count; otherwise empty
     */
    record Text(Place place, List<String> all, List<String> words, Set<String> stems) {
        static Text of(Place place, String text) {
            List<String> words = Words.telling(text);
            return new Text(place, Words.all(text), words,
                    place.wholeWords() ? words.stream().map(Words::stem).collect(Collectors.toSet()) : Set.of());
        }
    }

    private final String kind;
    private final String title;
    private final String details;
    private final List<String> words;
    private final Runnable open;
    private final List<Text> texts;

    /**
     * @param kind    what it is, in one word: "Fenster", "Befehl"
     * @param title   its name
     * @param details one sentence about it, or the key of a command; empty when the name says it all
     * @param words   other words people look for it with
     * @param open    what choosing it does; run on the user interface's thread
     */
    public ProgramEntry(String kind, String title, String details, List<String> words, Runnable open) {
        this.kind = Objects.requireNonNull(kind, "kind");
        this.title = Objects.requireNonNull(title, "title");
        this.details = Objects.requireNonNullElse(details, "");
        this.words = List.copyOf(words);
        this.open = Objects.requireNonNull(open, "open");
        List<Text> taken = new ArrayList<>();
        taken.add(Text.of(Place.TITLE, this.title));
        for (String word : this.words) taken.add(Text.of(Place.OTHER_WORDS, word));
        taken.add(Text.of(Place.DETAILS, this.details));
        taken.add(Text.of(Place.KIND, this.kind));
        texts = List.copyOf(taken);
    }

    public String kind() {
        return kind;
    }

    public String title() {
        return title;
    }

    public String details() {
        return details;
    }

    public List<String> words() {
        return words;
    }

    /** Does what the entry stands for: opens the window, runs the command. */
    public void open() {
        open.run();
    }

    List<Text> texts() {
        return texts;
    }

    @Override public String toString() {
        return kind + " " + title;
    }
}
