package com.aresstack.aitrader.domain.alerts.conditions;

import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertCondition;
import com.aresstack.aitrader.domain.alerts.AlertField;
import com.aresstack.aitrader.domain.alerts.AlertKind;
import com.aresstack.aitrader.domain.alerts.AlertNeed;
import com.aresstack.aitrader.domain.alerts.Finding;
import com.aresstack.aitrader.domain.alerts.Happening;
import com.aresstack.aitrader.domain.alerts.Situation;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * A headline is published: about the alarm's security, or with one of the words, or both.
 *
 * @param words any of them has to stand in the headline; empty takes every headline about the security
 */
public record NewsCondition(List<String> words) implements AlertCondition {
    public static final String KIND = "news";

    public NewsCondition {
        words = words == null ? List.of() : words.stream().map(String::strip).filter(word -> !word.isEmpty()).toList();
    }

    @Override public String kind() {
        return KIND;
    }

    @Override public Map<String, String> settings() {
        return Map.of("words", String.join(", ", words));
    }

    @Override public String text(Alert alert) {
        return words.isEmpty() ? "neue Nachricht" : "Nachricht mit „" + String.join("“ oder „", words) + "“";
    }

    @Override public Set<AlertNeed> needs() {
        return Set.of(AlertNeed.happenings(Happening.NEWS));
    }

    private boolean wanted(Happening headline, Alert alert) {
        if (!headline.source().equals(Happening.NEWS)) return false;
        if (alert.instrument() != null && !headline.about(alert.instrument())) return false;
        if (words.isEmpty()) return alert.instrument() != null;
        String text = headline.title().toLowerCase(Locale.ROOT);
        return words.stream().anyMatch(word -> contains(text, word.toLowerCase(Locale.ROOT)));
    }

    /** At the beginning of a word: "Zoll" finds "Zollstreit", "ION" does not find "Aktion". */
    private static boolean contains(String text, String word) {
        for (int at = text.indexOf(word); at >= 0; at = text.indexOf(word, at + 1)) {
            if (at == 0 || !Character.isLetterOrDigit(text.charAt(at - 1))) return true;
        }
        return false;
    }

    @Override public Finding check(Situation now) {
        NewOnes news = NewOnes.of(now, headline -> wanted(headline, now.alert()));
        if (news.none()) return Finding.nothing(news.memory());
        String title = news.newest().title();
        return Finding.hit(new Finding.Hit(now.price().map(spot -> spot.price()).orElse(null),
                now.alert().instrument() == null ? "Nachricht zu „" + String.join(", ", words) + "“" : "in den Nachrichten",
                now.alert().instrument() == null ? "Neue Nachricht zu " + String.join(" oder ", words) + ": " + title
                        : "ist in den Nachrichten: " + title, title + news.more(), news.newest().time()), news.memory());
    }

    /** "Nachricht" in the list of kinds. */
    public static final class Kind implements AlertKind {
        @Override public String id() {
            return KIND;
        }

        @Override public String label() {
            return "Nachricht";
        }

        @Override public String group() {
            return NEWS;
        }

        @Override public List<AlertField> fields() {
            return List.of(AlertField.text("words", "Stichwörter, mit Komma getrennt", ""));
        }

        @Override public boolean needsInstrument() {
            return false;
        }

        @Override public boolean repeats() {
            return true;
        }

        @Override public AlertCondition read(Map<String, String> settings) {
            List<String> words = new ArrayList<>(List.of(settings.getOrDefault("words", "").split("[,;]")));
            return new NewsCondition(words);
        }
    }
}
