package com.aresstack.aitrader.application.school;

import com.aresstack.aitrader.application.search.Words;
import com.aresstack.aitrader.domain.school.GlossaryTerm;
import com.aresstack.aitrader.domain.school.HowTo;
import com.aresstack.aitrader.domain.school.Lesson;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;

/**
 * Finds what someone means who does not know the right word: the glossary by term, the instructions by a typed
 * question. Every telling word of the question has to be found somewhere in the entry; where it is found decides the
 * order.
 */
public final class SchoolSearch {
    /** Below this an entry only looks alike by chance. */
    private static final double RELATED = 0.4;

    /** Words of an entry with their weight: the name counts more than the explanation. */
    private record Field(String text, double weight) {
    }

    private record Hit<T>(T entry, double score) {
    }

    private final SchoolLibrary library;

    public SchoolSearch(SchoolLibrary library) {
        this.library = library;
    }

    /** Terms that fit what was typed, the best first; the whole glossary for an empty field. */
    public List<GlossaryTerm> terms(String typed) {
        if (Words.plain(typed).isEmpty()) return library.terms();
        return find(library.terms(), typed, term -> {
            List<Field> fields = new ArrayList<>();
            fields.add(new Field(term.term(), 4));
            term.also().forEach(also -> fields.add(new Field(also, 3)));
            fields.add(new Field(term.brief(), 1));
            return fields;
        });
    }

    /** Instructions that fit a question, the best first; all of them for an empty field. */
    public List<HowTo> howTos(String typed) {
        if (Words.plain(typed).isEmpty()) return library.howTos();
        return find(library.howTos(), typed, howTo -> {
            List<Field> fields = new ArrayList<>();
            fields.add(new Field(howTo.question(), 4));
            howTo.also().forEach(also -> fields.add(new Field(also, 3.5)));
            fields.add(new Field(howTo.answer(), 1));
            return fields;
        });
    }

    public List<Lesson> lessons(String typed) {
        if (Words.plain(typed).isEmpty()) return library.lessons();
        return find(library.lessons(), typed, lesson -> {
            List<Field> fields = new ArrayList<>();
            fields.add(new Field(lesson.title(), 4));
            library.courseOf(lesson).ifPresent(course -> fields.add(new Field(course.title(), 2.5)));
            lesson.terms().forEach(term -> fields.add(new Field(term, 2)));
            fields.add(new Field(lesson.opening(), 1.5));
            fields.add(new Field(lesson.remember(), 1));
            return fields;
        });
    }

    private static <T> List<T> find(List<T> entries, String typed, Function<T, List<Field>> fields) {
        List<String> wanted = Words.telling(typed);
        String phrase = Words.plain(typed);
        List<Hit<T>> hits = new ArrayList<>();
        List<Hit<T>> partly = new ArrayList<>();
        for (T entry : entries) {
            double score = 0;
            int found = 0;
            List<Field> texts = fields.apply(entry);
            for (String word : wanted) {
                double best = 0;
                for (Field field : texts) {
                    for (String candidate : Words.all(field.text())) best = Math.max(best, Words.likeness(word, candidate) * field.weight());
                }
                if (best >= RELATED) {
                    score += best;
                    found++;
                }
            }
            if (found == 0) continue;
            // The very words typed, or an entry that begins with them, come before everything else.
            for (Field field : texts) {
                String text = Words.plain(field.text());
                if (text.equals(phrase)) score += 6 * field.weight();
                else if (text.startsWith(phrase)) score += 2.5 * field.weight();
                else if (phrase.contains(" ") && text.contains(phrase)) score += 1.5 * field.weight();
            }
            (found == wanted.size() ? hits : partly).add(new Hit<>(entry, score / wanted.size()));
        }
        // Someone who writes a whole sentence uses words no entry has; then the entries with most of them are offered.
        List<Hit<T>> shown = hits.isEmpty() && wanted.size() > 1 ? partly : hits;
        return shown.stream().sorted(Comparator.comparingDouble((Hit<T> hit) -> hit.score()).reversed()).map(Hit::entry).toList();
    }
}
