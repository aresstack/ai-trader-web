package com.aresstack.aitrader.application.school;

import com.aresstack.aitrader.application.search.Words;
import com.aresstack.aitrader.domain.school.Course;
import com.aresstack.aitrader.domain.school.GlossaryTerm;
import com.aresstack.aitrader.domain.school.HowTo;
import com.aresstack.aitrader.domain.school.Lesson;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * Finds what someone means who does not know the right word: the glossary by term, the instructions by a typed question.
 * An entry counts for every telling word of the question that stands in it, more in its name than in its explanation. How
 * much of its name was said and whether it is put like the question decide between those that are close.
 */
public final class SchoolSearch {
    /** What a word is worth in the name of an entry, or in another name people have for it. */
    private static final double NAME = 4, OTHER_NAME = 3;
    /** Below this a word only looks like one of the entry by chance. */
    private static final double RELATED = 0.4;
    /** What it is worth that a whole name of the entry was said. */
    private static final double CALLED = 2;
    /** What it is worth that an entry is put like the question: "Wie setze ich …" rather than "Kann ein Berater … setzen?". */
    private static final double SHAPE = 1.5;

    /**
     * A text of an entry, taken apart.
     *
     * @param plain   its words as one line
     * @param all     its words
     * @param telling those that carry its meaning
     * @param weight  what a word is worth here
     */
    private record Field(String plain, List<String> all, List<String> telling, double weight) {
        static Field of(String text, double weight) {
            return new Field(Words.plain(text), Words.all(text), Words.telling(text).stream().distinct().toList(), weight);
        }

        /** How well a word stands for one of these, from 0 to 1; one that says nothing counts only when it is there itself. */
        double likeness(String wanted) {
            double best = all.contains(wanted) ? 1 : 0;
            for (String word : telling) best = Math.max(best, Words.likeness(wanted, word));
            return best;
        }
    }

    private record Entry<T>(T value, List<Field> fields) {
        static <T> List<Entry<T>> of(List<T> values, Function<T, Stream<Field>> fields) {
            return values.stream().map(value -> new Entry<>(value, fields.apply(value).toList())).toList();
        }
    }

    private record Hit<T>(T value, boolean complete, double score) {
    }

    private final List<Entry<GlossaryTerm>> terms;
    private final List<Entry<HowTo>> howTos;
    private final List<Entry<Lesson>> lessons;

    public SchoolSearch(SchoolLibrary library) {
        terms = Entry.of(library.terms(), term -> Stream.concat(names(term.term(), term.also(), OTHER_NAME), Stream.of(Field.of(term.brief(), 1))));
        // An id says in two or three words what it is about: "stopp-nachziehen", "derivate/optionsschein-auswaehlen".
        howTos = Entry.of(library.howTos(), howTo -> Stream.concat(names(howTo.question(), howTo.also(), NAME),
                Stream.of(Field.of(howTo.id(), OTHER_NAME), Field.of(howTo.answer(), 1))));
        lessons = Entry.of(library.lessons(), lesson -> Stream.of(names(lesson.title(), List.of(lesson.id().substring(lesson.id().indexOf('/') + 1)), OTHER_NAME),
                library.courseOf(lesson).map(Course::title).stream().map(course -> Field.of(course, 2.5)),
                lesson.terms().stream().map(term -> Field.of(term, 2)),
                Stream.of(Field.of(lesson.opening(), 1.5), Field.of(lesson.remember(), 1))).flatMap(Function.identity()));
    }

    private static Stream<Field> names(String name, List<String> also, double weight) {
        return Stream.concat(Stream.of(Field.of(name, NAME)), also.stream().map(other -> Field.of(other, weight)));
    }

    /** Terms that fit what was typed, the best first; the whole glossary for an empty field. */
    public List<GlossaryTerm> terms(String typed) {
        return find(terms, typed);
    }

    /** Instructions that fit a question, the best first; all of them for an empty field. */
    public List<HowTo> howTos(String typed) {
        return find(howTos, typed);
    }

    public List<Lesson> lessons(String typed) {
        return find(lessons, typed);
    }

