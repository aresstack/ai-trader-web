package com.aresstack.aitrader.application.evidence;

import com.aresstack.aitrader.domain.evidence.EvidenceSubject;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Finds the measured signals somebody means by "Hammer", "RSI unter 30" or "double bottom". Every
 * word asked for has to occur in the German name, the English id or the kind of signal.
 */
public final class EvidenceSearch {
    /** Words that say nothing about which signal is meant. */
    private static final Set<String> FILLERS = Set.of("der", "die", "das", "den", "dem", "des", "ein", "eine", "einem", "einen", "einer", "nach",
            "von", "vom", "und", "mit", "im", "in", "am", "an", "auf", "bei", "zu", "zum", "zur", "the", "a", "of", "after", "muster",
            "signal", "mindestens", "prozent", "aktie", "aktien");

    private EvidenceSearch() {
    }

    /** The fitting signals, best first; a known id gives exactly this one. */
    public static List<EvidenceSubject> find(List<EvidenceSubject> subjects, String text) {
        String wanted = text == null ? "" : text.strip();
        if (wanted.isEmpty()) return List.of();
        for (EvidenceSubject subject : subjects) {
            if (subject.id().equalsIgnoreCase(wanted) || subject.label().equalsIgnoreCase(wanted)) return List.of(subject);
        }
        List<String> words = words(wanted).stream().filter(word -> !FILLERS.contains(word)).toList();
        if (words.isEmpty()) return List.of();
        List<Hit> hits = new ArrayList<>();
        for (EvidenceSubject subject : subjects) {
            List<String> label = words(subject.label());
            List<String> all = new ArrayList<>(label);
            all.addAll(words(subject.id()));
            all.addAll(words(subject.family().label()));
            if (words.stream().allMatch(word -> occurs(word, all))) {
                boolean leads = !label.isEmpty() && begins(words.get(0), label.get(0));
                hits.add(new Hit(subject, leads ? 0 : 1, label.size()));
            }
        }
        // The shortest name leaves the least unsaid; ties keep the order of the catalogue.
        hits.sort(Comparator.comparingInt(Hit::rank).thenComparingInt(Hit::length));
        return hits.stream().map(Hit::subject).toList();
    }

    /** The signals that share at least one word with the text, for a "did you mean". */
    public static List<EvidenceSubject> near(List<EvidenceSubject> subjects, String text) {
        List<String> words = words(text == null ? "" : text).stream().filter(word -> !FILLERS.contains(word) && word.length() > 2).toList();
        return subjects.stream().filter(subject -> {
            List<String> all = new ArrayList<>(words(subject.label()));
            all.addAll(words(subject.id()));
            return words.stream().anyMatch(word -> occurs(word, all));
        }).toList();
    }

    private record Hit(EvidenceSubject subject, int rank, int length) {
    }

    private static boolean occurs(String word, List<String> among) {
        return among.stream().anyMatch(other -> begins(word, other) || word.length() > 3 && other.contains(word));
    }

    /** A number has to be the same one, a word may be cut short or bent: "Dreiecke" means "Dreieck". */
    private static boolean begins(String word, String other) {
        if (word.equals(other)) return true;
        if (Character.isDigit(word.charAt(0)) || word.length() < 3) return false;
        if (other.startsWith(word)) return true;
        return other.length() > 4 && word.startsWith(other) && word.length() - other.length() <= 2;
    }

    private static List<String> words(String text) {
        String plain = text.toLowerCase(Locale.GERMAN).replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss");
        List<String> words = new ArrayList<>();
        for (String word : plain.split("[^a-z0-9]+")) if (!word.isEmpty()) words.add(word);
        return words;
    }
}
