package com.aresstack.aitrader.application.watchlist.tools;

import com.aresstack.aitrader.domain.WatchlistEntry;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/** All lists there are at the moment, and which of them somebody means by what they say. */
final class NamedLists {
    /** Words around the name of a list: "auf meine Liste Tech". */
    private static final Set<String> AROUND = Set.of("liste", "listen", "watchlist", "watchlists", "merkliste", "list", "auf", "von", "in", "die", "der", "das", "den",
            "dem", "eine", "einer", "neue", "neuen", "meine", "meiner", "meinen", "my", "the");
    private static final Set<String> EVERY = Set.of("alle", "alles", "allen", "aller", "all", "every", "sämtliche");
    /** Shorter words are part of too many names. */
    private static final int TELLING = 3;

    private final List<NamedList> all;
    private final String front;

    /** @param front the id of the list the user has in front of them; null for none */
    NamedLists(List<NamedList> all, String front) {
        this.all = List.copyOf(all);
        this.front = front;
    }

    List<NamedList> own() {
        return all.stream().filter(NamedList::own).toList();
    }

    Optional<NamedList> standard() {
        return all.stream().filter(NamedList::standard).findFirst();
    }

    Optional<NamedList> front() {
        return all.stream().filter(this::front).findFirst();
    }

    boolean front(NamedList list) {
        return list.id().equals(front);
    }

    /** The lists of the user and those that follow an index, as far as the value stands on them; the one in front first. */
    List<NamedList> holding(WatchlistEntry entry) {
        List<NamedList> holding = new ArrayList<>(all.stream().filter(list -> list.automatic() == null && list.holds(entry)).toList());
        holding.sort((one, other) -> Boolean.compare(front(other), front(one)));
        return holding;
    }

    // ── What somebody calls them ───────────────────────────────

    /** Whether the words name no list, only the watchlist as such. */
    static boolean general(String words) {
        return telling(words).isEmpty();
    }

    /** Whether all lists are meant. */
    static boolean every(String words) {
        List<String> telling = telling(words);
        return !telling.isEmpty() && EVERY.containsAll(telling);
    }

    /** The list with this name, whatever is said around it. */
    Optional<NamedList> called(String words) {
        String name = unquoted(words);
        Optional<NamedList> exact = all.stream().filter(list -> list.name().equalsIgnoreCase(name) || list.id().equals(name)).findFirst();
        String plain = plain(words);
        return exact.isPresent() || plain.isEmpty() ? exact : all.stream().filter(list -> plain(list.name()).equals(plain)).findFirst();
    }

    /** The lists whose names have most in common with the words; empty when none has anything. */
    List<NamedList> like(String words) {
        List<String> asked = telling(words);
        int most = all.stream().mapToInt(list -> common(asked, telling(list.name()))).max().orElse(0);
        return most == 0 ? List.of() : all.stream().filter(list -> common(asked, telling(list.name())) == most).toList();
    }

    /** A word both have counts double, one that is a part of the other's once: "Techwerte" and "Tech". */
    private static int common(List<String> asked, List<String> name) {
        int common = 0;
        for (String word : name) {
            if (asked.contains(word)) common += 2;
            else if (word.length() >= TELLING && asked.stream().anyMatch(other -> other.length() >= TELLING && (other.contains(word) || word.contains(other)))) common++;
        }
        return common;
    }

    /** @throws IllegalArgumentException in words for the advisor when there is none or several fit */
    NamedList one(String words) {
        Optional<NamedList> exact = called(words);
        if (exact.isPresent()) return exact.get();
        List<NamedList> like = like(words);
        if (like.size() == 1) return like.getFirst();
        throw new IllegalArgumentException((like.isEmpty() ? "Eine Liste „" + unquoted(words) + "“ gibt es nicht. " : "„" + unquoted(words) + "“ kann mehrere Listen meinen. ") + there());
    }

    /** All of them by name: "Es gibt „A“ (8 Werte) und …". */
    String there() {
        List<String> parts = new ArrayList<>();
        List<NamedList> own = own(), indices = all.stream().filter(list -> list.automatic() == null && !list.own()).toList(), automatic = all.stream().filter(list -> list.automatic() != null).toList();
        parts.add(own.isEmpty() ? "Eigene Listen hat der Nutzer keine" : "Eigene Listen: " + names(own));
        if (!indices.isEmpty()) parts.add("folgen einem Index: " + names(indices));
        if (!automatic.isEmpty()) parts.add("füllen sich selbst: " + names(automatic));
        return String.join("; ", parts) + ".";
    }

    /** The others beside those somebody has just heard about; empty when there are none. */
    String others(List<NamedList> told) {
        NamedLists rest = new NamedLists(all.stream().filter(list -> told.stream().noneMatch(one -> one.id().equals(list.id()))).toList(), front);
        if (rest.all.isEmpty()) return "";
        List<NamedList> kept = rest.all.stream().filter(list -> list.automatic() == null).toList(), automatic = rest.all.stream().filter(list -> list.automatic() != null).toList();
        List<String> parts = new ArrayList<>();
        if (!kept.isEmpty()) parts.add(rest.names(kept));
        if (!automatic.isEmpty()) parts.add("füllen sich selbst: " + rest.names(automatic));
        return "Weitere Listen: " + String.join("; ", parts) + ".";
    }

    private String names(List<NamedList> lists) {
        return lists.stream().map(list -> list.brief(front(list))).collect(Collectors.joining(", "));
    }

    private static String unquoted(String words) {
        return words.replaceAll("[„“”\"‚‘’']", "").strip();
    }

    private static String plain(String words) {
        return String.join(" ", telling(words));
    }

    private static List<String> telling(String words) {
        return Arrays.stream(words.toLowerCase(Locale.GERMAN).split("[^\\p{L}\\p{N}]+")).filter(word -> !word.isEmpty() && !AROUND.contains(word)).map(word -> {
            // "Techliste" is the list "Tech".
            String stem = word.replaceFirst("(?:watch|merk)?list(?:e|en)?$", "");
            return stem.length() >= TELLING ? stem : word;
        }).toList();
    }
}