    /** The telling words of a question that an instruction does not have: it may be about something else then. */
    public List<String> missing(HowTo howTo, String typed) {
        List<Field> fields = howTos.stream().filter(entry -> entry.value().equals(howTo)).findFirst().map(Entry::fields).orElse(List.of());
        return wanted(typed).stream().filter(word -> fields.stream().noneMatch(field -> field.likeness(word) > Words.SLIP)).toList();
    }

    /** The words that say what is meant; "unter 200" is no more about 200 than about 300. */
    private static List<String> wanted(String typed) {
        List<String> telling = Words.telling(typed);
        List<String> words = telling.stream().filter(word -> !word.matches("\\d+")).toList();
        return words.isEmpty() ? telling : words;
    }

    private static <T> List<T> find(List<Entry<T>> entries, String typed) {
        String phrase = Words.plain(typed);
        if (phrase.isEmpty()) return entries.stream().map(Entry::value).toList();
        List<String> wanted = wanted(typed);
        List<String> asked = Words.all(typed);
        List<Hit<T>> hits = new ArrayList<>();
        for (Entry<T> entry : entries) {
            double score = 0;
            int found = 0;
            for (String word : wanted) {
                double best = 0;
                for (Field field : entry.fields()) best = Math.max(best, field.likeness(word) * field.weight());
                if (best < RELATED) continue;
                score += best;
                found++;
            }
            if (found == 0) continue;
            for (Field field : entry.fields()) score += said(phrase, field);
            score += SHAPE * alike(asked, entry.fields().getFirst().all()) + CALLED * called(entry, wanted);
            hits.add(new Hit<>(entry.value(), found == wanted.size(), score / wanted.size()));
        }
        // Someone who writes a whole sentence uses words no entry has. And an entry that has all of them somewhere in its
        // explanation may be about something else than one that is called like the question but for one word.
        double sure = hits.stream().filter(Hit::complete).mapToDouble(Hit::score).max().orElse(0);
        return hits.stream().filter(hit -> hit.complete() || wanted.size() > 1 && hit.score() > sure)
                .sorted(Comparator.comparingDouble((Hit<T> hit) -> hit.score()).reversed()).map(Hit::value).toList();
    }

    /** The very words typed, or an entry that begins with them, come before everything else. */
    private static double said(String phrase, Field field) {
        String text = field.plain();
        if (text.equals(phrase)) return 6 * field.weight();
        if (text.startsWith(phrase)) return 2.5 * field.weight();
        if (phrase.contains(" ") && text.contains(phrase)) return 1.5 * field.weight();
        return text.contains(" ") && (" " + phrase + " ").contains(" " + text + " ") ? field.weight() : 0;
    }

    /**
     * How completely one of the names of an entry was said, from 0 to 1: "Wie setze ich einen Stopp?" says all of "Stopp
     * setzen", and only a part of "Wie setze ich bei einem Schein Ziel und Stopp?".
     */
    private static double called(Entry<?> entry, List<String> wanted) {
        double most = 0;
        for (Field field : entry.fields()) {
            if (field.weight() < OTHER_NAME || field.telling().isEmpty()) continue;
            long said = field.telling().stream().filter(word -> wanted.stream().anyMatch(one -> Words.likeness(one, word) >= Words.SYNONYM)).count();
            most = Math.max(most, (double) said / field.telling().size());
        }
        return most;
    }

    /** How much two questions have in common word by word, the small ones too: from 0 to 1.5 for the same question. */
    private static double alike(List<String> asked, List<String> title) {
        if (title.isEmpty()) return 0;
        List<String> left = new ArrayList<>(title);
        int same = 0;
        for (String word : asked) {
            for (int i = 0; i < left.size(); i++) {
                if (Words.likeness(word, left.get(i)) < Words.SAME) continue;
                left.remove(i);
                same++;
                break;
            }
        }
        // "Wann" asks for something else than "Wie hoch".
        return (asked.getFirst().equals(title.getFirst()) ? 0.5 : 0) + 2.0 * same / (asked.size() + title.size());
    }
}
